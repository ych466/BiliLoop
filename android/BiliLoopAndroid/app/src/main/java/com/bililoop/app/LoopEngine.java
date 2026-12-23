package com.bililoop.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Owns the standalone on-device state. All local API calls go through this
 * class, so phone interactions never need a desktop or network server.
 */
public class LoopEngine {
    private final File dir;
    private final File stateFile;
    private final File ledgerFile;
    private final Object lock = new Object();
    private final Object ledgerLock = new Object();
    private final BiliClient bili;
    private final LoopAgent agent;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "bililoop-worker");
            t.setDaemon(true);
            return t;
        }
    });

    private JSONObject state;
    private boolean generating = false;
    private long pipelineEpoch = 0;
    private String error = null;
    private String qrKey = "";
    private String qrUrl = "";
    private String qrImage = "";

    public LoopEngine(File dataDir) {
        dir = dataDir;
        if (!dir.exists()) dir.mkdirs();
        stateFile = new File(dir, "state.json");
        ledgerFile = new File(dir, "ledger.jsonl");
        bili = new BiliClient(dir);
        agent = new LoopAgent(bili);
        load();
    }

    private void load() {
        JSONObject loaded = null;
        try {
            if (stateFile.exists()) loaded = new JSONObject(readText(stateFile));
        } catch (Exception ignored) {}
        state = loaded == null ? new JSONObject() : loaded;
        try {
            ensureDefaults();
        } catch (Exception e) {
            state = new JSONObject();
            try { ensureDefaults(); } catch (Exception ignored) {}
        }
        synchronized (lock) {
            recoverPipelineLocked();
            try { saveLocked(); } catch (Exception ignored) {}
        }
    }

    private void ensureDefaults() throws Exception {
        if (!state.has("version")) state.put("version", 1);
        if (!state.has("rounds") || state.optJSONArray("rounds") == null) state.put("rounds", new JSONArray());
        if (!state.has("settings") || state.optJSONObject("settings") == null) state.put("settings", defaultSettings());
        JSONObject s = state.getJSONObject("settings");
        JSONObject ds = defaultSettings();
        for (java.util.Iterator<String> it = ds.keys(); it.hasNext(); ) {
            String k = it.next();
            if (!s.has(k)) s.put(k, ds.opt(k));
        }
        if (!state.has("memory") || state.optJSONObject("memory") == null) state.put("memory", defaultMemory());
        JSONObject m = state.getJSONObject("memory");
        JSONObject dm = defaultMemory();
        for (java.util.Iterator<String> it = dm.keys(); it.hasNext(); ) {
            String k = it.next();
            if (!m.has(k)) m.put(k, dm.opt(k));
        }
        if (!state.has("account") || state.optJSONObject("account") == null) {
            state.put("account", new JSONObject().put("loggedIn", false).put("uname", "").put("mid", 0));
        }
        // v2: migrate old memory traits → code-counted belief ledger (idempotent).
        // Never let a migration bug flow into load()'s reset-on-exception path.
        try {
            TasteLedger.ensure(state);
        } catch (Exception e) {
            state.remove("taste");
        }
    }

    private static JSONObject defaultSettings() throws Exception {
        JSONObject s = new JSONObject();
        s.put("apiBaseUrl", "https://api.deepseek.com/v1");
        s.put("apiKey", "");
        s.put("model", "deepseek-chat");
        s.put("maxDurationMinutes", 20);
        s.put("explorationMode", "balanced");
        s.put("enableWebSearch", true);
        s.put("extraPreferenceNote", "");
        s.put("avoidTopics", "");
        s.put("maxToolRounds", 20);
        s.put("maxToolCalls", 70);
        // Optional method-layer fields. Empty defaults preserve the v2 behavior.
        s.put("methodId", "");
        s.put("methodInstructions", "");
        s.put("methodModeSlots", new JSONArray());
        s.put("methodTemperature", 0.6);
        s.put("methodScript", "");
        s.put("methodScriptId", "");
        s.put("methodScriptHash", "");
        s.put("methodScriptParams", "{}");
        s.put("methodScriptTimeoutMs", 120000);
        s.put("methodScriptStrategyId", "");
        s.put("methodScriptStrategyVersion", "");
        s.put("methodScriptPermissions", "[]");
        s.put("methodScriptSignature", "");
        s.put("immersiveMode", false);
        s.put("immersiveChosen", false);
        s.put("setupGuideDone", false);
        return s;
    }

    private static JSONObject defaultMemory() throws Exception {
        JSONObject m = new JSONObject();
        m.put("traits", new JSONArray());
        m.put("openQuestions", new JSONArray());
        m.put("searchTips", new JSONArray());
        m.put("nextQueries", new JSONArray());
        m.put("recentContext", "");
        m.put("lastLearned", "");
        m.put("lastUncertain", "");
        m.put("updatedAt", 0);
        return m;
    }

    private static String readText(File file) throws IOException {
        java.io.FileInputStream in = new java.io.FileInputStream(file);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally { in.close(); }
    }

    private void saveLocked() {
        try {
            File temp = new File(dir, "state.json.tmp");
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(state.toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            if (!temp.renameTo(stateFile)) {
                try (FileOutputStream out = new FileOutputStream(stateFile)) {
                    out.write(state.toString().getBytes(StandardCharsets.UTF_8));
                }
                temp.delete();
            }
        } catch (Exception e) {
            throw new IllegalStateException("保存状态失败：" + e.getMessage(), e);
        }
    }

    private void ledger(String type, JSONObject data) {
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT);
            fmt.setTimeZone(TimeZone.getDefault());
            JSONObject entry = new JSONObject();
            entry.put("ts", fmt.format(new Date()));
            entry.put("type", type);
            entry.put("data", data == null ? new JSONObject() : data);
            synchronized (ledgerLock) {
                try (FileOutputStream out = new FileOutputStream(ledgerFile, true)) {
                    out.write((entry.toString() + "\n").getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Exception ignored) {}
    }

    private JSONObject pendingLocked() {
        JSONArray rounds = state.optJSONArray("rounds");
        if (rounds == null) return null;
        for (int i = rounds.length() - 1; i >= 0; i--) {
            JSONObject r = rounds.optJSONObject(i);
            if (r != null && "pending".equals(r.optString("status", ""))) return r;
        }
        return null;
    }

    private JSONObject roundByNumberLocked(int number) {
        JSONArray rounds = state.optJSONArray("rounds");
        if (rounds == null) return null;
        for (int i = 0; i < rounds.length(); i++) {
            JSONObject r = rounds.optJSONObject(i);
            if (r != null && JsonUtil.optInt(r, "number", 0) == number) return r;
        }
        return null;
    }

    private static boolean isRated(JSONObject item) {
        return item != null && item.opt("verdict") instanceof Number;
    }

    private static boolean roundComplete(JSONObject round) {
        JSONArray items = round == null ? null : round.optJSONArray("items");
        if (items == null || items.length() == 0) return false;
        for (int i = 0; i < items.length(); i++) if (!isRated(items.optJSONObject(i))) return false;
        return true;
    }

    private static JSONObject accountOf(JSONObject state) {
        JSONObject a = state.optJSONObject("account");
        if (a == null) {
            a = new JSONObject();
            try { a.put("loggedIn", false).put("uname", "").put("mid", 0); } catch (Exception ignored) {}
        }
        return a;
    }

    private JSONObject getUiStateLocked() {
        try {
            JSONObject out = new JSONObject();
            out.put("configured", isConfiguredLocked());
            out.put("generating", generating);
            JSONObject pending = pendingLocked();
            boolean playable = pending != null && !roundComplete(pending);
            out.put("error", error == null || playable ? JSONObject.NULL : error);
            out.put("account", JsonUtil.copy(accountOf(state)));
            JSONObject undoItem = undoableItemLocked(pending);
            out.put("canUndo", undoItem != null);
            out.put("undoBvid", undoItem == null ? "" : undoItem.optString("bvid", ""));
            JSONObject pref = state.optJSONObject("prefetch");
            if (pref == null) {
                out.put("prefetch", JSONObject.NULL);
            } else {
                JSONObject po = new JSONObject();
                po.put("number", JsonUtil.optInt(pref, "number", 0));
                po.put("status", pref.optString("status", ""));
                po.put("error", pref.optString("error", ""));
                po.put("phase", pref.optString("phase", ""));
                po.put("startedAt", JsonUtil.optLong(pref, "startedAt", 0));
                po.put("finishedAt", JsonUtil.optLong(pref, "finishedAt", 0));
                po.put("reflectMs", JsonUtil.optLong(pref, "reflectMs", 0));
                po.put("generateMs", JsonUtil.optLong(pref, "generateMs", 0));
                JSONObject pr = pref.optJSONObject("round");
                if (pr != null) {
                    JSONArray modes = new JSONArray();
                    JSONArray titles = new JSONArray();
                    JSONArray topics = new JSONArray();
                    JSONArray ages = new JSONArray();
                    JSONArray hot = new JSONArray();
                    long nowSec = System.currentTimeMillis() / 1000L;
                    JSONArray its = pr.optJSONArray("items");
                    if (its != null) for (int i = 0; i < its.length(); i++) {
                        JSONObject it = its.optJSONObject(i);
                        if (it != null) {
                            modes.put(it.optString("mode", ""));
                            titles.put(it.optString("title", ""));
                            topics.put(it.optString("topic", ""));
                            long pub = it.optLong("pubdate", 0);
                            ages.put(pub > 0 ? Math.max(0, (nowSec - pub) / 86400L) : -1);
                            hot.put(it.optBoolean("isHot", false));
                        }
                    }
                    // The frontend can warm up the first video of the prefetched
                    // next round while the current round's last item is playing.
                    // Only the first item is exposed (small payload; enough to preload).
                    if (its != null && its.length() > 0) {
                        JSONObject first = its.optJSONObject(0);
                        if (first != null) {
                            JSONObject fi = new JSONObject();
                            fi.put("bvid", first.optString("bvid", ""));
                            fi.put("cid", JsonUtil.optLong(first, "cid", 0));
                            fi.put("aid", JsonUtil.optLong(first, "aid", 0));
                            fi.put("title", first.optString("title", ""));
                            fi.put("durationSec", JsonUtil.optInt(first, "durationSec", 0));
                            po.put("firstItem", fi);
                        }
                    }
                    po.put("modes", modes);
                    po.put("titles", titles);
                    po.put("topics", topics);
                    po.put("ages", ages);
                    po.put("hot", hot);
                    po.put("goal", pr.optString("goal", ""));
                    if (pr.has("critic")) po.put("critic", pr.opt("critic"));
                    po.put("searchSummary", pr.optString("searchSummary", ""));
                }
                out.put("prefetch", po);
            }
            if (pending == null) {
                out.put("round", JSONObject.NULL);
            } else {
                JSONObject r = new JSONObject();
                r.put("number", JsonUtil.optInt(pending, "number", 0));
                r.put("isComplete", roundComplete(pending));
                r.put("goal", pending.optString("goal", ""));
                r.put("searchSummary", pending.optString("searchSummary", ""));
                JSONArray arr = new JSONArray();
                JSONArray items = pending.optJSONArray("items");
                if (items != null) for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.optJSONObject(i);
                    if (it == null) continue;
                    JSONObject row = new JSONObject();
                    row.put("index", i);
                    row.put("bvid", it.optString("bvid", ""));
                    row.put("aid", JsonUtil.optLong(it, "aid", 0));
                    row.put("cid", JsonUtil.optLong(it, "cid", 0));
                    row.put("title", it.optString("title", ""));
                    row.put("creator", it.optString("creator", ""));
                    row.put("coverUrl", it.optString("coverUrl", ""));
                    row.put("durationSec", JsonUtil.optInt(it, "durationSec", 0));
                    row.put("duration", JsonUtil.formatDuration(JsonUtil.optInt(it, "durationSec", 0)));
                    row.put("pubdate", JsonUtil.optLong(it, "pubdate", 0));
                    row.put("isHot", it.optBoolean("isHot", false));
                    row.put("source", it.optString("source", ""));
                    row.put("topic", it.optString("topic", ""));
                    row.put("mode", it.optString("mode", ""));
                    row.put("why", it.optString("why", ""));
                    row.put("probe", it.optString("probe", ""));
                    row.put("watchRatio", it.has("watchRatio") ? it.opt("watchRatio") : JSONObject.NULL);
                    row.put("completion", it.optString("completion", ""));
                    row.put("verdict", it.has("verdict") ? it.opt("verdict") : JSONObject.NULL);
                    arr.put(row);
                }
                r.put("items", arr);
                out.put("round", r);
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public JSONObject getUiState() {
        synchronized (lock) { return getUiStateLocked(); }
    }

    private boolean isConfiguredLocked() {
        JSONObject s = state.optJSONObject("settings");
        return s != null && !BiliClient.isBlank(s.optString("apiKey", ""))
                && !BiliClient.isBlank(s.optString("apiBaseUrl", ""))
                && !BiliClient.isBlank(s.optString("model", ""));
    }

    public JSONObject getSettings() {
        synchronized (lock) { return JsonUtil.copy(state.optJSONObject("settings")); }
    }

    public JSONObject saveSettings(JSONObject in) throws Exception {
        synchronized (lock) {
            JSONObject s = state.optJSONObject("settings");
            if (s == null) { s = defaultSettings(); state.put("settings", s); }
            String beforeSig = generationSettingsSig(s);
            JSONObject ds = defaultSettings();
            String base = in.optString("apiBaseUrl", s.optString("apiBaseUrl", ds.optString("apiBaseUrl", ""))).trim();
            if (base.isEmpty()) base = ds.optString("apiBaseUrl", "");
            s.put("apiBaseUrl", base);
            s.put("apiKey", in.optString("apiKey", s.optString("apiKey", "")).trim());
            String model = in.optString("model", s.optString("model", "deepseek-chat")).trim();
            s.put("model", model.isEmpty() ? "deepseek-chat" : model);
            s.put("maxDurationMinutes", Math.max(0, Math.min(180, in.optInt("maxDurationMinutes", JsonUtil.optInt(s, "maxDurationMinutes", 20)))));
            String mode = in.optString("explorationMode", s.optString("explorationMode", "balanced"));
            if (!("balanced".equals(mode) || "conservative".equals(mode) || "curious".equals(mode))) mode = "balanced";
            s.put("explorationMode", mode);
            s.put("enableWebSearch", in.optBoolean("enableWebSearch", s.optBoolean("enableWebSearch", true)));
            s.put("extraPreferenceNote", in.optString("extraPreferenceNote", s.optString("extraPreferenceNote", "")).trim());
            s.put("avoidTopics", in.optString("avoidTopics", s.optString("avoidTopics", "")).trim());
            s.put("maxToolRounds", 20);
            s.put("maxToolCalls", 70);
            String methodId = in.optString("methodId", s.optString("methodId", "")).trim();
            if (methodId.length() > 80) methodId = methodId.substring(0, 80);
            s.put("methodId", methodId);
            String methodInstructions = in.optString("methodInstructions", s.optString("methodInstructions", "")).trim();
            if (methodInstructions.length() > 2000) methodInstructions = methodInstructions.substring(0, 2000);
            s.put("methodInstructions", methodInstructions);
            s.put("methodModeSlots", normalizedMethodSlots(
                    in.has("methodModeSlots") ? in.optJSONArray("methodModeSlots") : s.optJSONArray("methodModeSlots")));
            double methodTemp = in.optDouble("methodTemperature", s.optDouble("methodTemperature", 0.6));
            if (Double.isNaN(methodTemp)) methodTemp = 0.6;
            s.put("methodTemperature", Math.max(0.0, Math.min(1.5, methodTemp)));
            // Preserve MethodScript keys when the UI saves unrelated settings;
            // experiment application explicitly sets/clears them.
            if (in.has("methodScript")) s.put("methodScript", in.optString("methodScript", ""));
            if (in.has("methodScriptId")) s.put("methodScriptId", in.optString("methodScriptId", "").trim());
            if (in.has("methodScriptHash")) s.put("methodScriptHash", in.optString("methodScriptHash", ""));
            if (in.has("methodScriptParams")) s.put("methodScriptParams", in.optString("methodScriptParams", "{}"));
            if (in.has("methodScriptTimeoutMs")) {
                s.put("methodScriptTimeoutMs", Math.max(1000, Math.min(180000,
                        in.optInt("methodScriptTimeoutMs", 120000))));
            }
            if (in.has("methodScriptStrategyId")) s.put("methodScriptStrategyId", in.optString("methodScriptStrategyId", "").trim());
            if (in.has("methodScriptStrategyVersion")) s.put("methodScriptStrategyVersion", in.optString("methodScriptStrategyVersion", "").trim());
            if (in.has("methodScriptPermissions")) s.put("methodScriptPermissions", in.optString("methodScriptPermissions", "[]"));
            if (in.has("methodScriptSignature")) s.put("methodScriptSignature", in.optString("methodScriptSignature", ""));
            s.put("immersiveMode", in.optBoolean("immersiveMode", s.optBoolean("immersiveMode", false)));
            s.put("immersiveChosen", in.optBoolean("immersiveChosen", s.optBoolean("immersiveChosen", false)));
            s.put("setupGuideDone", in.optBoolean("setupGuideDone", s.optBoolean("setupGuideDone", false)));
            String afterSig = generationSettingsSig(s);
            boolean promptChanged = !beforeSig.equals(afterSig);
            saveLocked();
            ledger("settings_updated", new JSONObject().put("model", s.optString("model", "")));
            if (promptChanged) {
                // A ready/in-flight prefetch was produced under the old prompt or
                // hard constraints. Drop it and let the worker restart while the
                // current round is still playable; a running job is invalidated
                // by the epoch check.
                pipelineEpoch++;
                generating = false;
                error = null;
                state.remove("prefetch");
                try {
                    saveLocked();
                    ledger("prefetch_invalidated", new JSONObject().put("reason", "settings_changed"));
                } catch (Exception ignored) {}
                advancePipelineLocked();
            }
            return JsonUtil.copy(s);
        }
    }

    private static String generationSettingsSig(JSONObject s) {
        JSONArray methodSlots = s.optJSONArray("methodModeSlots");
        return "base=" + s.optString("apiBaseUrl", "")
                + "|model=" + s.optString("model", "")
                + "|mode=" + s.optString("explorationMode", "balanced")
                + "|max=" + JsonUtil.optInt(s, "maxDurationMinutes", 20)
                + "|web=" + s.optBoolean("enableWebSearch", true)
                + "|extra=" + s.optString("extraPreferenceNote", "")
                + "|avoid=" + s.optString("avoidTopics", "")
                + "|methodId=" + s.optString("methodId", "")
                + "|methodInstructions=" + s.optString("methodInstructions", "")
                + "|methodSlots=" + (methodSlots == null ? "" : methodSlots.toString())
                + "|methodTemp=" + s.optDouble("methodTemperature", 0.6)
                + "|methodScriptId=" + s.optString("methodScriptId", "")
                + "|methodScriptHash=" + s.optString("methodScriptHash", "")
                + "|methodScriptSig=" + s.optString("methodScriptSignature", "")
                + "|methodScriptPerms=" + s.optString("methodScriptPermissions", "[]")
                + "|methodScriptTimeout=" + JsonUtil.optLong(s, "methodScriptTimeoutMs", 120000);
    }

    private static JSONArray normalizedMethodSlots(JSONArray input) {
        JSONArray out = new JSONArray();
        if (input == null || input.length() != 5) return out;
        for (int i = 0; i < input.length(); i++) {
            String m = input.optString(i, "").trim();
            if (!("exploit".equals(m) || "adjacent".equals(m) || "explore".equals(m) || "probe".equals(m))) {
                return new JSONArray();
            }
            out.put(m);
        }
        return out;
    }

    public String testConnection() throws Exception {
        JSONObject cfg = getSettings();
        return OpenAiClient.testConnection(cfg);
    }

    public JSONObject getMemoryEnvelope() {
        synchronized (lock) {
            JSONObject out = new JSONObject();
            try { out.put("memory", JsonUtil.copy(state.optJSONObject("memory"))); } catch (Exception ignored) {}
            return out;
        }
    }

    public JSONObject deleteMemory(String kind, int index) throws Exception {
        synchronized (lock) {
            JSONObject m = state.optJSONObject("memory");
            if (m != null && ("traits".equals(kind) || "openQuestions".equals(kind) || "searchTips".equals(kind))) {
                JSONArray arr = m.optJSONArray(kind);
                if (arr != null && index >= 0 && index < arr.length()) {
                    arr.remove(index);
                    try { m.put("updatedAt", System.currentTimeMillis()); } catch (Exception ignored) {}
                    saveLocked();
                    ledger("memory_deleted", new JSONObject().put("kind", kind).put("index", index));
                }
            }
            return JsonUtil.copy(state.optJSONObject("memory"));
        }
    }

    public JSONObject clearMemory() {
        synchronized (lock) {
            try {
                state.put("memory", defaultMemory());
                saveLocked();
                ledger("memory_cleared", new JSONObject());
            } catch (Exception ignored) {}
            return state.optJSONObject("memory");
        }
    }

    /** 重置轮次、历史和记忆；API 设置、B 站登录 Cookie 保留。 */
    public JSONObject resetExperiment() throws Exception {
        synchronized (lock) {
            // Invalidate any in-flight generation; its result will be discarded by epoch.
            pipelineEpoch++;
            generating = false;
            state.put("rounds", new JSONArray());
            state.put("memory", defaultMemory());
            state.remove("prefetch");
            error = null;
            saveLocked();
            ledger("experiment_reset", new JSONObject());
            return getUiStateLocked();
        }
    }

    // ------------------------------------------------------------------
    // Portable preference context: memory + taste ledger + completed rounds
    // ------------------------------------------------------------------

    private static final String CONTEXT_FORMAT = "bililoop.context";
    private static final int CONTEXT_VERSION = 1;

    private static String contextTimestamp() {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT);
        fmt.setTimeZone(TimeZone.getDefault());
        return fmt.format(new Date());
    }

    /** Build a phone-to-phone export. Secrets, login, in-progress queue and experiment IDs never enter it. */
    public JSONObject exportContextBundle() throws Exception {
        synchronized (lock) {
            JSONObject payload = new JSONObject();
            JSONObject memory = state.optJSONObject("memory");
            payload.put("memory", memory == null ? defaultMemory() : JsonUtil.copy(memory));
            JSONObject taste = state.optJSONObject("taste");
            if (taste != null) payload.put("taste", JsonUtil.copy(taste));
            JSONArray completed = new JSONArray();
            JSONArray all = state.optJSONArray("rounds");
            if (all != null) for (int i = 0; i < all.length(); i++) {
                JSONObject r = all.optJSONObject(i);
                if (r != null && "submitted".equals(r.optString("status", "")) && roundComplete(r))
                    completed.put(JsonUtil.copy(r));
            }
            payload.put("rounds", completed);
            JSONObject settings = state.optJSONObject("settings");
            JSONObject prefs = new JSONObject();
            prefs.put("extraPreferenceNote", settings == null ? "" : settings.optString("extraPreferenceNote", ""));
            prefs.put("avoidTopics", settings == null ? "" : settings.optString("avoidTopics", ""));
            payload.put("preferences", prefs);
            JSONObject out = new JSONObject();
            out.put("format", CONTEXT_FORMAT);
            out.put("version", CONTEXT_VERSION);
            out.put("exportedAt", contextTimestamp());
            out.put("payload", payload);
            out.put("summary", contextSummary(payload));
            return out;
        }
    }

    private static JSONObject contextSummary(JSONObject payload) throws Exception {
        int ratings = 0, likes = 0;
        JSONArray rounds = payload.optJSONArray("rounds");
        if (rounds != null) for (int i = 0; i < rounds.length(); i++) {
            JSONObject r = rounds.optJSONObject(i);
            JSONArray items = r == null ? null : r.optJSONArray("items");
            if (items == null) continue;
            for (int j = 0; j < items.length(); j++) {
                JSONObject it = items.optJSONObject(j);
                if (it != null && it.opt("verdict") instanceof Number) {
                    ratings++;
                    if (it.optInt("verdict", -1) == 1) likes++;
                }
            }
        }
        JSONObject taste = payload.optJSONObject("taste");
        JSONArray beliefs = taste == null ? null : taste.optJSONArray("beliefs");
        JSONObject memory = payload.optJSONObject("memory");
        JSONArray questions = memory == null ? null : memory.optJSONArray("openQuestions");
        JSONObject prefs = payload.optJSONObject("preferences");
        JSONObject out = new JSONObject();
        out.put("rounds", rounds == null ? 0 : rounds.length());
        out.put("ratings", ratings);
        out.put("likes", likes);
        out.put("beliefs", beliefs == null ? 0 : beliefs.length());
        out.put("openQuestions", questions == null ? 0 : questions.length());
        out.put("hasPreferenceNote", prefs != null && !prefs.optString("extraPreferenceNote", "").trim().isEmpty());
        out.put("hasAvoidTopics", prefs != null && !prefs.optString("avoidTopics", "").trim().isEmpty());
        return out;
    }

    /** Validate and describe an import without changing anything. */
    public JSONObject previewContextImport(JSONObject bundle) throws Exception {
        JSONObject payload = validatedContextPayload(bundle);
        JSONObject out = new JSONObject();
        out.put("ok", true);
        out.put("summary", contextSummary(payload));
        out.put("exportedAt", bundle.optString("exportedAt", ""));
        return out;
    }

    private static JSONObject validatedContextPayload(JSONObject bundle) throws Exception {
        if (bundle == null) throw new IllegalArgumentException("没有读取到上下文文件。");
        if (!CONTEXT_FORMAT.equals(bundle.optString("format", "")))
            throw new IllegalArgumentException("这不是 BiliLoop 的偏好上下文文件（format 不匹配）。");
        int version = bundle.optInt("version", 0);
        if (version != CONTEXT_VERSION)
            throw new IllegalArgumentException("不支持的上下文版本：" + version + "（当前支持 " + CONTEXT_VERSION + "）。");
        JSONObject payload = bundle.optJSONObject("payload");
        if (payload == null) throw new IllegalArgumentException("上下文文件缺少 payload。");
        if (payload.optJSONObject("memory") == null) throw new IllegalArgumentException("上下文文件缺少 memory。");
        JSONArray rounds = payload.optJSONArray("rounds");
        if (rounds == null) throw new IllegalArgumentException("上下文文件缺少 rounds。");
        if (rounds.length() > 5000) throw new IllegalArgumentException("上下文历史轮次过多（上限 5000 轮）。");
        HashSet<Integer> seen = new HashSet<>();
        for (int i = 0; i < rounds.length(); i++) {
            JSONObject r = rounds.optJSONObject(i);
            if (r == null) throw new IllegalArgumentException("上下文第 " + (i + 1) + " 轮格式错误。");
            int number = r.optInt("number", 0);
            if (number <= 0 || !seen.add(number))
                throw new IllegalArgumentException("上下文轮次编号无效或重复：" + number);
            if (!"submitted".equals(r.optString("status", "")) || !roundComplete(r))
                throw new IllegalArgumentException("上下文第 " + number + " 轮不是已完整提交的历史轮次。");
            JSONArray items = r.optJSONArray("items");
            if (items == null || items.length() > 50)
                throw new IllegalArgumentException("上下文第 " + number + " 轮条目数量异常。");
            for (int j = 0; j < items.length(); j++) {
                JSONObject it = items.optJSONObject(j);
                if (it == null) throw new IllegalArgumentException("上下文第 " + number + " 轮存在无效视频条目。");
                Object verdict = it.opt("verdict");
                if (!(verdict instanceof Number)) throw new IllegalArgumentException("上下文存在未评价条目。");
                int v = ((Number) verdict).intValue();
                if (v != 0 && v != 1) throw new IllegalArgumentException("上下文存在非法 verdict。");
            }
        }
        JSONObject memory = payload.optJSONObject("memory");
        for (String k : new String[]{"traits", "openQuestions", "searchTips", "nextQueries"}) {
            if (memory.has(k) && !(memory.opt(k) instanceof JSONArray))
                throw new IllegalArgumentException("上下文的 memory." + k + " 格式错误。");
        }
        JSONObject taste = payload.optJSONObject("taste");
        if (taste != null && taste.optJSONArray("beliefs") == null)
            throw new IllegalArgumentException("上下文的 taste 缺少 beliefs。");
        JSONObject prefs = payload.optJSONObject("preferences");
        if (prefs != null) {
            for (String k : new String[]{"extraPreferenceNote", "avoidTopics"}) {
                Object v = prefs.opt(k);
                if (v != null && !v.equals(JSONObject.NULL) && !(v instanceof String))
                    throw new IllegalArgumentException("上下文的 preferences." + k + " 格式错误。");
            }
        }
        return payload;
    }

    /**
     * Replace local preference context only. Model endpoint/key, Bilibili login,
     * settings other than the two taste fields, and experiment identity remain.
     * The previous state is kept as state.json.pre-import-backup (private app dir).
     */
    public JSONObject importContextBundle(JSONObject bundle) throws Exception {
        JSONObject payload = validatedContextPayload(bundle);
        synchronized (lock) {
            JSONObject next = JsonUtil.copy(state);
            next.put("rounds", JsonUtil.copy(payload.getJSONArray("rounds")));
            next.put("memory", JsonUtil.copy(payload.getJSONObject("memory")));
            JSONObject importedTaste = payload.optJSONObject("taste");
            if (importedTaste != null && importedTaste.optInt("version", 0) == TasteLedger.VERSION)
                next.put("taste", JsonUtil.copy(importedTaste));
            else
                next.remove("taste");
            next.remove("prefetch");
            next.remove("lastVote");
            JSONObject nextSettings = next.optJSONObject("settings");
            if (nextSettings == null) nextSettings = defaultSettings();
            next.put("settings", nextSettings);
            JSONObject prefs = payload.optJSONObject("preferences");
            if (prefs != null) {
                nextSettings.put("extraPreferenceNote", prefs.optString("extraPreferenceNote", "").trim());
                nextSettings.put("avoidTopics", prefs.optString("avoidTopics", "").trim());
            }
            JSONObject ds = defaultSettings();
            for (java.util.Iterator<String> it = ds.keys(); it.hasNext(); ) {
                String k = it.next();
                if (!nextSettings.has(k)) nextSettings.put(k, ds.opt(k));
            }
            // Backfill evidence/round indexes in the copy. If this throws, live state is untouched.
            TasteLedger.ensure(next);
            // Keep one private rollback copy of the state we're replacing.
            try (FileOutputStream out = new FileOutputStream(new File(dir, "state.json.pre-import-backup"))) {
                out.write(state.toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            // Invalidate any in-flight generation; its result will be discarded by epoch.
            pipelineEpoch++;
            generating = false;
            error = null;
            state = next;
            saveLocked();
            JSONObject summary = contextSummary(payload);
            ledger("context_imported", summary);
            JSONObject out = new JSONObject();
            out.put("ok", true);
            out.put("summary", summary);
            return out;
        }
    }

    public JSONObject getHistory() throws Exception {
        synchronized (lock) {
            JSONArray out = new JSONArray();
            JSONArray rounds = state.optJSONArray("rounds");
            if (rounds != null) {
                for (int i = rounds.length() - 1; i >= 0; i--) {
                    JSONObject r = rounds.optJSONObject(i);
                    if (r == null || !"submitted".equals(r.optString("status", ""))) continue;
                    JSONObject row = new JSONObject();
                    row.put("number", JsonUtil.optInt(r, "number", 0));
                    row.put("submittedAt", JsonUtil.optLong(r, "submittedAt", 0));
                    row.put("goal", r.optString("goal", ""));
                    row.put("learned", r.optString("learned", ""));
                    row.put("uncertain", r.optString("uncertain", ""));
                    row.put("searchSummary", r.optString("searchSummary", ""));
                    if (r.has("critic")) row.put("critic", r.opt("critic"));
                    JSONArray its = r.optJSONArray("items");
                    JSONArray items = new JSONArray();
                    if (its != null) for (int j = 0; j < its.length(); j++) {
                        JSONObject it = its.optJSONObject(j);
                        if (it == null) continue;
                        JSONObject x = new JSONObject();
                        x.put("bvid", it.optString("bvid", ""));
                        x.put("aid", JsonUtil.optLong(it, "aid", 0));
                        x.put("cid", JsonUtil.optLong(it, "cid", 0));
                        x.put("title", it.optString("title", ""));
                        x.put("creator", it.optString("creator", ""));
                        x.put("coverUrl", it.optString("coverUrl", ""));
                        int durationSec = JsonUtil.optInt(it, "durationSec", 0);
                        x.put("durationSec", durationSec);
                        x.put("duration", JsonUtil.formatDuration(durationSec));
                        x.put("pubdate", JsonUtil.optLong(it, "pubdate", 0));
                        x.put("isHot", it.optBoolean("isHot", false));
                        x.put("source", it.optString("source", ""));
                        x.put("mode", it.optString("mode", ""));
                        x.put("topic", it.optString("topic", ""));
                        x.put("domain", it.optString("domain", ""));
                        x.put("format", it.optString("format", ""));
                        x.put("why", it.optString("why", ""));
                        x.put("probe", it.optString("probe", ""));
                        x.put("predictedLike", it.has("predictedLike") ? it.opt("predictedLike") : JSONObject.NULL);
                        x.put("watchRatio", it.has("watchRatio") ? it.opt("watchRatio") : JSONObject.NULL);
                        x.put("completion", it.optString("completion", ""));
                        x.put("verdict", it.has("verdict") ? it.opt("verdict") : JSONObject.NULL);
                        x.put("reaction", it.optString("reaction", ""));
                        items.put(x);
                    }
                    row.put("items", items);
                    out.put(row);
                }
            }
            JSONObject result = new JSONObject();
            try { result.put("rounds", out); } catch (Exception ignored) {}
            return result;
        }
    }

    public JSONObject feedback(String bvid, int verdict, String source, double watchedSec) throws Exception {
        return feedbackInternal(bvid, verdict, source, watchedSec, true);
    }

    /** HTTP path: leave a just-completed round in place until the experiment boundary hook runs. */
    JSONObject feedbackDeferred(String bvid, int verdict, String source, double watchedSec) throws Exception {
        return feedbackInternal(bvid, verdict, source, watchedSec, false);
    }

    private JSONObject feedbackInternal(String bvid, int verdict, String source, double watchedSec, boolean advance) throws Exception {
        if (verdict != 0 && verdict != 1) throw new IllegalArgumentException("verdict 只能是 1 或 0");
        synchronized (lock) {
            JSONObject round = pendingLocked();
            if (round == null) throw new IllegalStateException("暂无待评批次，正在准备下一轮。");
            JSONArray items = round.optJSONArray("items");
            JSONObject item = null;
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it != null && bvid.equalsIgnoreCase(it.optString("bvid", ""))) { item = it; break; }
            }
            if (item == null) throw new IllegalArgumentException("视频不属于当前轮次");
            boolean watchChanged = applyWatchSignal(item, watchedSec);
            if (watchChanged) TasteLedger.applyEvidenceGrade(item);
            boolean like = verdict == 1;
            String reaction = like ? "like" : ("swipe".equals(source) ? "not_interested" : "dislike");
            if (isRated(item)) {
                int oldVerdict = JsonUtil.optInt(item, "verdict", -1);
                if (oldVerdict == verdict) {
                    if (watchChanged) saveLocked();
                    return getUiStateLocked();
                }
                if (roundComplete(round)) throw new IllegalStateException("本轮已提交，无法改票。");
                item.put("verdict", verdict);
                item.put("reaction", reaction);
                item.put("consumptionState", like ? "partial" : "not_started");
                TasteLedger.applyEvidenceGrade(item);
                JSONObject lv = new JSONObject();
                lv.put("round", JsonUtil.optInt(round, "number", 0));
                lv.put("bvid", item.optString("bvid", bvid));
                lv.put("from", oldVerdict);
                lv.put("to", verdict);
                lv.put("at", System.currentTimeMillis());
                state.put("lastVote", lv);
                saveLocked();
                JSONObject ev = new JSONObject();
                ev.put("round", JsonUtil.optInt(round, "number", 0));
                ev.put("bvid", item.optString("bvid", bvid));
                ev.put("from", oldVerdict);
                ev.put("to", verdict);
                ev.put("source", source == null ? "button" : source);
                ledger("mobile_verdict_changed", ev);
                return getUiStateLocked();
            }
            item.put("verdict", verdict);
            item.put("reaction", reaction);
            item.put("consumptionState", like ? "partial" : "not_started");
            TasteLedger.applyEvidenceGrade(item);
            JSONObject lv = new JSONObject();
            lv.put("round", JsonUtil.optInt(round, "number", 0));
            lv.put("bvid", item.optString("bvid", bvid));
            lv.put("from", JSONObject.NULL);
            lv.put("to", verdict);
            lv.put("at", System.currentTimeMillis());
            state.put("lastVote", lv);
            saveLocked();
            JSONObject ev = new JSONObject();
            ev.put("round", JsonUtil.optInt(round, "number", 0));
            ev.put("bvid", item.optString("bvid", bvid));
            ev.put("verdict", verdict);
            ev.put("reaction", reaction);
            ev.put("source", source == null ? "button" : source);
            ledger("mobile_verdict", ev);
            if (roundComplete(round) && advance) advancePipelineLocked();
            return getUiStateLocked();
        }
    }

    /** Called after the experiment layer has handled a just-completed round. */
    public void continueAfterCompletedFeedback() {
        synchronized (lock) {
            JSONObject round = pendingLocked();
            if (round != null && roundComplete(round)) advancePipelineLocked();
        }
    }

    private static boolean applyWatchSignal(JSONObject item, double watchedSec) throws Exception {
        if (!(watchedSec >= 0) || Double.isInfinite(watchedSec)) return false;
        int duration = JsonUtil.optInt(item, "durationSec", 0);
        if (duration <= 0) return false;
        double ratio = Math.max(0, Math.min(1, watchedSec / (double) duration));
        double previous = item.optDouble("watchRatio", -1);
        if (previous >= 0 && previous >= ratio) return false;
        item.put("watchRatio", Math.round(ratio * 10000.0) / 10000.0);
        item.put("watchedSec", Math.round(watchedSec));
        item.put("completion", ratio >= 0.85 ? "full" : (ratio >= 0.40 ? "most" : (ratio >= 0.08 ? "skim" : "instant")));
        return true;
    }

    private JSONObject undoableItemLocked(JSONObject round) {
        if (round == null || roundComplete(round)) return null;
        JSONArray items = round.optJSONArray("items");
        if (items == null) return null;
        JSONObject lv = state.optJSONObject("lastVote");
        if (lv != null && JsonUtil.optInt(lv, "round", -1) == JsonUtil.optInt(round, "number", 0)) {
            String lvBvid = lv.optString("bvid", "");
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it != null && lvBvid.equalsIgnoreCase(it.optString("bvid", ""))
                        && isRated(it) && JsonUtil.optInt(it, "verdict", -1) == JsonUtil.optInt(lv, "to", -2))
                    return it;
            }
        }
        // Old state created before lastVote existed: fall back to the highest rated index.
        for (int i = items.length() - 1; i >= 0; i--) {
            JSONObject it = items.optJSONObject(i);
            if (isRated(it)) return it;
        }
        return null;
    }

    /** Undo the most recent vote in the still-open current round; never an already-submitted round. */
    public JSONObject undoLastVote() throws Exception {
        synchronized (lock) {
            JSONObject round = pendingLocked();
            if (round == null) throw new IllegalStateException("没有可撤回的票。");
            if (roundComplete(round)) throw new IllegalStateException("本轮已提交，无法撤回。");
            JSONObject item = undoableItemLocked(round);
            if (item == null) throw new IllegalStateException("本轮没有可撤回的票。");
            int oldVerdict = JsonUtil.optInt(item, "verdict", -1);
            int restore = -1;
            JSONObject lv = state.optJSONObject("lastVote");
            if (lv != null && JsonUtil.optInt(lv, "round", -1) == JsonUtil.optInt(round, "number", 0)
                    && lv.optString("bvid", "").equalsIgnoreCase(item.optString("bvid", ""))
                    && JsonUtil.optInt(lv, "to", -2) == oldVerdict
                    && !lv.isNull("from")) {
                int from = JsonUtil.optInt(lv, "from", -1);
                if (from == 0 || from == 1) restore = from;
            }
            if (restore == 1 || restore == 0) {
                item.put("verdict", restore);
                item.put("reaction", restore == 1 ? "like" : "dislike");
                item.put("consumptionState", restore == 1 ? "partial" : "not_started");
            } else {
                item.put("verdict", JSONObject.NULL);
                item.put("reaction", "");
                item.put("consumptionState", "not_started");
            }
            state.remove("lastVote");
            saveLocked();
            JSONObject ev = new JSONObject();
            ev.put("round", JsonUtil.optInt(round, "number", 0));
            ev.put("bvid", item.optString("bvid", ""));
            ev.put("from", oldVerdict);
            ev.put("to", restore >= 0 ? (Object) restore : JSONObject.NULL);
            ledger("mobile_verdict_undone", ev);
            return getUiStateLocked();
        }
    }

    public JSONObject requestGenerate() throws Exception {
        synchronized (lock) {
            if (!isConfiguredLocked()) throw new IllegalArgumentException("请在设置中配置模型 API。");
            JSONObject pending = pendingLocked();
            if (pending != null) {
                advancePipelineLocked();
                return getUiStateLocked();
            }
            if (generating) return getUiStateLocked();
            JSONObject pref = state.optJSONObject("prefetch");
            if (pref != null && "ready".equals(pref.optString("status", ""))) {
                JSONObject ready = pref.optJSONObject("round");
                if (ready != null) {
                    ready.put("status", "pending");
                    copyPrefetchTiming(ready, pref);
                    state.getJSONArray("rounds").put(ready);
                    state.remove("prefetch");
                    error = null;
                    saveLocked();
                    ledger("prefetch_promoted", roundSummary(ready));
                    advancePipelineLocked();
                    return getUiStateLocked();
                }
            }
            generating = true;
            error = null;
            state.remove("prefetch");
            final long epoch = pipelineEpoch;
            final JSONObject snap = JsonUtil.copy(state);
            final int next = nextRoundNumberLocked();
            final JSONObject cfg = JsonUtil.copy(state.optJSONObject("settings"));
            worker.submit(() -> generateOnly(epoch, snap, cfg, next));
            return getUiStateLocked();
        }
    }

    private int nextRoundNumberLocked() {
        int max = 0;
        JSONArray rounds = state.optJSONArray("rounds");
        if (rounds != null) for (int i = 0; i < rounds.length(); i++) {
            JSONObject r = rounds.optJSONObject(i);
            if (r != null) max = Math.max(max, JsonUtil.optInt(r, "number", 0));
        }
        return max + 1;
    }

    private int nextRoundNumber(JSONObject snap) {
        int max = 0;
        JSONArray rounds = snap.optJSONArray("rounds");
        if (rounds != null) for (int i = 0; i < rounds.length(); i++) {
            JSONObject r = rounds.optJSONObject(i);
            if (r != null) max = Math.max(max, JsonUtil.optInt(r, "number", 0));
        }
        return max + 1;
    }

    private boolean hasSubmittedFeedbackLocked() {
        JSONArray rounds = state.optJSONArray("rounds");
        if (rounds != null) for (int i = 0; i < rounds.length(); i++) {
            JSONObject r = rounds.optJSONObject(i);
            if (r != null && "submitted".equals(r.optString("status", ""))) return true;
        }
        return false;
    }

    private JSONObject firstRatedLocked() {
        JSONArray rounds = state.optJSONArray("rounds");
        if (rounds != null) for (int i = 0; i < rounds.length(); i++) {
            JSONObject r = rounds.optJSONObject(i);
            if (r != null && "rated".equals(r.optString("status", ""))) return r;
        }
        return null;
    }

    /** Restore an interrupted pipeline: in-memory workers are gone, persisted flags are not. */
    private void recoverPipelineLocked() {
        JSONObject pref = state.optJSONObject("prefetch");
        // v2: fun/wildcard are no longer mandatory slots. Still regenerate a
        // ready prefetch only when it lacks freshness/topic or has a blocked title.
        if (pref != null && "ready".equals(pref.optString("status", ""))
                && (!prefetchHasFreshness(pref) || prefetchHasBlockedTitle(pref))) {
            state.remove("prefetch");
            pref = null;
            try {
                saveLocked();
                ledger("prefetch_invalidated", new JSONObject().put("reason", "prefetch lacks freshness/topic or has blocked title"));
            } catch (Exception ignored) {}
        }
        if (pref != null && "generating".equals(pref.optString("status", ""))) {
            try {
                pref.put("status", "failed");
                pref.put("error", "上次预取中断，将重新准备。");
            } catch (Exception ignored) {}
        }
        advancePipelineLocked();
    }

    private static boolean prefetchHasFun(JSONObject pref) {
        JSONObject r = pref == null ? null : pref.optJSONObject("round");
        JSONArray its = r == null ? null : r.optJSONArray("items");
        if (its == null) return false;
        for (int i = 0; i < its.length(); i++) {
            JSONObject it = its.optJSONObject(i);
            if (it != null && "fun".equals(it.optString("mode", ""))) return true;
        }
        return false;
    }

    private static boolean prefetchHasFreshness(JSONObject pref) {
        JSONObject r = pref == null ? null : pref.optJSONObject("round");
        JSONArray its = r == null ? null : r.optJSONArray("items");
        if (its == null) return false;
        for (int i = 0; i < its.length(); i++) {
            JSONObject it = its.optJSONObject(i);
            if (it != null && it.has("pubdate") && !it.optString("topic", "").trim().isEmpty()) return true;
        }
        return false;
    }

    private static boolean prefetchHasBlockedTitle(JSONObject pref) {
        JSONObject r = pref == null ? null : pref.optJSONObject("round");
        JSONArray its = r == null ? null : r.optJSONArray("items");
        if (its == null) return false;
        for (int i = 0; i < its.length(); i++) {
            JSONObject it = its.optJSONObject(i);
            if (it != null && LoopAgent.isBlockedTitle(it.optString("title", ""))) return true;
        }
        return false;
    }

    /**
     * Single scheduler for the one-round-ahead pipeline. One worker is active
     * at a time. While A is displayed, B (from earlier feedback) is prefetched.
     * When A completes, B is promoted immediately; a worker reflects A and
     * prefetches C in the background while B is being watched.
     */
    private void advancePipelineLocked() {
        if (generating) return;
        JSONObject pending = pendingLocked();
        JSONObject rated = firstRatedLocked();
        if (rated != null) {
            generating = true;
            error = null;
            final long epoch = pipelineEpoch;
            worker.submit(() -> recoverRated(epoch));
            return;
        }
        if (pending == null) return;
        JSONObject pref = state.optJSONObject("prefetch");
        if (roundComplete(pending)) {
            if (pref != null && "ready".equals(pref.optString("status", ""))
                    && pref.optInt("number", -1) == JsonUtil.optInt(pending, "number", -1) + 1
                    && pref.optJSONObject("round") != null) {
                try {
                JSONObject nextRound = pref.optJSONObject("round");
                final int completedNumber = JsonUtil.optInt(pending, "number", 0);
                pending.put("status", "rated");
                pending.put("ratedAt", System.currentTimeMillis());
                nextRound.put("status", "pending");
                copyPrefetchTiming(nextRound, pref);
                state.getJSONArray("rounds").put(nextRound);
                state.remove("prefetch");
                error = null;
                saveLocked();
                JSONObject ev = new JSONObject();
                ev.put("fromRound", completedNumber);
                ev.put("round", JsonUtil.optInt(nextRound, "number", 0));
                ledger("prefetch_promoted", ev);
                final long epoch = pipelineEpoch;
                final JSONObject stateSnap = JsonUtil.copy(state);
                final JSONObject completedSnap = JsonUtil.copy(pending);
                final JSONObject cfg = JsonUtil.copy(state.optJSONObject("settings"));
                generating = true;
                worker.submit(() -> reflectAndPrefetch(epoch, stateSnap, completedSnap, cfg));
                return;
                } catch (Exception e) {
                    generating = false;
                    error = errorMessage(e);
                    return;
                }
            }
            if (pref != null && "generating".equals(pref.optString("status", ""))) return;
            // First round, or prefetch failed/interrupted: no ready batch, so the
            // legacy blocking path has to reflect and generate the next one.
            state.remove("prefetch");
            generating = true;
            error = null;
            final long epoch = pipelineEpoch;
            final JSONObject snap = JsonUtil.copy(state);
            final int number = JsonUtil.optInt(pending, "number", 0);
            final JSONObject roundSnap = JsonUtil.copy(pending);
            final JSONObject cfg = JsonUtil.copy(state.optJSONObject("settings"));
            worker.submit(() -> finalizeAndGenerate(epoch, snap, roundSnap, cfg));
            return;
        }
        if (!hasSubmittedFeedbackLocked()) return;
        if (pref != null && pref.optInt("number", -1) == JsonUtil.optInt(pending, "number", 0) + 1) {
            String status = pref.optString("status", "");
            if ("generating".equals(status) || "ready".equals(status)) return;
        }
        startPrefetchLocked(JsonUtil.optInt(pending, "number", 0) + 1);
    }

    private void startPrefetchLocked(int number) {
        if (generating || !isConfiguredLocked()) return;
        generating = true;
        error = null;
        final long epoch = pipelineEpoch;
        final JSONObject snap = JsonUtil.copy(state);
        final JSONObject cfg = JsonUtil.copy(state.optJSONObject("settings"));
        try {
            JSONObject pref = new JSONObject();
            pref.put("number", number);
            pref.put("status", "generating");
            pref.put("phase", "generating");
            pref.put("startedAt", System.currentTimeMillis());
            pref.put("error", "");
            state.put("prefetch", pref);
            saveLocked();
        } catch (Exception e) {
            generating = false;
            error = errorMessage(e);
            return;
        }
        worker.submit(() -> prefetchOnly(epoch, snap, cfg, number));
    }

    /** Persist the background pipeline timing on the round so slowdown can be audited later. */
    private static void copyPrefetchTiming(JSONObject round, JSONObject pref) throws Exception {
        round.put("prefetchStartedAt", pref.optLong("startedAt", 0));
        round.put("prefetchReadyAt", pref.optLong("finishedAt", 0));
        round.put("prefetchReflectMs", pref.optLong("reflectMs", 0));
        round.put("prefetchGenerateMs", pref.optLong("generateMs", 0));
    }

    private void generateOnly(long epoch, JSONObject snap, JSONObject cfg, int nextNumber) {
        List<String> trace = new ArrayList<>();
        try {
            JSONObject round = agent.generateRound(snap, cfg, nextNumber, trace);
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                if (pendingLocked() == null) {
                    round.put("status", "pending");
                    state.getJSONArray("rounds").put(round);
                    saveLocked();
                    ledger("agent_generation_trace", new JSONObject().put("round", nextNumber).put("trace", JsonUtil.fromStrings(trace)));
                    ledger("round_generated", roundSummary(round));
                }
                generating = false;
                error = null;
                advancePipelineLocked();
            }
        } catch (Exception e) {
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                generating = false;
                error = errorMessage(e);
            }
            try { ledger("agent_generation_failed", new JSONObject().put("round", nextNumber).put("trace", JsonUtil.fromStrings(trace))); } catch (Exception ignored) {}
        }
    }

    private void prefetchOnly(long epoch, JSONObject snap, JSONObject cfg, int number) {
        List<String> trace = new ArrayList<>();
        try {
            JSONObject round = agent.generateRound(snap, cfg, number, trace);
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                JSONObject pref = state.optJSONObject("prefetch");
                if (pref == null || pref.optInt("number", 0) != number) return;
                pref.put("round", round);
                pref.put("status", "ready");
                pref.put("phase", "done");
                long finishedAt = System.currentTimeMillis();
                pref.put("finishedAt", finishedAt);
                pref.put("generateMs", Math.max(0, finishedAt - pref.optLong("startedAt", finishedAt)));
                pref.put("error", "");
                saveLocked();
                ledger("agent_generation_trace", new JSONObject().put("round", number).put("trace", JsonUtil.fromStrings(trace)));
                ledger("round_prefetched", roundSummary(round));
                generating = false;
                error = null;
                advancePipelineLocked();
            }
        } catch (Exception e) {
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                JSONObject pref = state.optJSONObject("prefetch");
                if (pref != null && pref.optInt("number", 0) == number) {
                    try {
                        pref.put("status", "failed");
                        pref.put("phase", "failed");
                        pref.put("error", errorMessage(e));
                        pref.put("finishedAt", System.currentTimeMillis());
                        saveLocked();
                    } catch (Exception ignored) {}
                }
                generating = false;
                JSONObject p = pendingLocked();
                if (p != null && roundComplete(p)) advancePipelineLocked();
            }
            try { ledger("prefetch_failed", new JSONObject().put("round", number).put("error", errorMessage(e)).put("trace", JsonUtil.fromStrings(trace))); } catch (Exception ignored) {}
        }
    }

    /** Reflection failed-but-continue is deliberate: never lose a completed round's history. */
    private boolean markRoundSubmittedLocked(int number, JSONObject newMemory, String warning, List<String> trace) throws Exception {
        JSONObject live = roundByNumberLocked(number);
        if (live == null) throw new IllegalStateException("当前轮次不存在");
        if (newMemory != null) {
            state.put("memory", newMemory);
            live.put("learned", newMemory.optString("lastLearned", ""));
            live.put("uncertain", newMemory.optString("lastUncertain", ""));
        }
        live.put("status", "submitted");
        live.put("submittedAt", System.currentTimeMillis());
        // v2: code owns evidence/counters. Idempotent; also backfills old rounds.
        TasteLedger.ensure(state);
        live.put("outcomeStats", TasteLedger.roundStats(live));
        saveLocked();
        ledger("round_submitted", roundSummary(live));
        JSONObject mu = new JSONObject();
        mu.put("round", number);
        mu.put("warning", warning == null ? "" : warning);
        JSONObject memory = state.optJSONObject("memory");
        mu.put("traits", memory == null || memory.optJSONArray("traits") == null ? 0 : memory.optJSONArray("traits").length());
        mu.put("openQuestions", memory == null || memory.optJSONArray("openQuestions") == null ? 0 : memory.optJSONArray("openQuestions").length());
        ledger("memory_updated", mu);
        return true;
    }

    private void finalizeAndGenerate(long epoch, JSONObject snap, JSONObject roundSnap, JSONObject cfg) {
        List<String> trace = new ArrayList<>();
        int number = JsonUtil.optInt(roundSnap, "number", 0);
        try {
            JSONObject newMemory = null;
            String warning = "";
            try {
                newMemory = agent.reflect(snap, cfg, roundSnap, trace);
            } catch (Exception e) {
                warning = errorMessage(e);
                trace.add("reflection failed: " + warning);
            }
            JSONObject freshSnap;
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                markRoundSubmittedLocked(number, newMemory, warning, trace);
                freshSnap = JsonUtil.copy(state);
            }
            int next = nextRoundNumber(freshSnap);
            trace.add("start round=" + next + " after round " + number + " (blocking fallback)");
            JSONObject newRound = agent.generateRound(freshSnap, cfg, next, trace);
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                if (pendingLocked() == null) {
                    newRound.put("status", "pending");
                    state.getJSONArray("rounds").put(newRound);
                    saveLocked();
                    ledger("agent_generation_trace", new JSONObject().put("round", next).put("trace", JsonUtil.fromStrings(trace)));
                    ledger("round_generated", roundSummary(newRound));
                }
                generating = false;
                error = null;
                advancePipelineLocked();
            }
        } catch (Exception e) {
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                generating = false;
                error = errorMessage(e);
            }
            try { ledger("agent_generation_failed", new JSONObject().put("round", number + 1).put("trace", JsonUtil.fromStrings(trace))); } catch (Exception ignored) {}
        }
    }

    /**
     * Runs while the next prefetched batch is already on screen: reflect the
     * round the user just finished, then prepare the following batch.
     */
    private void reflectAndPrefetch(long epoch, JSONObject snap, JSONObject completedSnap, JSONObject cfg) {
        List<String> trace = new ArrayList<>();
        int number = JsonUtil.optInt(completedSnap, "number", 0);
        final long startedAt = System.currentTimeMillis();
        long afterReflect = startedAt;
        try {
            // Publish the background state immediately (not only when ready), so
            // /api/state can tell reflecting vs generating vs ready.
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                if (pendingLocked() != null) {
                    JSONObject p = new JSONObject();
                    p.put("number", nextRoundNumberLocked());
                    p.put("status", "generating");
                    p.put("phase", "reflecting");
                    p.put("startedAt", startedAt);
                    p.put("error", "");
                    state.put("prefetch", p);
                    saveLocked();
                }
            }
            JSONObject newMemory = null;
            String warning = "";
            try {
                newMemory = agent.reflect(snap, cfg, completedSnap, trace);
            } catch (Exception e) {
                warning = errorMessage(e);
                trace.add("reflection failed: " + warning);
            }
            afterReflect = System.currentTimeMillis();
            JSONObject freshSnap;
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                markRoundSubmittedLocked(number, newMemory, warning, trace);
                freshSnap = JsonUtil.copy(state);
                JSONObject p = state.optJSONObject("prefetch");
                if (p != null && "generating".equals(p.optString("status", ""))) {
                    p.put("phase", "generating");
                    p.put("reflectMs", afterReflect - startedAt);
                    saveLocked();
                }
            }
            int next = nextRoundNumber(freshSnap);
            trace.add("prefetch round=" + next + " while watching round " + (number + 1));
            JSONObject nextRound = agent.generateRound(freshSnap, cfg, next, trace);
            long finishedAt = System.currentTimeMillis();
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                JSONObject pending = pendingLocked();
                if (pending != null) {
                    JSONObject pref = state.optJSONObject("prefetch");
                    if (pref == null) {
                        pref = new JSONObject();
                        state.put("prefetch", pref);
                    }
                    pref.put("number", next);
                    pref.put("status", "ready");
                    pref.put("phase", "done");
                    pref.put("round", nextRound);
                    pref.put("startedAt", startedAt);
                    pref.put("reflectMs", afterReflect - startedAt);
                    pref.put("generateMs", finishedAt - afterReflect);
                    pref.put("finishedAt", finishedAt);
                    pref.put("error", "");
                    saveLocked();
                    ledger("agent_generation_trace", new JSONObject().put("round", next).put("trace", JsonUtil.fromStrings(trace)));
                    ledger("round_prefetched", roundSummary(nextRound));
                }
                error = null;
                generating = false;
                advancePipelineLocked();
            }
        } catch (Exception e) {
            long failedAt = System.currentTimeMillis();
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                JSONObject existing = state.optJSONObject("prefetch");
                if (existing != null && "generating".equals(existing.optString("status", ""))) {
                    try {
                        existing.put("status", "failed");
                        existing.put("phase", "failed");
                        existing.put("error", errorMessage(e));
                        existing.put("finishedAt", failedAt);
                        existing.put("generateMs", Math.max(0, failedAt - afterReflect));
                        saveLocked();
                    } catch (Exception ignored) {}
                } else if (pendingLocked() != null && existing == null) {
                    try {
                        JSONObject pref = new JSONObject();
                        pref.put("number", nextRoundNumberLocked());
                        pref.put("status", "failed");
                        pref.put("phase", "failed");
                        pref.put("error", errorMessage(e));
                        pref.put("startedAt", startedAt);
                        pref.put("finishedAt", failedAt);
                        state.put("prefetch", pref);
                        saveLocked();
                    } catch (Exception ignored) {}
                }
                generating = false;
                if (firstRatedLocked() != null) advancePipelineLocked();
            }
            try { ledger("prefetch_failed", new JSONObject().put("round", number + 1).put("error", errorMessage(e)).put("trace", JsonUtil.fromStrings(trace))); } catch (Exception ignored) {}
        }
    }

    /** After a crash between promotion and reflection, recover the unreflected rounds. */
    private void recoverRated(long epoch) {
        List<String> trace = new ArrayList<>();
        try {
            while (true) {
                JSONObject rated;
                JSONObject snap;
                JSONObject cfg;
                synchronized (lock) {
                    if (epoch != pipelineEpoch) return;
                    rated = firstRatedLocked();
                    if (rated == null) break;
                    snap = JsonUtil.copy(state);
                    cfg = JsonUtil.copy(state.optJSONObject("settings"));
                }
                JSONObject roundSnap = JsonUtil.copy(rated);
                JSONObject newMemory = null;
                String warning = "";
                try {
                    newMemory = agent.reflect(snap, cfg, roundSnap, trace);
                } catch (Exception e) {
                    warning = errorMessage(e);
                    trace.add("recovery reflection failed: " + warning);
                }
                synchronized (lock) {
                    if (epoch != pipelineEpoch) return;
                    int number = JsonUtil.optInt(roundSnap, "number", 0);
                    markRoundSubmittedLocked(number, newMemory, warning, trace);
                    trace.add("recovered reflection round=" + number);
                }
            }
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                generating = false;
                error = null;
                advancePipelineLocked();
            }
        } catch (Exception e) {
            synchronized (lock) {
                if (epoch != pipelineEpoch) return;
                generating = false;
                error = errorMessage(e);
            }
        }
    }

    private JSONObject roundSummary(JSONObject round) {
        try {
            JSONObject o = new JSONObject();
            o.put("round", JsonUtil.optInt(round, "number", 0));
            o.put("goal", round.optString("goal", ""));
            JSONArray items = round.optJSONArray("items");
            o.put("count", items == null ? 0 : items.length());
            return o;
        } catch (Exception e) { return new JSONObject(); }
    }

    private static String errorMessage(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.toString();
        return m;
    }

    /** Hot comments for a video in the current/last rounds; aid is resolved locally (JS longs are unsafe). */
    public JSONObject getComments(String bvid, int limit) throws Exception {
        String id = bvid == null ? "" : bvid.trim();
        if (id.isEmpty()) throw new IllegalArgumentException("缺少 bvid");
        long aid = 0;
        synchronized (lock) {
            JSONArray rounds = state.optJSONArray("rounds");
            if (rounds != null) {
                for (int i = rounds.length() - 1; i >= 0 && aid <= 0; i--) {
                    JSONObject r = rounds.optJSONObject(i);
                    JSONArray items = r == null ? null : r.optJSONArray("items");
                    if (items == null) continue;
                    for (int j = 0; j < items.length(); j++) {
                        JSONObject it = items.optJSONObject(j);
                        if (it != null && id.equalsIgnoreCase(it.optString("bvid", ""))) {
                            aid = JsonUtil.optLong(it, "aid", 0);
                            break;
                        }
                    }
                }
            }
        }
        if (aid <= 0) throw new IllegalArgumentException("未找到视频 aid");
        JSONArray list = bili.comments(id, aid, limit);
        JSONObject out = new JSONObject();
        out.put("ok", true);
        out.put("bvid", id);
        out.put("comments", list);
        out.put("count", list.length());
        return out;
    }

    // ------------------------------------------------------------ account / login

    public JSONObject getBiliStatus(boolean refresh) throws Exception {
        if (refresh) {
            JSONObject a = bili.accountStatus();
            synchronized (lock) {
                state.put("account", a);
                saveLocked();
                return JsonUtil.copy(a);
            }
        }
        synchronized (lock) { return JsonUtil.copy(accountOf(state)); }
    }

    public JSONObject beginQrLogin() throws Exception {
        JSONObject q = bili.generateQr();
        synchronized (lock) {
            qrKey = q.optString("qrcodeKey", "");
            qrUrl = q.optString("url", "");
            qrImage = q.optString("imageDataUrl", "");
        }
        return q;
    }

    public JSONObject pollQrLogin(String key) throws Exception {
        if (key == null || key.isEmpty()) {
            synchronized (lock) { key = qrKey; }
        }
        JSONObject result = bili.pollQr(key);
        if ("confirmed".equals(result.optString("status", ""))) {
            JSONObject account = result.optJSONObject("account");
            if (account == null) account = bili.accountStatus();
            synchronized (lock) {
                state.put("account", account);
                saveLocked();
                ledger("bili_login", new JSONObject().put("mid", JsonUtil.optLong(account, "mid", 0)));
            }
        }
        return result;
    }

    public JSONObject logoutBili() throws Exception {
        bili.logout();
        synchronized (lock) {
            state.put("account", new JSONObject().put("loggedIn", false).put("uname", "").put("mid", 0));
            saveLocked();
            ledger("bili_logout", new JSONObject());
            return JsonUtil.copy(accountOf(state));
        }
    }

    public BiliClient bili() { return bili; }

    public void shutdown() {
        try { worker.shutdownNow(); } catch (Exception ignored) {}
    }
}
