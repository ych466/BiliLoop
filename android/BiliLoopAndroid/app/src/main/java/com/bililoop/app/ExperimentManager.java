package com.bililoop.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Optional "agent improvement plan" client.
 *
 * <p>Consent is explicit and unbundled: agreementAccepted and optIn are stored
 * separately. Nothing is enrolled/sent unless optIn is true and a clientToken
 * exists. The user ID is server-generated and random; no MAC, IMEI, Android ID
 * or Bilibili account is involved.</p>
 *
 * <p>Only the control-plane server (strategy + metrics) is contacted. Local
 * LoopEngine state, snapshots and API keys are never uploaded.</p>
 */
final class ExperimentManager {
    static final String BASE_URL = "https://bili.tcraft.xyz:33106";
    static final String CONSENT_VERSION = "2026-12-22.1";
    private static final String PREFS = "bililoop_experiment";
    private static final String[] SUPPORTED_FRAMEWORKS = {
            "bililoop.v2-settings", "bililoop.v3-method", "bililoop.methodscript/v1"
    };
    private static final String[] CAPABILITIES = {
            "strategy-settings.v1", "strategy-method.v1", "strategy-script.v1",
            "methodscript.signed.v1", "consent.v1"
    };
    private static final String[] APPLY_KEYS = {
            "explorationMode", "extraPreferenceNote", "avoidTopics",
            "maxDurationMinutes", "enableWebSearch"
    };
    private static final String[] METHOD_KEYS = {
            "methodId", "methodInstructions", "methodModeSlots", "methodTemperature"
    };
    private static final String[] SCRIPT_PAYLOAD_KEYS = {
            "methodId", "script", "timeoutMs", "permissions", "signature"
    };
    private static final String[] SCRIPT_KEYS = {
            "methodScript", "methodScriptId", "methodScriptHash",
            "methodScriptParams", "methodScriptTimeoutMs",
            "methodScriptStrategyId", "methodScriptStrategyVersion",
            "methodScriptPermissions", "methodScriptSignature"
    };
    private static final int MAX_SCRIPT_CHARS = 64000;
    private static final int MAX_QUEUE = 500;
    private static final long[] QUEUE_RETRY_MS = {60_000L, 300_000L, 1_800_000L, 7_200_000L};

    private final Context ctx;
    private final LoopEngine engine;
    private final SharedPreferences prefs;
    private final Object queueLock = new Object();
    private final ExecutorService io = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "bililoop-experiment");
            t.setDaemon(true);
            return t;
        }
    });
    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "bililoop-experiment-ticker");
            t.setDaemon(true);
            return t;
        }
    });
    private volatile boolean started = false;
    private boolean tickerStarted = false;
    private volatile long lastSyncRequestAt = 0;
    private volatile int queueRetryAttempts = 0;
    private volatile long queueNextRetryAt = 0;
    private volatile String appVersion = "";

    ExperimentManager(Context context, LoopEngine engine) {
        this.ctx = context.getApplicationContext();
        this.engine = engine;
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------
    // Consent / status
    // ------------------------------------------------------------------

    private String appVersion() {
        if (appVersion.isEmpty()) {
            try {
                appVersion = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
                if (appVersion == null) appVersion = "0";
            } catch (Exception e) { appVersion = "0"; }
        }
        return appVersion;
    }

    private boolean agreementAccepted() {
        return prefs.getBoolean("agreementAccepted", false)
                && CONSENT_VERSION.equals(prefs.getString("consentVersion", ""));
    }

    private boolean optedIn() {
        return agreementAccepted() && prefs.getBoolean("optIn", false);
    }

    private File experimentSnapshotFile() {
        File dir = new File(ctx.getFilesDir(), "BiliLoop");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "experiment_base_snapshot.json");
    }

    /** Save the pre-experiment context before the first arm of an experiment is applied. */
    private void captureExperimentBaselineSnapshot(String experimentId) {
        try {
            JSONObject bundle = engine.exportContextBundle();
            File target = experimentSnapshotFile();
            File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(bundle.toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            if (!tmp.renameTo(target)) {
                try (FileOutputStream out = new FileOutputStream(target)) {
                    out.write(bundle.toString().getBytes(StandardCharsets.UTF_8));
                }
                tmp.delete();
            }
            prefs.edit().putString("snapshotExperimentId", experimentId)
                    .putLong("snapshotAt", System.currentTimeMillis()).apply();
        } catch (Exception e) {
            setLastError(e);
        }
    }

    private String readText(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) { return ""; }
    }

    /**
     * Emergency rollback: stop taking part in experiments, restore the
     * pre-experiment memory/history snapshot and baseline settings, and return
     * to the immutable base method. Bilibili login and API key are preserved.
     */
    JSONObject rollbackToBase(String reason) {
        String baseline = prefs.getString("baselineSettings", "");
        String snapText = readText(experimentSnapshotFile());
        boolean contextRestored = false;
        try {
            if (!snapText.isEmpty()) {
                engine.importContextBundle(new JSONObject(snapText));
                contextRestored = true;
            }
            if (!baseline.isEmpty()) {
                engine.saveSettings(baselineWithLocal(new JSONObject(baseline)));
            } else {
                engine.saveSettings(baselineWithLocal(null));
            }
            prefs.edit().putBoolean("optIn", false).putLong("optInAt", 0)
                    .remove("activeAssignment").remove("pendingAssignment")
                    .remove("activeDefault").remove("pendingDefault")
                    .remove("baselineSettings").remove("pendingRestore")
                    .remove("activeAssignment")
                    .putBoolean("pendingRestore", false)
                    .putString("lastError", "已回滚到 base 方法" + (reason == null || reason.isEmpty() ? "" : "：" + reason))
                    .apply();
            clearQueue();
            experimentSnapshotFile().delete();
            prefs.edit().remove("snapshotExperimentId").apply();
        } catch (Exception e) {
            setLastError(e);
        }
        JSONObject out = status();
        try {
            out.put("ok", true);
            out.put("contextRestored", contextRestored);
            out.put("reason", reason == null ? "" : reason);
        } catch (Exception ignored) {}
        return out;
    }

    private boolean hasClient() {
        return !prefs.getString("userId", "").isEmpty()
                && !prefs.getString("clientToken", "").isEmpty();
    }

    /** Content-addressed blind id: same strategy payload/version -> same code. */
    private static String strategyAnonId(JSONObject strategy) {
        if (strategy == null) return "";
        String hash = strategy.optString("payloadHash", "");
        return hash.length() >= 8 ? "ag_" + hash.substring(0, 8) : "";
    }

    JSONObject status() {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("consentVersion", CONSENT_VERSION);
            o.put("agreementAccepted", agreementAccepted());
            o.put("optIn", optedIn());
            o.put("enrolled", hasClient());
            o.put("userId", prefs.getString("userId", ""));
            o.put("queuedEvents", queueSize());
            o.put("droppedMetrics", prefs.getInt("droppedMetrics", 0));
            o.put("queueRetryAttempts", queueRetryAttempts);
            o.put("consentAt", prefs.getLong("agreementAt", 0));
            o.put("optInAt", prefs.getLong("optInAt", 0));
            o.put("enrolledAt", prefs.getLong("enrolledAt", 0));
            o.put("lastSyncAt", prefs.getLong("lastSyncAt", 0));
            o.put("lastError", prefs.getString("lastError", ""));
            String assignment = prefs.getString("activeAssignment", "");
            boolean pending = false;
            if (assignment.isEmpty()) {
                assignment = prefs.getString("pendingAssignment", "");
                pending = !assignment.isEmpty();
            }
            o.put("assignmentPending", pending);
            // The *currently effective* strategy is either the last safely
            // applied experiment assignment, or the last applied default
            // strategy. Never expose its label/id to the blind-test UI.
            JSONObject activeStrategy = null;
            String activeSource = "";
            String activeAssignment = prefs.getString("activeAssignment", "");
            if (!activeAssignment.isEmpty()) {
                JSONObject a = new JSONObject(activeAssignment);
                JSONObject st = a.optJSONObject("strategy");
                if (st != null) { activeStrategy = st; activeSource = "assignment"; }
            }
            if (activeStrategy == null) {
                String activeDefault = prefs.getString("activeDefault", "");
                if (!activeDefault.isEmpty()) {
                    activeStrategy = new JSONObject(activeDefault);
                    activeSource = "default";
                }
            }
            String activeAnon = strategyAnonId(activeStrategy);
            o.put("strategyAnonId", activeAnon);
            o.put("strategySource", activeSource);
            String pendingAnon = "";
            if (pending) {
                JSONObject pa = new JSONObject(assignment);
                pendingAnon = strategyAnonId(pa.optJSONObject("strategy"));
            }
            o.put("pendingStrategyAnonId", pendingAnon);
            if (!assignment.isEmpty()) {
                JSONObject a = new JSONObject(assignment);
                JSONObject pub = new JSONObject();
                JSONObject st = a.optJSONObject("strategy");
                pub.put("experimentId", a.optString("experimentId", ""));
                pub.put("armId", a.optString("armId", ""));
                pub.put("strategyAnonId", strategyAnonId(st));
                o.put("assignment", pub);
            } else {
                o.put("assignment", JSONObject.NULL);
            }
        } catch (Exception ignored) {}
        return o;
    }

    /**
     * Persist first-run agreement and optional opt-in, then (only when opted in)
     * enroll + sync. Network failure never invents consent; optIn remains stored
     * and the app can retry later.
     */
    JSONObject consent(boolean agreement, boolean optIn) {
        if (!agreement) throw new IllegalArgumentException("请先同意许可与隐私");
        long now = System.currentTimeMillis();
        SharedPreferences.Editor e = prefs.edit()
                .putBoolean("agreementAccepted", true)
                .putLong("agreementAt", now)
                .putString("consentVersion", CONSENT_VERSION)
                .putBoolean("optIn", optIn)
                .putLong("optInAt", optIn ? now : 0);
        if (!optIn) e.remove("lastError");
        e.apply();
        if (optIn) {
            try {
                enrollAndSyncBlocking();
            } catch (Exception ex) {
                setLastError(ex);
            }
        } else {
            clearQueue();
        }
        return status();
    }

    /** Withdraw from the optional program. The rest of the app is unaffected. */
    JSONObject optOut() {
        prefs.edit().putBoolean("optIn", false).putLong("optInAt", 0).apply();
        clearQueue();
        synchronized (this) {
            prefs.edit().remove("pendingAssignment").remove("pendingDefault")
                    .remove("pendingRestore").putBoolean("pendingRestore", true).apply();
        }
        // Risk: the experimental strategy may still be applied until the next
        // safe round boundary; tryBaselineIfSafe() will restore it there.
        io.execute(this::applyPendingIfSafe);
        return status();
    }

    /** Called once after the local engine is ready. No-op unless opted in. */
    void onAppStart() {
        started = true;
        ensureTicker();
        if (!optedIn()) return;
        lastSyncRequestAt = System.currentTimeMillis();
        io.execute(() -> {
            try {
                enrollAndSyncBlocking();
            } catch (Exception ex) {
                setLastError(ex);
            } finally {
                flushAsync();
            }
        });
    }

    /** Revalidate on foreground only after the server's 15-minute TTL window. */
    void onAppForeground() {
        if (!started || !optedIn()) return;
        long now = System.currentTimeMillis();
        if (now - lastSyncRequestAt < 30_000L) return;
        if (now - prefs.getLong("lastSyncAt", 0) >= 15 * 60_000L) onAppStart();
    }

    private synchronized void ensureTicker() {
        if (tickerStarted) return;
        tickerStarted = true;
        ticker.scheduleWithFixedDelay(() -> {
            try {
                if (optedIn()) {
                    onAppForeground();
                    flushAsync();
                }
            } catch (Throwable ignored) {}
        }, 60, 60, TimeUnit.SECONDS);
    }

    // ------------------------------------------------------------------
    // Enrollment + sync
    // ------------------------------------------------------------------

    private void enrollAndSyncBlocking() throws Exception {
        if (!optedIn()) return;
        synchronized (this) {
            if (!hasClient()) {
                JSONObject body = new JSONObject();
                body.put("appVersion", appVersion());
                body.put("platform", "android");
                body.put("consentVersion", CONSENT_VERSION);
                body.put("frameworks", new JSONArray(SUPPORTED_FRAMEWORKS));
                body.put("capabilities", new JSONArray(CAPABILITIES));
                body.put("modelFamily", modelFamily());
                JSONObject res = request("POST", "/v1/client/enroll", body, null);
                String uid = res.optString("userId", "");
                String tok = res.optString("clientToken", "");
                if (uid.isEmpty() || tok.isEmpty()) throw new IOException("注册响应缺少 userId/clientToken");
                prefs.edit().putString("userId", uid).putString("clientToken", tok)
                        .putLong("enrolledAt", System.currentTimeMillis()).apply();
            }
        }
        JSONObject st = engine.getUiState();
        JSONObject sync = new JSONObject();
        sync.put("appVersion", appVersion());
        sync.put("platform", "android");
        sync.put("frameworks", new JSONArray(SUPPORTED_FRAMEWORKS));
        sync.put("capabilities", new JSONArray(CAPABILITIES));
        sync.put("modelFamily", modelFamily());
        sync.put("experimentOptIn", optedIn());
        sync.put("clientRevision", prefs.getLong("manifestRevision", 0));
        JSONObject res = request("POST", "/v1/client/sync", sync, prefs.getString("clientToken", ""));
        prefs.edit().putLong("lastSyncAt", System.currentTimeMillis())
                .putLong("manifestRevision", res.optLong("manifestRevision", 0))
                .putString("lastError", "").apply();
        JSONObject assignment = res.optJSONObject("assignment");
        boolean killSwitch = res.optJSONObject("safety") != null
                && res.getJSONObject("safety").optBoolean("killSwitch", false);
        JSONObject freshDefault = killSwitch ? res.optJSONObject("defaultStrategy") : res.optJSONObject("defaultStrategy");
        SharedPreferences.Editor e = prefs.edit();
        if (!killSwitch && assignment != null) {
            e.putString("pendingAssignment", assignment.toString())
                    .remove("pendingDefault").putBoolean("pendingRestore", false);
        } else if (freshDefault != null) {
            e.remove("pendingAssignment").putString("pendingDefault", freshDefault.toString())
                    .putBoolean("pendingRestore", false);
        } else {
            boolean hadActive = !prefs.getString("activeAssignment", "").isEmpty()
                    || !prefs.getString("activeDefault", "").isEmpty();
            e.remove("pendingAssignment").remove("pendingDefault")
                    .putBoolean("pendingRestore", hadActive);
        }
        e.apply();
        // If a round is currently unfinished, keep the pending strategy for the
        // next safe boundary. Otherwise apply now.
        applyPendingIfSafe();
    }

    private String modelFamily() {
        try { return engine.getSettings().optString("model", ""); }
        catch (Exception e) { return ""; }
    }

    private synchronized void applyPendingIfSafe() {
        if (!isSafeBoundary()) return;
        if (!optedIn()) {
            // After opt-out, stop experiment use at the next safe boundary.
            if (prefs.getBoolean("pendingRestore", false)) {
                try {
                    String baseline = prefs.getString("baselineSettings", "");
                    if (!baseline.isEmpty()) engine.saveSettings(baselineWithLocal(new JSONObject(baseline)));
                    prefs.edit().remove("activeAssignment").remove("activeDefault")
                            .remove("baselineSettings")
                            .putBoolean("pendingRestore", false).apply();
                } catch (Exception ex) { setLastError(ex); }
            }
            return;
        }
        try {
            String pendingAssignment = prefs.getString("pendingAssignment", "");
            String pendingDefault = prefs.getString("pendingDefault", "");
            String activeAssignment = prefs.getString("activeAssignment", "");
            String activeDefault = prefs.getString("activeDefault", "");
            JSONObject baselineSettingsObj = null;
            String baselineText = prefs.getString("baselineSettings", "");
            if (!baselineText.isEmpty()) {
                try { baselineSettingsObj = new JSONObject(baselineText); }
                catch (Exception ignored) { baselineSettingsObj = null; }
            }
            // Capture the pre-experiment settings BEFORE the first strategy is applied.
            // All arms are applied over this immutable baseline, never over the previous arm.
            if (baselineSettingsObj == null && (activeAssignment.isEmpty() && activeDefault.isEmpty())) {
                baselineSettingsObj = engine.getSettings();
            }
            if (!pendingAssignment.isEmpty()) {
                JSONObject a = new JSONObject(pendingAssignment);
                JSONObject strategy = a.optJSONObject("strategy");
                if (strategy == null) throw new IOException("分组缺少 strategy");
                String expId = a.optString("experimentId", "");
                if (!expId.isEmpty() && !expId.equals(prefs.getString("snapshotExperimentId", ""))) {
                    captureExperimentBaselineSnapshot(expId);
                }
                JSONObject baseForArm = baselineSettingsObj == null ? engine.getSettings() : baselineSettingsObj;
                if (applyStrategy(strategy, baseForArm)) {
                    prefs.edit().putString("activeAssignment", a.toString())
                            .putString("baselineSettings", baseForArm.toString())
                            .remove("pendingAssignment").remove("activeDefault")
                            .putBoolean("pendingRestore", false).apply();
                    sendExposure(a);
                }
            } else if (!pendingDefault.isEmpty()) {
                JSONObject strategy = new JSONObject(pendingDefault);
                JSONObject baseForArm = baselineSettingsObj == null ? engine.getSettings() : baselineSettingsObj;
                if (applyStrategy(strategy, baseForArm)) {
                    prefs.edit().putString("activeDefault", strategy.toString())
                            .putString("baselineSettings", baseForArm.toString())
                            .remove("pendingDefault").remove("activeAssignment")
                            .putBoolean("pendingRestore", false).apply();
                }
            } else if (prefs.getBoolean("pendingRestore", false)) {
                String baseline = prefs.getString("baselineSettings", "");
                if (!baseline.isEmpty() && (!activeAssignment.isEmpty() || !activeDefault.isEmpty())) {
                    engine.saveSettings(baselineWithLocal(new JSONObject(baseline)));
                }
                prefs.edit().remove("activeAssignment").remove("activeDefault")
                        .remove("baselineSettings")
                        .putBoolean("pendingRestore", false).apply();
            }
        } catch (Exception ex) {
            setLastError(ex);
        }
    }

    private boolean isSafeBoundary() {
        try {
            JSONObject st = engine.getUiState();
            JSONObject r = st.optJSONObject("round");
            return r == null || r.optBoolean("isComplete", false);
        } catch (Exception e) {
            return false;
        }
    }

    /** Apply only the framework this app actually implements. */
    private boolean applyStrategy(JSONObject strategy) {
        return applyStrategy(strategy, engine.getSettings());
    }

    /** Apply one arm over the pre-experiment baseline, never over another arm's leftovers. */
    private boolean applyStrategy(JSONObject strategy, JSONObject baseline) {
        String framework = strategy.optString("framework", "");
        boolean methodLayer = "bililoop.v3-method".equals(framework);
        boolean scriptLayer = "bililoop.methodscript/v1".equals(framework);
        if (!"bililoop.v2-settings".equals(framework) && !methodLayer && !scriptLayer) {
            setErrorText("App 不支持策略框架：" + framework);
            return false;
        }
        String minApp = strategy.optString("minAppVersion", "");
        if (!minApp.isEmpty() && versionCompare(appVersion(), minApp) < 0) {
            setErrorText("策略需要更高版本：" + minApp);
            return false;
        }
        JSONArray reqCaps = strategy.optJSONArray("requiredCapabilities");
        if (reqCaps != null && reqCaps.length() > 0) {
            List<String> have = java.util.Arrays.asList(CAPABILITIES);
            for (int i = 0; i < reqCaps.length(); i++) {
                if (!have.contains(reqCaps.optString(i, ""))) {
                    setErrorText("缺少策略能力：" + reqCaps.optString(i, ""));
                    return false;
                }
            }
        }
        try {
            JSONObject payload = strategy.optJSONObject("payload");
            if (payload == null) return false;
            java.util.List<String> allowedAll = new java.util.ArrayList<>();
            if (scriptLayer) {
                // Signed script payload: no legacy settings/params injection.
                allowedAll.addAll(java.util.Arrays.asList(SCRIPT_PAYLOAD_KEYS));
            } else {
                allowedAll.addAll(java.util.Arrays.asList(APPLY_KEYS));
                if (methodLayer) allowedAll.addAll(java.util.Arrays.asList(METHOD_KEYS));
            }
            for (java.util.Iterator<String> it = payload.keys(); it.hasNext(); ) {
                String key = it.next();
                if (!allowedAll.contains(key)) {
                    setErrorText("App 不支持策略字段：" + key);
                    return false;
                }
            }
            if (methodLayer) {
                Object mid = payload.opt("methodId");
                if (!(mid instanceof String) || ((String) mid).trim().isEmpty()
                        || ((String) mid).trim().length() > 80
                        || ((String) mid).trim().matches(".*[\\r\\n].*")) {
                    setErrorText("v3 策略需要 1–80 字单行 methodId");
                    return false;
                }
                if (payload.has("methodInstructions")) {
                    Object mi = payload.opt("methodInstructions");
                    if (!(mi instanceof String) || ((String) mi).trim().length() > 2000) {
                        setErrorText("methodInstructions 必须是不超过 2000 字的字符串");
                        return false;
                    }
                }
                if (payload.has("methodModeSlots")) {
                    Object rawSlots = payload.opt("methodModeSlots");
                    if (!(rawSlots instanceof JSONArray)) {
                        setErrorText("methodModeSlots 必须是含 5 个 mode 的数组");
                        return false;
                    }
                    JSONArray slots = (JSONArray) rawSlots;
                    if (slots.length() != 5) {
                        setErrorText("methodModeSlots 必须恰好 5 项");
                        return false;
                    }
                    java.util.List<String> valid = java.util.Arrays.asList("exploit", "adjacent", "explore", "probe");
                    for (int i = 0; i < slots.length(); i++) {
                        Object m = slots.opt(i);
                        if (!(m instanceof String) || !valid.contains(m)) {
                            setErrorText("methodModeSlots 含非法 mode：" + m);
                            return false;
                        }
                    }
                }
                if (payload.has("methodTemperature")) {
                    Object rawTemp = payload.opt("methodTemperature");
                    if (!(rawTemp instanceof Number)
                            || Double.isNaN(((Number) rawTemp).doubleValue())
                            || ((Number) rawTemp).doubleValue() < 0
                            || ((Number) rawTemp).doubleValue() > 1.5) {
                        setErrorText("methodTemperature 必须在 0–1.5 之间");
                        return false;
                    }
                }
            }
            java.util.List<String> scriptPermissions = null;
            if (scriptLayer) {
                if (!jsonArrayHas(reqCaps, "strategy-script.v1")
                        || !jsonArrayHas(reqCaps, "methodscript.signed.v1")) {
                    setErrorText("MethodScript 必须声明 strategy-script.v1 与 methodscript.signed.v1 能力");
                    return false;
                }
                Object mid = payload.opt("methodId");
                if (!(mid instanceof String) || ((String) mid).trim().isEmpty()
                        || ((String) mid).trim().length() > 80
                        || ((String) mid).trim().matches(".*[\\r\\n].*")) {
                    setErrorText("MethodScript 需要 1–80 字单行 methodId");
                    return false;
                }
                Object script = payload.opt("script");
                if (!(script instanceof String) || ((String) script).trim().isEmpty()
                        || ((String) script).length() > MAX_SCRIPT_CHARS) {
                    setErrorText("MethodScript 需要 1–" + MAX_SCRIPT_CHARS + " 字 script");
                    return false;
                }
                int timeoutMs = 120000;
                if (payload.has("timeoutMs")) {
                    Object tv = payload.opt("timeoutMs");
                    if (!(tv instanceof Number) || ((Number) tv).doubleValue() != ((Number) tv).intValue()
                            || ((Number) tv).intValue() < 1000 || ((Number) tv).intValue() > 180000) {
                        setErrorText("MethodScript timeoutMs 必须在 1000–180000 之间");
                        return false;
                    }
                    timeoutMs = ((Number) tv).intValue();
                }
                Object sig = payload.opt("signature");
                if (!(sig instanceof String) || ((String) sig).trim().isEmpty()
                        || ((String) sig).length() > 4096) {
                    setErrorText("MethodScript 缺少合法 signature");
                    return false;
                }
                try {
                    scriptPermissions = MethodScriptSecurity.verifyStrategy(
                            strategy.optString("id", ""), strategy.optString("version", ""),
                            ((String) mid).trim(), payload.opt("permissions"), timeoutMs,
                            (String) script, (String) sig);
                } catch (Exception secErr) {
                    setErrorText("MethodScript 安全校验失败：" + secErr.getMessage());
                    return false;
                }
            }
            JSONObject merged = new JSONObject((baseline == null ? engine.getSettings() : baseline).toString());
            for (String k : APPLY_KEYS) {
                if (payload.has(k)) merged.put(k, payload.get(k));
            }
            if (methodLayer) {
                for (String k : METHOD_KEYS) if (payload.has(k)) merged.put(k, payload.get(k));
            }
            if (!scriptLayer) {
                // Removing the keys from the merged policy makes ordinary
                // experiment arms and a base rollback stop executing any script.
                merged.put("methodScript", "");
                merged.put("methodScriptId", "");
                merged.put("methodScriptHash", "");
                merged.put("methodScriptParams", "{}");
                merged.put("methodScriptTimeoutMs", 120000);
                merged.put("methodScriptStrategyId", "");
                merged.put("methodScriptStrategyVersion", "");
                merged.put("methodScriptPermissions", "[]");
                merged.put("methodScriptSignature", "");
            } else {
                merged.put("methodScript", payload.optString("script", ""));
                merged.put("methodScriptId", payload.optString("methodId", "").trim());
                merged.put("methodScriptHash", strategy.optString("payloadHash", ""));
                merged.put("methodScriptParams", "{}");
                Object tv = payload.opt("timeoutMs");
                merged.put("methodScriptTimeoutMs", tv instanceof Number ? ((Number) tv).intValue() : 120000);
                merged.put("methodScriptStrategyId", strategy.optString("id", ""));
                merged.put("methodScriptStrategyVersion", strategy.optString("version", ""));
                merged.put("methodScriptPermissions", MethodScriptSecurity.permissionArray(scriptPermissions).toString());
                merged.put("methodScriptSignature", payload.optString("signature", "").trim());
            }
            // A baseline is a snapshot of experiment-managed fields only. The user
            // may have configured their API Key, chosen a UI mode or finished the
            // onboarding after that snapshot; never let a stale baseline erase
            // those local-only settings.
            engine.saveSettings(baselineWithLocal(merged));
            prefs.edit().remove("lastError").apply();
            return true;
        } catch (Exception e) {
            setLastError(e);
            return false;
        }
    }

    /** Experiment-managed fields are the only keys a baseline may restore. */
    private static boolean isManagedSetting(String key) {
        for (String k : APPLY_KEYS) if (k.equals(key)) return true;
        for (String k : METHOD_KEYS) if (k.equals(key)) return true;
        for (String k : SCRIPT_KEYS) if (k.equals(key)) return true;
        return false;
    }

    private static boolean jsonArrayHas(JSONArray arr, String value) {
        if (arr == null) return false;
        for (int i = 0; i < arr.length(); i++)
            if (value.equals(arr.optString(i, ""))) return true;
        return false;
    }

    /**
     * Merge a baseline (or a baseline+arm payload) with the current settings,
     * keeping every local-only key from current. Used both when applying an arm
     * and when restoring a baseline after leaving the experiment.
     */
    private JSONObject baselineWithLocal(JSONObject baseline) throws Exception {
        JSONObject current = engine.getSettings();
        JSONObject merged = new JSONObject((baseline == null ? current : baseline).toString());
        java.util.Iterator<String> it = current.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (!isManagedSetting(k)) merged.put(k, current.get(k));
        }
        return merged;
    }

    private static int versionCompare(String a, String b) {
        String[] aa = a.split("[^0-9]+"), bb = b.split("[^0-9]+");
        int n = Math.max(aa.length, bb.length);
        for (int i = 0; i < n; i++) {
            int x = 0, y = 0;
            try { if (i < aa.length && !aa[i].isEmpty()) x = Integer.parseInt(aa[i]); } catch (Exception ignored) {}
            try { if (i < bb.length && !bb[i].isEmpty()) y = Integer.parseInt(bb[i]); } catch (Exception ignored) {}
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    // ------------------------------------------------------------------
    // Metrics
    // ------------------------------------------------------------------

    /**
     * Called by LocalHttpServer after /api/feedback. We only report a "round"
     * event once the round is complete. No bvid, no per-video verdict leaves
     * the phone; only itemsShown / likeCount / completed.
     */
    void afterFeedback(JSONObject state) {
        if (!optedIn()) return;
        JSONObject round = state.optJSONObject("round");
        try {
            if (round != null && round.optBoolean("isComplete", false)) {
                reportCompletedRound(round);
            }
        } catch (Exception e) { setLastError(e); }
        // The HTTP layer keeps a just-completed round in place until this hook returns,
        // so a pending assignment can be applied before the next round is promoted.
        applyPendingIfSafe();
    }

    private void reportCompletedRound(JSONObject round) {
        try {
            String active = prefs.getString("activeAssignment", "");
            if (active.isEmpty()) return;
            JSONObject a = new JSONObject(active);
            String armId = a.optString("armId", "");
            String expId = a.optString("experimentId", "");
            if (armId.isEmpty() || expId.isEmpty()) return;
            int number = round.optInt("number", 0);
            String key = expId + "|" + armId + "|" + number;
            if (key.equals(prefs.getString("lastReportedRoundKey", ""))) return;
            JSONArray items = round.optJSONArray("items");
            int shown = items == null ? 0 : items.length();
            int likes = 0;
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it != null && it.optInt("verdict", -1) == 1) likes++;
            }
            JSONObject data = new JSONObject();
            data.put("roundId", "r" + number);
            data.put("itemsShown", shown);
            data.put("likeCount", likes);
            data.put("completed", true);
            JSONObject ev = baseEvent("round", "round:" + prefs.getString("userId", "") + ":" + expId + ":" + armId + ":" + number, expId, armId);
            ev.put("data", data);
            enqueue(ev);
            prefs.edit().putString("lastReportedRoundKey", key).apply();
            flushAsync();
        } catch (Exception e) { setLastError(e); }
    }

    private void sendExposure(JSONObject assignment) {
        try {
            String expId = assignment.optString("experimentId", "");
            String armId = assignment.optString("armId", "");
            if (expId.isEmpty() || armId.isEmpty()) return;
            String exposureKey = expId + "|" + armId;
            if (exposureKey.equals(prefs.getString("exposureSentKey", ""))) return;
            JSONObject ev = baseEvent("exposure", "exposure:" + prefs.getString("userId", "") + ":" + expId + ":" + armId, expId, armId);
            JSONObject data = new JSONObject();
            data.put("manifestRevision", prefs.getLong("manifestRevision", 0));
            JSONObject strategy = assignment.optJSONObject("strategy");
            if (strategy != null) {
                data.put("strategyId", strategy.optString("id", ""));
                data.put("strategyVersion", strategy.optString("version", ""));
            }
            ev.put("data", data);
            enqueue(ev);
            prefs.edit().putString("exposureSentKey", exposureKey).apply();
            flushAsync();
        } catch (Exception e) { setLastError(e); }
    }

    private JSONObject baseEvent(String kind, String eventId, String expId, String armId) throws Exception {
        JSONObject ev = new JSONObject();
        ev.put("eventId", eventId);
        ev.put("appVersion", appVersion());
        ev.put("experimentId", expId);
        ev.put("armId", armId);
        ev.put("kind", kind);
        ev.put("seq", nextSeq());
        ev.put("clientTime", System.currentTimeMillis());
        return ev;
    }

    private synchronized int nextSeq() {
        int s = prefs.getInt("seq", 0) + 1;
        prefs.edit().putInt("seq", s).apply();
        return s;
    }

    private void enqueue(JSONObject ev) {
        synchronized (queueLock) {
            JSONArray q = readQueueLocked();
            q.put(ev);
            int dropped = 0;
            while (q.length() > MAX_QUEUE) { q.remove(0); dropped++; }
            SharedPreferences.Editor editor = prefs.edit().putString("metricQueue", q.toString());
            if (dropped > 0) editor.putInt("droppedMetrics", prefs.getInt("droppedMetrics", 0) + dropped);
            editor.apply();
        }
    }

    private int queueSize() {
        synchronized (queueLock) { return readQueueLocked().length(); }
    }

    private void clearQueue() {
        synchronized (queueLock) {
            queueRetryAttempts = 0; queueNextRetryAt = 0;
            prefs.edit().remove("metricQueue").apply();
        }
    }

    private JSONArray readQueueLocked() {
        try {
            String s = prefs.getString("metricQueue", "");
            if (!s.isEmpty()) return new JSONArray(s);
        } catch (Exception ignored) {}
        return new JSONArray();
    }

    private void flushAsync() {
        if (!optedIn() || !hasClient()) return;
        if (queueSize() == 0) return;
        if (System.currentTimeMillis() < queueNextRetryAt) return;
        io.execute(this::flushBlocking);
    }

    private void flushBlocking() {
        if (!optedIn() || !hasClient()) return;
        synchronized (queueLock) {
            JSONArray q = readQueueLocked();
            if (q.length() == 0) return;
            try {
                JSONObject body = new JSONObject().put("events", q);
                JSONObject res = request("POST", "/v1/metrics", body, prefs.getString("clientToken", ""));
                int handled = res.optInt("accepted", 0) + res.optInt("duplicates", 0);
                if (handled <= 0) return;
                JSONArray rest = new JSONArray();
                for (int i = handled; i < q.length(); i++) rest.put(q.get(i));
                prefs.edit().putString("metricQueue", rest.toString()).apply();
                prefs.edit().remove("lastError").apply();
                queueRetryAttempts = 0;
                queueNextRetryAt = 0;
            } catch (Exception ex) {
                setLastError(ex);
                int idx = Math.min(queueRetryAttempts, QUEUE_RETRY_MS.length - 1);
                queueRetryAttempts++;
                queueNextRetryAt = System.currentTimeMillis() + QUEUE_RETRY_MS[idx];
            }
        }
    }

    // ------------------------------------------------------------------
    // Tiny HTTP helper
    // ------------------------------------------------------------------

    private JSONObject request(String method, String path, JSONObject body, String bearer) throws Exception {
        HttpURLConnection c = null;
        try {
            URL url = new URL(BASE_URL + path);
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "BiliLoop/" + appVersion() + " (Android " + Build.VERSION.RELEASE + ")");
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
            c.setDoOutput(body != null);
            if (body != null) {
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = "";
            if (in != null) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[4096]; int n;
                while ((n = in.read(b)) > 0) buf.write(b, 0, n);
                in.close();
                text = buf.toString("UTF-8");
            }
            JSONObject res;
            try { res = text.isEmpty() ? new JSONObject() : new JSONObject(text); }
            catch (Exception e) { throw new IOException("实验服务返回非 JSON (HTTP " + code + ")"); }
            if (code < 200 || code >= 300) {
                throw new IOException("实验服务 HTTP " + code + "：" + res.optString("error", "请求失败"));
            }
            return res;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void setLastError(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.isEmpty()) msg = e.getClass().getSimpleName();
        prefs.edit().putString("lastError", msg).apply();
    }

    private void setErrorText(String msg) {
        prefs.edit().putString("lastError", msg).apply();
    }
}
