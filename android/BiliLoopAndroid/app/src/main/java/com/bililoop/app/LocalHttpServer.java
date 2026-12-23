package com.bililoop.app;

import android.content.res.AssetManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny loopback HTTP server. It serves the bundled mobile UI and the JSON API.
 * Nothing is exposed outside the phone; the WebView is the only client.
 */
final class LocalHttpServer {
    private static final String TAG = "BiliLoopServer";
    private static final int MAX_REQUEST_BYTES = 16 * 1024 * 1024;
    private final AssetManager assets;
    private final LoopEngine engine;
    private final ExperimentManager experiment;
    private final UpdateChecker updateChecker;
    private final String token;
    private final ExecutorService clients = Executors.newCachedThreadPool();
    private ServerSocket server;
    private Thread acceptThread;
    private volatile boolean running;

    LocalHttpServer(AssetManager assets, LoopEngine engine, ExperimentManager experiment,
                    UpdateChecker updateChecker) {
        this.assets = assets;
        this.engine = engine;
        this.experiment = experiment;
        this.updateChecker = updateChecker;
        byte[] raw = new byte[8];
        new SecureRandom().nextBytes(raw);
        StringBuilder sb = new StringBuilder();
        for (byte b : raw) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        token = sb.toString();
    }

    void start() throws IOException {
        server = new ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"));
        running = true;
        acceptThread = new Thread(this::acceptLoop, "bililoop-http");
        acceptThread.setDaemon(true);
        acceptThread.start();
        Log.i(TAG, "LOCAL_URL=http://127.0.0.1:" + server.getLocalPort() + "/?token=" + token);
    }

    int port() { return server == null ? 0 : server.getLocalPort(); }
    String token() { return token; }
    String accessUrl() { return "http://127.0.0.1:" + port() + "/?token=" + token; }

    void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        try { clients.shutdownNow(); } catch (Exception ignored) {}
        engine.shutdown();
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = server.accept();
                clients.execute(() -> handle(socket));
            } catch (Exception e) {
                if (running) Log.w(TAG, "accept: " + e.getMessage());
            }
        }
    }

    private void handle(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(20000);
            InputStream in = s.getInputStream();
            String head = readHead(in);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            if (lines.length == 0) return;
            String[] first = lines[0].split(" ");
            if (first.length < 2) return;
            String method = first[0].toUpperCase(Locale.ROOT);
            String rawTarget = first[1];
            Map<String, String> headers = new HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                if (colon > 0) headers.put(lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        lines[i].substring(colon + 1).trim());
            }
            int length = 0;
            try { length = Integer.parseInt(headers.getOrDefault("content-length", "0")); }
            catch (Exception ignored) {}
            if (length > MAX_REQUEST_BYTES) {
                sendJson(s, 413, error("请求体过大（上限 16MB）"));
                return;
            }
            byte[] body = new byte[Math.max(0, length)];
            int read = 0;
            while (read < body.length) {
                int n = in.read(body, read, body.length - read);
                if (n <= 0) break;
                read += n;
            }
            String bodyText = new String(body, 0, read, StandardCharsets.UTF_8);

            int q = rawTarget.indexOf('?');
            String path = q >= 0 ? rawTarget.substring(0, q) : rawTarget;
            String query = q >= 0 ? rawTarget.substring(q + 1) : "";
            path = URLDecoder.decode(path, "UTF-8");
            Map<String, String> qp = parseQuery(query);

            if (!path.startsWith("/api/")) {
                serveStatic(s, method, path);
                return;
            }

            String supplied = headers.getOrDefault("x-bililoop-token", "");
            if (supplied.isEmpty()) supplied = qp.getOrDefault("token", "");
            if (!constantTimeEquals(supplied, token)) {
                sendJson(s, 401, error("本地会话已失效"));
                return;
            }

            try {
                JSONObject input = bodyText.trim().isEmpty() ? new JSONObject() : new JSONObject(bodyText);
                Object result = route(method, path, qp, input);
                if (result instanceof String) sendJson(s, 200, (String) result);
                else sendJson(s, 200, String.valueOf(result));
            } catch (IllegalArgumentException | IllegalStateException e) {
                sendJson(s, 400, error(e.getMessage() == null ? e.toString() : e.getMessage()));
            } catch (Exception e) {
                Log.w(TAG, "route " + path + ": " + e);
                sendJson(s, 500, error(e.getMessage() == null ? e.toString() : e.getMessage()));
            }
        } catch (Exception e) {
            Log.w(TAG, "connection: " + e.getMessage());
        }
    }

    private Object route(String method, String path, Map<String, String> q, JSONObject input) throws Exception {
        switch (path) {
            case "/api/state":
                return engine.getUiState().toString();
            case "/api/generate":
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                return engine.requestGenerate().toString();
            case "/api/feedback": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                String bvid = input.optString("bvid", "");
                int verdict = input.optInt("verdict", -1);
                String source = input.optString("source", "button");
                double watchedSec = input.optDouble("watchedSec", -1);
                JSONObject out = engine.feedbackDeferred(bvid, verdict, source, watchedSec);
                JSONObject justCompleted = out.optJSONObject("round");
                boolean completed = justCompleted != null && justCompleted.optBoolean("isComplete", false);
                try {
                    if (experiment != null) experiment.afterFeedback(out);
                } finally {
                    if (completed) {
                        engine.continueAfterCompletedFeedback();
                        out = engine.getUiState();
                    }
                }
                return out.toString();
            }
            case "/api/undo": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                return engine.undoLastVote().toString();
            }
            case "/api/settings": {
                if ("GET".equals(method)) return engine.getSettings().toString();
                if ("POST".equals(method)) {
                    JSONObject s = engine.saveSettings(input);
                    JSONObject out = new JSONObject();
                    out.put("ok", true);
                    out.put("settings", s);
                    return out.toString();
                }
                throw new IllegalArgumentException("不支持的请求方法");
            }
            case "/api/settings/test": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                String reply = engine.testConnection();
                JSONObject out = new JSONObject();
                out.put("ok", true);
                out.put("reply", reply);
                return out.toString();
            }
            case "/api/memory": {
                if ("GET".equals(method)) return engine.getMemoryEnvelope().toString();
                throw new IllegalArgumentException("只支持 GET");
            }
            case "/api/memory/delete": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                JSONObject out = new JSONObject();
                out.put("ok", true);
                out.put("memory", engine.deleteMemory(input.optString("kind", ""), input.optInt("index", -1)));
                return out.toString();
            }
            case "/api/memory/clear": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                JSONObject out = new JSONObject();
                out.put("ok", true);
                out.put("memory", engine.clearMemory());
                return out.toString();
            }
            case "/api/context/export": {
                if (!"GET".equals(method)) throw new IllegalArgumentException("只支持 GET");
                return engine.exportContextBundle().toString();
            }
            case "/api/context/preview": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                return engine.previewContextImport(input).toString();
            }
            case "/api/context/import": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                return engine.importContextBundle(input).toString();
            }
            case "/api/reset": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                return engine.resetExperiment().toString();
            }
            case "/api/history":
                return engine.getHistory().toString();
            case "/api/bili/status": {
                boolean refresh = "1".equals(q.get("refresh")) || "true".equals(q.get("refresh"));
                return engine.getBiliStatus(refresh).toString();
            }
            case "/api/bili/login/start": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                return engine.beginQrLogin().toString();
            }
            case "/api/bili/login/poll": {
                return engine.pollQrLogin(q.getOrDefault("key", input.optString("key", ""))).toString();
            }
            case "/api/bili/logout": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                return engine.logoutBili().toString();
            }
            case "/api/playurl": {
                String bvid = q.getOrDefault("bvid", "");
                long cid = 0;
                try { cid = Long.parseLong(q.getOrDefault("cid", "0")); } catch (Exception ignored) {}
                return engine.bili().playUrls(bvid, cid).toString();
            }
            case "/api/danmaku": {
                long cid = 0;
                try { cid = Long.parseLong(q.getOrDefault("cid", "0")); } catch (Exception ignored) {}
                if (cid <= 0) throw new IllegalArgumentException("缺少 cid");
                return engine.bili().danmaku(cid).toString();
            }
            case "/api/comments": {
                if (!"GET".equals(method)) throw new IllegalArgumentException("只支持 GET");
                String bvid = q.getOrDefault("bvid", input.optString("bvid", "")).trim();
                int limit = 20;
                try { limit = Integer.parseInt(q.getOrDefault("limit", "20")); } catch (Exception ignored) {}
                return engine.getComments(bvid, Math.max(1, Math.min(20, limit))).toString();
            }
            case "/api/experiment/status": {
                if (!"GET".equals(method)) throw new IllegalArgumentException("只支持 GET");
                if (experiment == null) return new JSONObject().put("ok", false).put("error", "实验模块未启用").toString();
                return experiment.status().toString();
            }
            case "/api/experiment/consent": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                if (experiment == null) throw new IllegalStateException("实验模块未启用");
                return experiment.consent(input.optBoolean("agreementAccepted", false),
                        input.optBoolean("optIn", false)).toString();
            }
            case "/api/experiment/optout": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                if (experiment == null) throw new IllegalStateException("实验模块未启用");
                return experiment.optOut().toString();
            }
            case "/api/experiment/retry": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                if (experiment == null) throw new IllegalStateException("实验模块未启用");
                experiment.onAppStart();
                return experiment.status().toString();
            }
            case "/api/experiment/rollback": {
                if (!"POST".equals(method)) throw new IllegalArgumentException("只支持 POST");
                if (experiment == null) throw new IllegalStateException("实验模块未启用");
                return experiment.rollbackToBase(input.optString("reason", "manual")).toString();
            }
            case "/api/app/info": {
                if (!"GET".equals(method)) throw new IllegalArgumentException("只支持 GET");
                if (updateChecker == null) throw new IllegalStateException("更新模块未启用");
                return updateChecker.info().toString();
            }
            case "/api/update/check": {
                if (!"GET".equals(method)) throw new IllegalArgumentException("只支持 GET");
                if (updateChecker == null) throw new IllegalStateException("更新模块未启用");
                return updateChecker.check().toString();
            }
            case "/api/update/prefs": {
                if (updateChecker == null) throw new IllegalStateException("更新模块未启用");
                if ("GET".equals(method)) return updateChecker.prefsJson().toString();
                if ("POST".equals(method)) {
                    if (!input.has("remindersEnabled") || !(input.opt("remindersEnabled") instanceof Boolean)) {
                        throw new IllegalArgumentException("remindersEnabled 必须是布尔值");
                    }
                    return updateChecker.setRemindersEnabled(input.optBoolean("remindersEnabled", true)).toString();
                }
                throw new IllegalArgumentException("不支持的请求方法");
            }
            default:
                throw new IllegalArgumentException("未知接口：" + path);
        }
    }

    private void serveStatic(Socket socket, String method, String path) throws IOException {
        if ("/".equals(path) || path.isEmpty()) path = "/index.html";
        if (path.contains("..")) { sendText(socket, 400, "text/plain; charset=utf-8", "bad path"); return; }
        String asset = "BiliLoopWeb" + path;
        try {
            InputStream in = assets.open(asset);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            byte[] body = out.toByteArray();
            String ct = contentType(path);
            OutputStream os = socket.getOutputStream();
            String header = "HTTP/1.1 200 OK\r\nContent-Type: " + ct + "\r\nContent-Length: " + body.length +
                    "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
            os.write(header.getBytes(StandardCharsets.UTF_8));
            if (!"HEAD".equals(method)) os.write(body);
            os.flush();
        } catch (FileNotFoundException e) {
            sendText(socket, 404, "text/plain; charset=utf-8", "not found");
        }
    }

    private static String contentType(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.endsWith(".html")) return "text/html; charset=utf-8";
        if (p.endsWith(".css")) return "text/css; charset=utf-8";
        if (p.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".json") || p.endsWith(".webmanifest")) return "application/json; charset=utf-8";
        return "application/octet-stream";
    }

    private static void sendJson(Socket socket, int status, String json) throws IOException {
        sendText(socket, status, "application/json; charset=utf-8", json);
    }

    private static String error(String message) {
        try { return new JSONObject().put("error", message == null ? "未知错误" : message).toString(); }
        catch (Exception e) { return "{\"error\":\"unknown\"}"; }
    }

    private static void sendText(Socket socket, int status, String type, String body) throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        OutputStream os = socket.getOutputStream();
        String reason = status == 200 ? "OK" : status == 400 ? "Bad Request" : status == 401 ? "Unauthorized" : status == 404 ? "Not Found" : status == 413 ? "Payload Too Large" : "Error";
        String header = "HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: " + type +
                "\r\nContent-Length: " + data.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        os.write(header.getBytes(StandardCharsets.UTF_8));
        os.write(data);
        os.flush();
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int state = 0;
        int c;
        while ((c = in.read()) >= 0) {
            out.write(c);
            if (c == '\r') state = (state == 0 || state == 2) ? state + 1 : 0;
            else if (c == '\n') {
                if (state == 1) state = 2;
                else if (state == 3) break;
                else state = 0;
            } else state = 0;
            if (out.size() > 65536) break;
        }
        return out.size() == 0 ? null : out.toString("ISO-8859-1");
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> out = new HashMap<>();
        if (query == null || query.isEmpty()) return out;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            try {
                String k = eq >= 0 ? URLDecoder.decode(pair.substring(0, eq), "UTF-8") : URLDecoder.decode(pair, "UTF-8");
                String v = eq >= 0 ? URLDecoder.decode(pair.substring(eq + 1), "UTF-8") : "";
                out.put(k, v);
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int diff = 0;
        for (int i = 0; i < a.length(); i++) diff |= a.charAt(i) ^ b.charAt(i);
        return diff == 0;
    }
}
