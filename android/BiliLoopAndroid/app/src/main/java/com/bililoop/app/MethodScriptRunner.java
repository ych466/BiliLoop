package com.bililoop.app;

import org.json.JSONObject;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.ClassShutter;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.EcmaError;
import org.mozilla.javascript.RhinoException;
import org.mozilla.javascript.ScriptRuntime;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;

/**
 * Sandboxed, server-pushed recommendation method scripts (Rhino).
 *
 * <p>Scripts are synchronous JS. Every capability is a blocking host call
 * via {@link Host#call(String, String)}; the host counts calls and the
 * ContextFactory aborts runaway JS via the instruction observer. Java class
 * access is disabled for the script scope, and the script can only reach what
 * the host chooses to expose through the JS `ctx` wrapper.</p>
 */
final class MethodScriptRunner {
    static final int MAX_SCRIPT_CHARS = 64000;

    interface Host {
        String call(String op, String argsJson) throws Exception;
    }

    private static final class ScriptTimeout extends Error {}

    private MethodScriptRunner() {}

    /** Returns the parsed JSON payload returned by {@code function run(ctx)}. */
    static JSONObject run(String script, long timeoutMs, final Host host) throws Exception {
        if (script == null || script.trim().isEmpty()) {
            throw new IllegalArgumentException("methodScript 为空");
        }
        if (script.length() > MAX_SCRIPT_CHARS) {
            throw new IllegalArgumentException("methodScript 超过 " + MAX_SCRIPT_CHARS + " 字符");
        }
        final long deadline = System.currentTimeMillis() + Math.max(1000L, timeoutMs);
        final ContextFactory factory = new ContextFactory() {
            @Override
            protected void observeInstructionCount(Context cx, int instructionCount) {
                if (System.currentTimeMillis() > deadline) throw new ScriptTimeout();
            }

            @Override
            protected boolean hasFeature(Context cx, int featureIndex) {
                if (featureIndex == Context.FEATURE_ENHANCED_JAVA_ACCESS) return false;
                return super.hasFeature(cx, featureIndex);
            }
        };
        Context cx = factory.enterContext();
        try {
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setOptimizationLevel(-1);
            cx.setInstructionObserverThreshold(5000);
            cx.setClassShutter(new ClassShutter() {
                @Override public boolean visibleToScripts(String fullClassName) { return false; }
            });
            Scriptable scope = cx.initStandardObjects();
            Scriptable hostObject = cx.newObject(scope);
            final Host callHost = host;
            ScriptableObject.putProperty(hostObject, "call", new BaseFunction() {
                @Override
                public Object call(Context c, Scriptable s, Scriptable thisObj, Object[] args) {
                    String op = args.length > 0 ? Context.toString(args[0]) : "";
                    String argText = args.length > 1 ? Context.toString(args[1]) : "null";
                    try {
                        if (System.currentTimeMillis() > deadline) throw new ScriptTimeout();
                        return callHost.call(op, argText);
                    } catch (ScriptTimeout e) {
                        throw e;
                    } catch (Throwable e) {
                        throw Context.throwAsScriptRuntimeEx(e);
                    }
                }
            });
            ScriptableObject.putProperty(scope, "__bs_host", hostObject);

            String source = "(function(){\n" + ctxPrelude() + "\n" + script + "\n"
                    + "if (typeof run !== 'function') throw new Error('MethodScript 必须定义 function run(ctx)');\n"
                    + "var __bs_out = run(__bs_ctx);\n"
                    + "return JSON.stringify(__bs_out === undefined ? null : __bs_out);\n})()";
            Object value = cx.evaluateString(scope, source, "method.js", 1, null);
            String text = Context.toString(value);
            JSONObject out;
            try {
                out = new JSONObject(text);
            } catch (Exception e) {
                throw new java.io.IOException("MethodScript 返回值不是合法 JSON 对象");
            }
            return out;
        } catch (ScriptTimeout e) {
            throw new java.io.IOException("MethodScript 超时（" + timeoutMs + "ms）");
        } catch (RhinoException e) {
            String msg = e.details();
            int line = e.lineNumber();
            throw new java.io.IOException("MethodScript 出错"
                    + (line > 0 ? "（method.js:" + line + "）" : "") + "：" + msg);
        } finally {
            Context.exit();
        }
    }

    private static String ctxPrelude() {
        return ""
                + "var __bs_ctx = (function(){\n"
                + "  var H = __bs_host;\n"
                + "  function jcall(op, arg){ return JSON.parse(H.call(op, JSON.stringify(arg === undefined ? null : arg))); }\n"
                + "  var perms = JSON.parse(H.call('permissions', 'null'));\n"
                + "  function can(p){ for (var i = 0; i < perms.length; i++) if (perms[i] === p) return true; return false; }\n"
                + "  function need(p){ if (!can(p)) throw new Error('MethodScript 未声明权限：' + p); }\n"
                + "  return {\n"
                + "    get plan(){ need('plan.read'); return jcall('plan', null); },\n"
                + "    get state(){ need('state.read'); return jcall('state', null); },\n"
                + "    get settings(){ need('settings.read'); return jcall('settings', null); },\n"
                + "    get favorites(){ need('favorites.read'); return jcall('favorites', null); },\n"
                + "    llm: function(messages, opts){\n"
                + "      need('llm.chat');\n"
                + "      opts = opts || {};\n"
                + "      var t = (opts.temperature === undefined) ? 0.6 : Number(opts.temperature);\n"
                + "      if (!isFinite(t)) t = 0.6;\n"
                + "      return jcall('llm', { messages: messages || [], temperature: t, tools: !!opts.tools });\n"
                + "    },\n"
                + "    tool: function(name, args){ return jcall('tool', { name: String(name), args: args || {} }); },\n"
                + "    trace: function(message){ H.call('trace', String(message)); }\n"
                + "  };\n"
                + "})();\n"
                + "var ctx = __bs_ctx;\n";
    }
}
