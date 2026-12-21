package com.bililoop.app;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.Base64;
import android.util.Log;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Standalone Bilibili web client. Keeps its own cookie jar on disk and never
 * depends on the desktop BiliDesk process.
 */
public class BiliClient {
    private static final String TAG = "BiliLoopBili";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    private static final String HOME = "https://www.bilibili.com/";
    private static final String SEARCH_REFERER = "https://search.bilibili.com/";
    private static final int[] MIXIN_TAB = {
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
    };

    private final File cookieFile;
    private final LinkedHashMap<String, String> cookies = new LinkedHashMap<>();
    private String wbiMixin = "";
    private long wbiAt = 0;
    private final android.util.LruCache<Long, JSONArray> danmakuCache = new android.util.LruCache<>(8);

    public BiliClient(File dir) {
        if (!dir.exists()) dir.mkdirs();
        cookieFile = new File(dir, "bili-cookies.json");
        loadCookies();
    }

    private void loadCookies() {
        try {
            if (!cookieFile.exists()) return;
            JSONObject o = new JSONObject(readText(cookieFile));
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                String k = it.next();
                cookies.put(k, o.optString(k, ""));
            }
        } catch (Exception e) {
            Log.w(TAG, "load cookies: " + e.getMessage());
        }
    }

    private void saveCookies() {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, String> e : cookies.entrySet()) o.put(e.getKey(), e.getValue());
            writeText(cookieFile, o.toString());
        } catch (Exception e) {
            Log.w(TAG, "save cookies: " + e.getMessage());
        }
    }

    public synchronized boolean hasLoginCookies() {
        String s = cookies.get("SESSDATA");
        return s != null && !s.trim().isEmpty();
    }

    public synchronized String cookieHeader() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (e.getValue() == null || e.getValue().isEmpty()) continue;
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static String readText(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            return new String(readAll(in), StandardCharsets.UTF_8);
        }
    }

    private static void writeText(File file, String text) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static String md5Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8")
                    .replace("+", "%20")
                    .replace("%7E", "~")
                    .replace("%21", "!").replace("%27", "'")
                    .replace("%28", "(").replace("%29", ")").replace("%2A", "*");
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }

    private static String buildQuery(Map<String, String> params) {
        if (params == null || params.isEmpty()) return "";
        List<Map.Entry<String, String>> list = new ArrayList<>(params.entrySet());
        Collections.sort(list, (a, b) -> a.getKey().compareTo(b.getKey()));
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : list) {
            if (sb.length() > 0) sb.append('&');
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        return sb.toString();
    }

    private static String keyFromUrl(String url) {
        if (url == null) return "";
        int slash = url.lastIndexOf('/');
        String name = slash >= 0 ? url.substring(slash + 1) : url;
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String mixinKey(String img, String sub) {
        String raw = img + sub;
        StringBuilder sb = new StringBuilder();
        for (int index : MIXIN_TAB) sb.append(index < raw.length() ? raw.charAt(index) : '0');
        return sb.substring(0, Math.min(32, sb.length()));
    }

    private void captureCookies(HttpURLConnection conn) {
        Map<String, List<String>> headers = conn.getHeaderFields();
        if (headers == null) return;
        boolean changed = false;
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() == null || !"Set-Cookie".equalsIgnoreCase(e.getKey())) continue;
            for (String raw : e.getValue()) {
                if (raw == null) continue;
                int semi = raw.indexOf(';');
                String pair = semi >= 0 ? raw.substring(0, semi) : raw;
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String name = pair.substring(0, eq).trim();
                String value = pair.substring(eq + 1).trim();
                String old = cookies.put(name, value);
                if (old == null || !old.equals(value)) changed = true;
            }
        }
        if (changed) saveCookies();
    }

    /**
     * Basic JSON request. All Bilibili web endpoints are called with the same
     * mobile-browser headers the app uses for its own authenticated session.
     */
    private JSONObject request(String method, String endpoint, Map<String, String> params,
                               JSONObject jsonBody, String referer, boolean sign) throws Exception {
        Map<String, String> ps = new LinkedHashMap<>();
        if (params != null) ps.putAll(params);
        if (sign) {
            ensureWbiKeys();
            ps.put("wts", String.valueOf(System.currentTimeMillis() / 1000));
            String query = buildQuery(ps);
            ps.put("w_rid", md5Hex(query + wbiMixin));
        }
        String query = buildQuery(ps);
        URL url = new URL(query.isEmpty() ? endpoint : endpoint + "?" + query);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(40000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "application/json, text/plain, */*");
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.5");
        conn.setRequestProperty("Referer", referer == null ? HOME : referer);
        conn.setRequestProperty("Origin", "https://www.bilibili.com");
        String ck = cookieHeader();
        if (!ck.isEmpty()) conn.setRequestProperty("Cookie", ck);

        if ("POST".equals(method)) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            JSONObject body = jsonBody == null ? new JSONObject() : jsonBody;
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
        }

        int status = conn.getResponseCode();
        captureCookies(conn);
        InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = is == null ? "" : new String(readAll(is), StandardCharsets.UTF_8);
        if (is != null) try { is.close(); } catch (Exception ignored) {}
        conn.disconnect();
        if (status >= 500) throw new IOException("B 站接口暂时不可用（HTTP " + status + "）");
        JSONObject obj;
        try {
            obj = new JSONObject(text);
        } catch (Exception e) {
            throw new IOException("B 站接口返回了非 JSON（可能被风控或接口变更）", e);
        }
        return obj;
    }

    private static String apiError(JSONObject r, String fallback) {
        int code = JsonUtil.optInt(r, "code", 0);
        String msg = r.optString("message", "");
        if (msg == null || msg.isEmpty()) msg = fallback;
        return msg + "（code " + code + "）";
    }

    public synchronized JSONObject getNav() throws Exception {
        JSONObject r = request("GET", "https://api.bilibili.com/x/web-interface/nav", null, null, HOME, false);
        JSONObject d = r.optJSONObject("data");
        if (d != null) {
            JSONObject wbi = d.optJSONObject("wbi_img");
            if (wbi != null) {
                wbiMixin = mixinKey(keyFromUrl(wbi.optString("img_url", "")),
                        keyFromUrl(wbi.optString("sub_url", "")));
                wbiAt = System.currentTimeMillis();
            }
        }
        return r;
    }

    private void ensureWbiKeys() throws Exception {
        if (wbiMixin != null && wbiMixin.length() == 32 &&
                System.currentTimeMillis() - wbiAt < 6 * 3600 * 1000L) return;
        getNav();
    }

    public synchronized JSONObject accountStatus() throws Exception {
        JSONObject r = getNav();
        JSONObject d = r.optJSONObject("data");
        JSONObject out = new JSONObject();
        boolean login = d != null && d.optBoolean("isLogin", false);
        out.put("loggedIn", login);
        out.put("uname", login ? d.optString("uname", "") : "");
        out.put("mid", login ? JsonUtil.optLong(d, "mid", 0) : 0);
        if (!login && d != null) out.put("message", d.optString("message", ""));
        return out;
    }

    /** Device fingerprint cookies reduce anonymous risk-control on search. */
    public synchronized void ensureBuvid() throws Exception {
        if (!isBlank(cookies.get("buvid3")) && !isBlank(cookies.get("buvid4"))) return;
        JSONObject r = request("GET", "https://api.bilibili.com/x/frontend/finger/spi", null, null, HOME, false);
        JSONObject d = r.optJSONObject("data");
        if (d != null) {
            String b3 = d.optString("b_3", "");
            String b4 = d.optString("b_4", "");
            if (!b3.isEmpty()) cookies.put("buvid3", b3);
            if (!b4.isEmpty()) cookies.put("buvid4", b4);
            if (!b3.isEmpty() || !b4.isEmpty()) saveCookies();
        }
    }

    private synchronized void rotateBuvid() throws Exception {
        JSONObject r = request("GET", "https://api.bilibili.com/x/frontend/finger/spi", null, null, HOME, false);
        JSONObject d = r.optJSONObject("data");
        if (d == null) return;
        String b3 = d.optString("b_3", "");
        String b4 = d.optString("b_4", "");
        if (!b3.isEmpty()) cookies.put("buvid3", b3);
        if (!b4.isEmpty()) cookies.put("buvid4", b4);
        if (!b3.isEmpty() || !b4.isEmpty()) saveCookies();
    }

    public static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    public synchronized JSONArray searchVideos(String keyword, int page, boolean latest) throws Exception {
        ensureBuvid();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("search_type", "video");
        params.put("keyword", keyword == null ? "" : keyword);
        params.put("page", String.valueOf(Math.max(1, page)));
        if (latest) params.put("order", "pubdate");
        JSONObject r = request("GET", "https://api.bilibili.com/x/web-interface/search/type", params, null, SEARCH_REFERER, false);
        JSONArray list = parseSearchList(r);
        if (list == null) {
            // Search risk frequently changes with the anonymous device identity.
            rotateBuvid();
            r = request("GET", "https://api.bilibili.com/x/web-interface/search/type", params, null, SEARCH_REFERER, false);
            list = parseSearchList(r);
        }
        if (list == null) {
            try {
                Map<String, String> p2 = new LinkedHashMap<>(params);
                r = request("GET", "https://api.bilibili.com/x/web-interface/wbi/search/type", p2, null, SEARCH_REFERER, true);
                list = parseSearchList(r);
            } catch (Exception ignored) {}
        }
        if (list == null) throw new IOException("B站搜索被风控拦截：" + apiError(r, "搜索失败"));
        return list;
    }

    private JSONArray parseSearchList(JSONObject r) throws Exception {
        if (JsonUtil.optInt(r, "code", -1) != 0) return null;
        JSONObject d = r.optJSONObject("data");
        if (d == null) return null;
        JSONArray arr = d.optJSONArray("result");
        if (arr == null) return null;
        JSONArray out = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String bvid = o.optString("bvid", "").trim();
            if (bvid.isEmpty()) continue;
            try {
                JSONObject c = new JSONObject();
                c.put("bvid", bvid);
                c.put("aid", JsonUtil.optLong(o, "aid", 0));
                c.put("title", JsonUtil.stripHtml(o.optString("title", "")));
                c.put("creator", o.optString("author", ""));
                c.put("coverUrl", JsonUtil.normalizeUrl(o.optString("pic", "")));
                c.put("durationSec", JsonUtil.parseDurationText(o.optString("duration", "")));
                c.put("pubdate", JsonUtil.optLong(o, "pubdate", JsonUtil.optLong(o, "senddate", 0)));
                c.put("source", "搜索「" + o.optString("keyword", "") + "」");
                out.put(c);
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** Real-time popular feed; these are current hot videos, not all-time classics. */
    public synchronized JSONArray hotVideos(int limit) throws Exception {
        ensureBuvid();
        int ps = Math.max(5, Math.min(30, limit <= 0 ? 20 : limit));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("ps", String.valueOf(ps));
        params.put("pn", "1");
        JSONObject r = request("GET", "https://api.bilibili.com/x/web-interface/popular", params, null, HOME, false);
        if (JsonUtil.optInt(r, "code", -1) != 0) throw new IOException("读取实时热门榜失败：" + apiError(r, "popular"));
        JSONObject d = r.optJSONObject("data");
        JSONArray arr = d == null ? null : d.optJSONArray("list");
        JSONArray out = new JSONArray();
        if (arr == null) return out;
        for (int i = 0; i < arr.length() && out.length() < ps; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || o.optString("bvid", "").isEmpty()) continue;
            JSONObject owner = o.optJSONObject("owner");
            JSONObject stat = o.optJSONObject("stat");
            JSONObject c = new JSONObject();
            c.put("bvid", o.optString("bvid", ""));
            c.put("aid", JsonUtil.optLong(o, "aid", 0));
            c.put("title", JsonUtil.stripHtml(o.optString("title", "")));
            c.put("creator", owner == null ? "" : owner.optString("name", ""));
            c.put("coverUrl", JsonUtil.normalizeUrl(o.optString("pic", "")));
            c.put("durationSec", JsonUtil.optInt(o, "duration", 0));
            c.put("pubdate", JsonUtil.optLong(o, "pubdate", 0));
            c.put("viewCount", stat == null ? 0 : JsonUtil.optLong(stat, "view", 0));
            c.put("isHot", true);
            c.put("source", "B站实时热门榜");
            out.put(c);
        }
        return out;
    }

    /** Current Bilibili hot search terms; useful for "what is happening now" searches. */
    public synchronized JSONArray hotKeywords(int limit) throws Exception {
        ensureBuvid();
        int n = Math.max(3, Math.min(20, limit <= 0 ? 10 : limit));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("limit", "20");
        JSONObject r = request("GET", "https://api.bilibili.com/x/web-interface/search/square", params, null, HOME, false);
        if (JsonUtil.optInt(r, "code", -1) != 0) throw new IOException("读取实时热搜失败：" + apiError(r, "search square"));
        JSONObject d = r.optJSONObject("data");
        JSONObject trending = d == null ? null : d.optJSONObject("trending");
        JSONArray arr = trending == null ? null : trending.optJSONArray("list");
        JSONArray out = new JSONArray();
        if (arr == null) return out;
        for (int i = 0; i < arr.length() && out.length() < n; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String kw = o.optString("show_name", o.optString("keyword", "")).trim();
            if (kw.isEmpty()) continue;
            JSONObject row = new JSONObject();
            row.put("keyword", kw);
            row.put("heatScore", JsonUtil.optLong(o, "heat_score", 0));
            out.put(row);
        }
        return out;
    }

    public synchronized JSONObject videoDetail(String bvid) throws Exception {
        Map<String, String> params = new HashMap<>();
        params.put("bvid", bvid);
        JSONObject r = request("GET", "https://api.bilibili.com/x/web-interface/view", params, null,
                "https://www.bilibili.com/video/" + bvid + "/", false);
        int code = JsonUtil.optInt(r, "code", -1);
        JSONObject d = r.optJSONObject("data");
        if (code != 0 || d == null) throw new IOException("读取视频详情失败：" + apiError(r, "视频不存在或已失效"));
        JSONObject owner = d.optJSONObject("owner");
        JSONObject stat = d.optJSONObject("stat");
        JSONObject out = new JSONObject();
        out.put("bvid", d.optString("bvid", bvid));
        out.put("aid", JsonUtil.optLong(d, "aid", 0));
        out.put("cid", JsonUtil.optLong(d, "cid", 0));
        out.put("title", JsonUtil.stripHtml(d.optString("title", "")));
        out.put("creator", owner == null ? "" : owner.optString("name", ""));
        out.put("creatorMid", owner == null ? 0 : JsonUtil.optLong(owner, "mid", 0));
        out.put("durationSec", JsonUtil.optInt(d, "duration", 0));
        out.put("pubdate", JsonUtil.optLong(d, "pubdate", 0));
        out.put("description", d.optString("desc", ""));
        out.put("coverUrl", JsonUtil.normalizeUrl(d.optString("pic", "")));
        out.put("viewCount", stat == null ? 0 : JsonUtil.optLong(stat, "view", 0));
        out.put("likeCount", stat == null ? 0 : JsonUtil.optLong(stat, "like", 0));
        int state = JsonUtil.optInt(d, "state", 0);
        out.put("isPlayable", state >= 0 && JsonUtil.optInt(d, "duration", 0) > 0);
        attachPlayerInfo(out, out.optString("bvid", bvid), JsonUtil.optLong(out, "cid", 0));
        return out;
    }

    public synchronized JSONArray relatedVideos(String bvid) throws Exception {
        Map<String, String> params = new HashMap<>();
        params.put("bvid", bvid);
        JSONObject r = request("GET", "https://api.bilibili.com/x/web-interface/archive/related", params, null,
                "https://www.bilibili.com/video/" + bvid + "/", false);
        if (JsonUtil.optInt(r, "code", -1) != 0) throw new IOException(apiError(r, "读取相关视频失败"));
        JSONArray arr = r.optJSONArray("data");
        JSONArray out = new JSONArray();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || o.optString("bvid", "").isEmpty()) continue;
            try {
                JSONObject c = new JSONObject();
                c.put("bvid", o.optString("bvid", ""));
                c.put("aid", JsonUtil.optLong(o, "aid", 0));
                c.put("title", JsonUtil.stripHtml(o.optString("title", "")));
                JSONObject owner = o.optJSONObject("owner");
                c.put("creator", owner == null ? "" : owner.optString("name", ""));
                c.put("coverUrl", JsonUtil.normalizeUrl(o.optString("pic", "")));
                c.put("durationSec", JsonUtil.optInt(o, "duration", 0));
                c.put("pubdate", JsonUtil.optLong(o, "pubdate", 0));
                c.put("source", "相关推荐");
                out.put(c);
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** Top-level comments for a video. Works anonymously with a fresh buvid. */
    public synchronized JSONArray comments(String bvid, long aid, int limit) throws Exception {
        int ps = Math.max(1, Math.min(20, limit <= 0 ? 6 : limit));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", "1");
        params.put("oid", String.valueOf(aid));
        params.put("sort", "2");
        params.put("ps", String.valueOf(ps));
        params.put("pn", "1");
        JSONObject r = request("GET", "https://api.bilibili.com/x/v2/reply", params, null,
                "https://www.bilibili.com/video/" + bvid + "/", false);
        if (JsonUtil.optInt(r, "code", -1) != 0) throw new IOException("读取评论失败：" + apiError(r, "reply"));
        JSONObject data = r.optJSONObject("data");
        JSONArray replies = data == null ? null : data.optJSONArray("replies");
        JSONArray out = new JSONArray();
        if (replies == null) return out;
        for (int i = 0; i < replies.length() && out.length() < ps; i++) {
            JSONObject x = replies.optJSONObject(i);
            if (x == null) continue;
            JSONObject member = x.optJSONObject("member");
            JSONObject content = x.optJSONObject("content");
            String msg = content == null ? "" : content.optString("message", "").trim();
            if (msg.isEmpty()) continue;
            JSONObject row = new JSONObject();
            row.put("user", member == null ? "" : member.optString("uname", ""));
            row.put("message", JsonUtil.truncate(msg.replace('\n', ' '), 300));
            row.put("likes", JsonUtil.optLong(x, "like", 0));
            out.put(row);
        }
        return out;
    }

    /** Cloud watch history; read-only, needs a valid Bilibili login. */
    public synchronized JSONArray history(int limit) throws Exception {
        if (!hasLoginCookies()) throw new IOException("需要先登录 B 站账号");
        int ps = Math.max(1, Math.min(30, limit <= 0 ? 20 : limit));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("pn", "1");
        params.put("ps", String.valueOf(ps));
        params.put("platform", "web");
        JSONObject r = request("GET", "https://api.bilibili.com/x/v2/history", params, null,
                "https://www.bilibili.com/account/history", true);
        if (JsonUtil.optInt(r, "code", -1) != 0) throw new IOException("读取观看历史失败：" + apiError(r, "history"));
        JSONArray data = r.optJSONArray("data");
        JSONArray out = new JSONArray();
        if (data == null) return out;
        for (int i = 0; i < data.length() && out.length() < ps; i++) {
            JSONObject h = data.optJSONObject(i);
            if (h == null) continue;
            String bvid = h.optString("bvid", "");
            if (bvid.isEmpty()) continue;
            String cover = h.optString("pic", "");
            if (cover.isEmpty()) {
                JSONArray covers = h.optJSONArray("covers");
                if (covers != null && covers.length() > 0) cover = covers.optString(0, "");
            }
            String author = h.optString("author_name", "");
            if (author.isEmpty() && h.optJSONObject("owner") != null)
                author = h.optJSONObject("owner").optString("name", "");
            JSONObject c = new JSONObject();
            c.put("bvid", bvid);
            c.put("aid", JsonUtil.optLong(h, "aid", 0));
            c.put("title", JsonUtil.stripHtml(h.optString("title", "")));
            c.put("creator", author);
            c.put("coverUrl", JsonUtil.normalizeUrl(cover));
            c.put("durationSec", JsonUtil.optInt(h, "duration", 0));
            c.put("progressSec", JsonUtil.optInt(h, "progress", 0));
            c.put("viewAt", JsonUtil.optLong(h, "view_at", 0));
            c.put("source", "B站观看历史（只读）");
            out.put(c);
        }
        return out;
    }

    /** Full danmaku XML is large; render capped list and sample only 30 for the Agent. */
    public synchronized JSONArray danmaku(long cid) throws Exception {
        JSONArray cached = danmakuCache.get(cid);
        if (cached != null) return cached;
        String xml = fetchText("https://comment.bilibili.com/" + cid + ".xml",
                "https://www.bilibili.com/", true);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<d p=\"([^\"]+)\">(.*?)</d>", java.util.regex.Pattern.DOTALL).matcher(xml);
        List<JSONObject> list = new ArrayList<>();
        while (m.find() && list.size() < 5000) {
            try {
                String[] p = m.group(1).split(",");
                if (p.length < 4) continue;
                int mode = Integer.parseInt(p[1].trim());
                if (mode < 1 || mode > 5) continue;
                double time = Double.parseDouble(p[0].trim());
                int color = Integer.parseInt(p[3].trim());
                String text = JsonUtil.stripHtml(m.group(2)).replace('\n', ' ').replace('\r', ' ').trim();
                if (text.isEmpty()) continue;
                JSONObject o = new JSONObject();
                o.put("time", time);
                o.put("mode", mode);
                o.put("color", color);
                o.put("text", text);
                list.add(o);
            } catch (Exception ignored) {}
        }
        list.sort((a, b) -> Double.compare(a.optDouble("time", 0), b.optDouble("time", 0)));
        JSONArray out = new JSONArray();
        for (int i = 0; i < list.size(); i++) out.put(list.get(i));
        if (out.length() > 0) danmakuCache.put(cid, out);
        return out;
    }

    private String fetchText(String url, String referer, boolean sendCookies) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Referer", referer == null ? HOME : referer);
        conn.setRequestProperty("Accept-Encoding", "identity");
        if (sendCookies) {
            String ck = cookieHeader();
            if (!ck.isEmpty()) conn.setRequestProperty("Cookie", ck);
        }
        int status = conn.getResponseCode();
        if (status == 304) { conn.disconnect(); return ""; }
        InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        byte[] bytes = is == null ? new byte[0] : readAll(is);
        if (is != null) try { is.close(); } catch (Exception ignored) {}
        String enc = conn.getContentEncoding();
        if (enc != null && bytes.length > 0) {
            try { bytes = decompress(bytes, enc); } catch (Exception ignored) { /* plain body */ }
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (url.contains("bilibili.com") && (url.contains("dm/list.so") || url.contains(".xml"))) {
            Log.i(TAG, "fetchText " + (url.contains("comment.") ? "comment.xml" : "dm.list") +
                    " status=" + status + " enc=" + enc + " chars=" + text.length());
        }
        conn.disconnect();
        if (status >= 400) throw new IOException("请求失败（HTTP " + status + "）");
        return text;
    }

    private static byte[] decompress(byte[] data, String encoding) throws IOException {
        if ("gzip".equalsIgnoreCase(encoding)) {
            try (java.util.zip.GZIPInputStream in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(data));
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toByteArray();
            }
        }
        if ("deflate".equalsIgnoreCase(encoding)) {
            // Bilibili's danmaku XML uses raw DEFLATE (no zlib wrapper); some CDNs use zlib.
            for (boolean nowrap : new boolean[]{true, false}) {
                try (java.util.zip.InflaterInputStream in = new java.util.zip.InflaterInputStream(
                        new java.io.ByteArrayInputStream(data), new java.util.zip.Inflater(nowrap));
                     ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    return out.toByteArray();
                } catch (java.io.IOException ignored) { /* try the other wrapper */ }
            }
        }
        return data;
    }

    /**
     * Add chapters + subtitle excerpt to a video detail response.
     * Uses the WBI player endpoint (login required by Bilibili for CC subtitles).
     */
    private void attachPlayerInfo(JSONObject out, String bvid, long cid) {
        try {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("bvid", bvid);
            params.put("cid", String.valueOf(cid));
            JSONObject r = request("GET", "https://api.bilibili.com/x/player/wbi/v2", params, null,
                    "https://www.bilibili.com/video/" + bvid + "/", true);
            if (JsonUtil.optInt(r, "code", -1) != 0) return;
            JSONObject data = r.optJSONObject("data");
            if (data == null) return;
            JSONArray chapters = new JSONArray();
            JSONArray points = data.optJSONArray("view_points");
            if (points != null) {
                for (int i = 0; i < points.length(); i++) {
                    JSONObject x = points.optJSONObject(i);
                    if (x == null) continue;
                    double from = x.optDouble("from", -1);
                    double to = x.optDouble("to", -1);
                    if (from < 0 || to <= from) continue;
                    JSONObject c = new JSONObject();
                    String title = x.optString("content", "").trim();
                    c.put("title", title.isEmpty() ? "第 " + (i + 1) + " 章" : title);
                    c.put("from", from);
                    c.put("to", to);
                    chapters.put(c);
                }
            }
            out.put("chapters", chapters);
            boolean needLogin = data.optBoolean("need_login_subtitle", false);
            out.put("needLoginSubtitle", needLogin);
            JSONObject sub = data.optJSONObject("subtitle");
            JSONArray tracks = sub == null ? null : sub.optJSONArray("subtitles");
            JSONObject chosen = null;
            if (tracks != null) {
                for (int i = 0; i < tracks.length(); i++) {
                    JSONObject tr = tracks.optJSONObject(i);
                    if (tr == null) continue;
                    String url = normalizeTrackUrl(tr.optString("subtitle_url", ""));
                    if (url.isEmpty() && tr.optString("subtitle_url_v2", "").length() > 0) {
                        // Only use v2 as last resort and only if it is a normal URL.
                        String v2 = normalizeTrackUrl(tr.optString("subtitle_url_v2", ""));
                        if (v2.matches("https://[A-Za-z0-9./_-]+\\?.*")) url = v2;
                    }
                    if (url.isEmpty()) continue;
                    String lan = tr.optString("lan", "").toLowerCase(Locale.ROOT);
                    if (chosen == null || lan.contains("ai-zh") || lan.equals("zh-cn") || lan.equals("zh-hans"))
                        chosen = tr;
                    if (lan.contains("zh") && !lan.startsWith("ai")) break;
                }
            }
            if (chosen != null) {
                String url = normalizeTrackUrl(chosen.optString("subtitle_url", ""));
                if (url.isEmpty()) url = normalizeTrackUrl(chosen.optString("subtitle_url_v2", ""));
                if (!url.isEmpty()) {
                    try {
                        String txt = fetchText(url, HOME, false);
                        JSONObject root = new JSONObject(txt);
                        JSONArray body = root.optJSONArray("body");
                        StringBuilder sb = new StringBuilder();
                        if (body != null) {
                            for (int i = 0; i < body.length(); i++) {
                                JSONObject cue = body.optJSONObject(i);
                                if (cue == null) continue;
                                String line = cue.optString("content", "").trim();
                                if (line.isEmpty()) continue;
                                int sec = (int) Math.round(cue.optDouble("from", 0));
                                sb.append('[').append(JsonUtil.formatDuration(sec)).append("] ").append(line).append('\n');
                                if (sb.length() > 3200) break;
                            }
                        }
                        out.put("subtitle_excerpt", JsonUtil.truncate(sb.toString().trim(), 3200));
                        out.put("subtitle_language", chosen.optString("lan_doc",
                                chosen.optString("lan", "")));
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
    }

    private static String normalizeTrackUrl(String raw) {
        if (raw == null) return "";
        raw = raw.trim();
        if (raw.isEmpty() || "/".equals(raw)) return "";
        if (raw.startsWith("//")) raw = "https:" + raw;
        if (!raw.startsWith("https://")) return "";
        for (int i = 0; i < raw.length(); i++) if (raw.charAt(i) < 0x20) return "";
        return raw;
    }

    /**
     * Resolve streams for ExoPlayer. A logged-in session asks for DASH (up to
     * 1080p H.264 + separate AAC). Anonymous/general fallback is the HTML5
     * progressive MP4, which is more widely allowed by the CDN.
     */
    public synchronized JSONObject playUrls(String bvid, long cid) throws Exception {
        if (hasLoginCookies()) {
            try {
                JSONObject data = fetchPlayData(bvid, cid, false);
                JSONObject dash = extractDash(data);
                if (dash != null) {
                    String v = pickReachable(dash.optJSONArray("videoBackups"));
                    String a = pickReachable(dash.optJSONArray("audioBackups"));
                    if (!v.isEmpty() && !a.isEmpty()) {
                        dash.put("videoUrl", v);
                        dash.put("audioUrl", a);
                        return dash;
                    }
                }
            } catch (Exception ignored) {
                // Cookie expired or this video's DASH mirror is blocked; MP4 still works.
            }
        }
        return progressivePlayUrl(bvid, cid);
    }

    public synchronized JSONObject progressivePlayUrl(String bvid, long cid) throws Exception {
        JSONObject data = fetchPlayData(bvid, cid, true);
        JSONObject out = new JSONObject();
        JSONArray durl = data.optJSONArray("durl");
        if (durl != null && durl.length() > 0) {
            JSONObject first = durl.optJSONObject(0);
            if (first != null) {
                String mp4 = first.optString("url", "");
                if (mp4.isEmpty()) mp4 = first.optString("base_url", "");
                if (!mp4.isEmpty()) {
                    out.put("videoUrl", mp4);
                    out.put("audioUrl", "");
                    out.put("source", "progressive");
                    out.put("progressive", true);
                    out.put("quality", JsonUtil.optInt(data, "quality", 0));
                    out.put("format", data.optString("format", ""));
                    return out;
                }
            }
        }
        JSONObject dash = extractDash(data);
        if (dash != null) return dash;
        throw new IOException("B站没有返回可用的视频流");
    }

    private JSONObject fetchPlayData(String bvid, long cid, boolean progressive) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("bvid", bvid);
        params.put("cid", String.valueOf(cid));
        params.put("qn", "80");
        params.put("fnval", "4048");
        params.put("fnver", "0");
        params.put("fourk", "1");
        if (progressive) {
            params.put("platform", "html5");
            params.put("high_quality", "1");
        }
        // DASH quality is tied to the logged-in account and Bilibili's WBI endpoint.
        // The old unsigned /x/player/playurl path returns low-bitrate/denied mirror URLs.
        String endpoint = progressive
                ? "https://api.bilibili.com/x/player/playurl"
                : "https://api.bilibili.com/x/player/wbi/playurl";
        JSONObject r = request("GET", endpoint, params, null,
                "https://www.bilibili.com/video/" + bvid + "/", !progressive);
        if (JsonUtil.optInt(r, "code", -1) != 0) throw new IOException("获取播放地址失败：" + apiError(r, "playurl"));
        JSONObject d = r.optJSONObject("data");
        if (d == null) throw new IOException("B站没有返回播放信息");
        return d;
    }

    private JSONObject extractDash(JSONObject d) throws Exception {
        JSONObject dash = d.optJSONObject("dash");
        if (dash == null) return null;
        JSONObject out = new JSONObject();
        JSONArray videos = dash.optJSONArray("video");
        JSONObject best = null;
        JSONObject bestAvc = null;
        if (videos != null) {
            for (int i = 0; i < videos.length(); i++) {
                JSONObject v = videos.optJSONObject(i);
                if (v == null) continue;
                if (best == null || qualityScore(v) > qualityScore(best)) best = v;
                if (v.optString("codecs", "").startsWith("avc1") &&
                        (bestAvc == null || qualityScore(v) > qualityScore(bestAvc))) bestAvc = v;
            }
        }
        JSONObject chosen = bestAvc != null ? bestAvc : best;
        if (chosen == null) return null;
        JSONArray videoUrls = streamUrls(chosen);
        out.put("videoUrls", videoUrls);
        out.put("videoUrl", videoUrls.optString(0, ""));
        out.put("width", JsonUtil.optInt(chosen, "width", 0));
        out.put("height", JsonUtil.optInt(chosen, "height", 0));
        out.put("quality", JsonUtil.optInt(chosen, "id", 0));
        out.put("source", "dash");
        JSONArray audios = dash.optJSONArray("audio");
        JSONObject bestAudio = null;
        if (audios != null) {
            for (int i = 0; i < audios.length(); i++) {
                JSONObject a = audios.optJSONObject(i);
                if (a == null) continue;
                if (bestAudio == null || JsonUtil.optLong(a, "bandwidth", 0) > JsonUtil.optLong(bestAudio, "bandwidth", 0))
                    bestAudio = a;
            }
        }
        if (bestAudio != null) {
            JSONArray audioUrls = streamUrls(bestAudio);
            out.put("audioUrls", audioUrls);
            out.put("audioUrl", audioUrls.optString(0, ""));
        }
        return out;
    }

    private static JSONArray streamUrls(JSONObject stream) throws Exception {
        JSONArray out = new JSONArray();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        String base = stream.optString("baseUrl", "");
        if (base.isEmpty()) base = stream.optString("base_url", "");
        if (!base.isEmpty() && seen.add(base)) out.put(base);
        JSONArray backups = stream.optJSONArray("backupUrl");
        if (backups == null) backups = stream.optJSONArray("backup_url");
        if (backups != null) for (int i = 0; i < backups.length(); i++) {
            String u = backups.optString(i, "");
            if (!u.isEmpty() && seen.add(u)) out.put(u);
        }
        return out;
    }

    /**
     * Bilibili routes the same stream through several mirrors; one mirror can
     * answer 403 for a particular video while another works. Probe a few with a
     * 1 KB range request and use a reachable mirror with ExoPlayer.
     */
    private String pickReachable(JSONArray urls) {
        if (urls == null) return "";
        int tried = 0;
        for (int i = 0; i < urls.length() && tried < 4; i++) {
            String u = urls.optString(i, "");
            if (u.isEmpty() || !u.startsWith("http")) continue;
            tried++;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(u).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent", UA);
                conn.setRequestProperty("Referer", HOME);
                conn.setRequestProperty("Range", "bytes=0-1023");
                String ck = cookieHeader();
                if (!ck.isEmpty()) conn.setRequestProperty("Cookie", ck);
                int code = conn.getResponseCode();
                if (code == 200 || code == 206) return u;
            } catch (Exception ignored) {
            } finally {
                if (conn != null) try { conn.disconnect(); } catch (Exception ignored) {}
            }
        }
        return "";
    }

    private static long qualityScore(JSONObject v) {
        return JsonUtil.optLong(v, "id", 0) * 10_000_000_000L + JsonUtil.optLong(v, "bandwidth", 0);
    }

    private static String firstUrl(JSONObject stream) {
        String u = stream.optString("baseUrl", "");
        if (u.isEmpty()) u = stream.optString("base_url", "");
        if (u.isEmpty()) {
            JSONArray backups = stream.optJSONArray("backupUrl");
            if (backups == null) backups = stream.optJSONArray("backup_url");
            if (backups != null && backups.length() > 0) u = backups.optString(0, "");
        }
        return u;
    }

    /** Read favorites (default folder first, recent items) for first-round cold start. */
    public synchronized JSONArray favorites(int limit) throws Exception {
        if (!hasLoginCookies()) throw new IOException("需要先登录 B 站账号");
        JSONObject nav = getNav();
        JSONObject nd = nav.optJSONObject("data");
        if (nd == null || !nd.optBoolean("isLogin", false)) throw new IOException("B 站登录已失效，请重新登录");
        long mid = JsonUtil.optLong(nd, "mid", 0);
        ensureWbiKeys();
        Map<String, String> fp = new HashMap<>();
        fp.put("up_mid", String.valueOf(mid));
        fp.put("pn", "1");
        fp.put("ps", "50");
        fp.put("web_location", "333.1387");
        JSONObject fr = request("GET", "https://api.bilibili.com/x/v3/fav/folder/created/list", fp, null,
                "https://space.bilibili.com/" + mid + "/favlist", true);
        if (JsonUtil.optInt(fr, "code", -1) != 0) throw new IOException(apiError(fr, "读取收藏夹失败"));
        JSONObject fd = fr.optJSONObject("data");
        JSONArray folders = fd == null ? null : fd.optJSONArray("list");
        if (folders == null) return new JSONArray();
        List<JSONObject> sorted = new ArrayList<>();
        for (int i = 0; i < folders.length(); i++) {
            JSONObject f = folders.optJSONObject(i);
            if (f != null && JsonUtil.optInt(f, "media_count", 0) > 0) sorted.add(f);
        }
        sorted.sort((a, b) -> {
            boolean ad = (JsonUtil.optInt(a, "attr", 0) & 1) != 0 || a.optString("title", "").contains("默认");
            boolean bd = (JsonUtil.optInt(b, "attr", 0) & 1) != 0 || b.optString("title", "").contains("默认");
            if (ad != bd) return ad ? -1 : 1;
            return Integer.compare(JsonUtil.optInt(b, "media_count", 0), JsonUtil.optInt(a, "media_count", 0));
        });
        JSONArray out = new JSONArray();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        int folderCount = 0;
        for (JSONObject f : sorted) {
            if (folderCount++ >= 4) break;
            long id = JsonUtil.optLong(f, "id", 0);
            String title = f.optString("title", "收藏夹");
            Map<String, String> rp = new LinkedHashMap<>();
            rp.put("media_id", String.valueOf(id));
            rp.put("pn", "1");
            rp.put("ps", "20");
            rp.put("keyword", "");
            rp.put("order", "mtime");
            rp.put("type", "0");
            rp.put("tid", "0");
            rp.put("platform", "web");
            rp.put("web_location", "333.1387");
            JSONObject rr;
            try {
                rr = request("GET", "https://api.bilibili.com/x/v3/fav/resource/list", rp, null,
                        "https://space.bilibili.com/" + mid + "/favlist?fid=" + id, true);
            } catch (Exception e) { continue; }
            JSONObject rd = rr.optJSONObject("data");
            JSONArray medias = rd == null ? null : rd.optJSONArray("medias");
            if (medias == null) continue;
            for (int i = 0; i < medias.length() && out.length() < limit; i++) {
                JSONObject m = medias.optJSONObject(i);
                if (m == null) continue;
                String bvid = m.optString("bvid", "");
                if (bvid.isEmpty() || !seen.add(bvid)) continue;
                try {
                    JSONObject c = new JSONObject();
                    c.put("bvid", bvid);
                    c.put("title", JsonUtil.stripHtml(m.optString("title", "")));
                    Object authorObj = m.opt("upper");
                    String author = authorObj instanceof JSONObject ? ((JSONObject) authorObj).optString("name", "") :
                            (authorObj == null ? "" : String.valueOf(authorObj));
                    if (author.isEmpty() && m.optJSONObject("owner") != null)
                        author = m.optJSONObject("owner").optString("name", "");
                    c.put("creator", author);
                    c.put("coverUrl", JsonUtil.normalizeUrl(m.optString("cover", "")));
                    c.put("durationSec", JsonUtil.optInt(m, "duration", 0));
                    c.put("description", "收藏夹：" + title);
                    c.put("source", "B站收藏夹（只读）");
                    out.put(c);
                } catch (Exception ignored) {}
            }
        }
        return out;
    }

    public synchronized JSONObject generateQr() throws Exception {
        ensureBuvid();
        JSONObject r = request("GET", "https://passport.bilibili.com/x/passport-login/web/qrcode/generate",
                null, null, HOME, false);
        if (JsonUtil.optInt(r, "code", -1) != 0) throw new IOException(apiError(r, "生成登录二维码失败"));
        JSONObject d = r.optJSONObject("data");
        if (d == null) throw new IOException("B站没有返回二维码");
        String url = d.optString("url", "");
        String key = d.optString("qrcode_key", "");
        JSONObject out = new JSONObject();
        out.put("qrcodeKey", key);
        out.put("url", url);
        out.put("imageDataUrl", "data:image/png;base64," + qrPngBase64(url));
        return out;
    }

    private static String qrPngBase64(String url) throws Exception {
        try {
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.MARGIN, 1);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            final int size = 560;
            com.google.zxing.common.BitMatrix matrix = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, size, size, hints);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                int offset = y * w;
                for (int x = 0; x < w; x++) pixels[offset + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
            }
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bitmap.setPixels(pixels, 0, w, 0, 0, w, h);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos);
            bitmap.recycle();
            return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IOException("生成二维码图片失败：" + e.getMessage(), e);
        }
    }

    public synchronized JSONObject pollQr(String key) throws Exception {
        Map<String, String> params = new HashMap<>();
        params.put("qrcode_key", key);
        params.put("source", "main-fe-header");
        JSONObject r = request("GET", "https://passport.bilibili.com/x/passport-login/web/qrcode/poll",
                params, null, HOME, false);
        int topCode = JsonUtil.optInt(r, "code", -1);
        JSONObject d = r.optJSONObject("data");
        JSONObject out = new JSONObject();
        if (topCode != 0 || d == null) {
            out.put("status", "error");
            out.put("message", apiError(r, "轮询登录状态失败"));
            return out;
        }
        int code = JsonUtil.optInt(d, "code", -1);
        String msg = d.optString("message", "");
        if (code == 0) {
            // Login cookies arrived in Set-Cookie; now retrieve the nickname.
            JSONObject acc = accountStatus();
            out.put("status", "confirmed");
            out.put("message", "登录成功");
            out.put("account", acc);
        } else if (code == 86101) {
            out.put("status", "waiting");
            out.put("message", "等待扫码");
        } else if (code == 86090) {
            out.put("status", "scanned");
            out.put("message", "已扫码，请在手机上确认登录");
        } else if (code == 86038) {
            out.put("status", "expired");
            out.put("message", "二维码已过期，请重新生成");
        } else {
            out.put("status", "error");
            out.put("message", msg.isEmpty() ? "登录状态异常（" + code + "）" : msg);
        }
        return out;
    }

    public synchronized void logout() {
        cookies.remove("SESSDATA");
        cookies.remove("bili_jct");
        cookies.remove("DedeUserID");
        cookies.remove("DedeUserID__ckMd5");
        cookies.remove("sid");
        cookies.remove("refresh_token");
        saveCookies();
    }
}
