package com.bililoop.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small best-effort web search using Bing's RSS endpoint (no API key required). */
final class WebSearch {
    private static final String UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    private static final Pattern ITEM = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern TITLE = Pattern.compile("<title>(.*?)</title>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern LINK = Pattern.compile("<link>(.*?)</link>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern DESC = Pattern.compile("<description>(.*?)</description>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private WebSearch() {}

    static JSONArray search(String query) throws IOException {
        String url = "https://www.bing.com/search?format=rss&setlang=zh-hans&q=" +
                URLEncoder.encode(query == null ? "" : query, "UTF-8");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.5");
        int status = conn.getResponseCode();
        InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (in == null) throw new IOException("联网搜索没有返回内容（HTTP " + status + "）");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        conn.disconnect();
        String xml = out.toString("UTF-8");
        if (status >= 400) throw new IOException("联网搜索失败（HTTP " + status + "）");
        JSONArray arr = new JSONArray();
        Matcher m = ITEM.matcher(xml);
        while (m.find() && arr.length() < 8) {
            String body = m.group(1);
            String title = clean(TITLE, body);
            String link = clean(LINK, body);
            String desc = clean(DESC, body);
            if (title.isEmpty() || link.isEmpty()) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("title", title);
                o.put("url", link);
                o.put("snippet", JsonUtil.truncate(desc, 420));
                arr.put(o);
            } catch (Exception ignored) {}
        }
        return arr;
    }

    private static String clean(Pattern p, String body) {
        Matcher m = p.matcher(body);
        if (!m.find()) return "";
        String s = m.group(1);
        s = s.replace("<![CDATA[", "").replace("]]>", "");
        s = s.replaceAll("<[^>]+>", " ");
        s = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ");
        return s.replaceAll("\\s+", " ").trim();
    }
}
