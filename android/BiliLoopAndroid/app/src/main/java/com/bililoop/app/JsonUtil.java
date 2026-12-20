package com.bililoop.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class JsonUtil {
    private JsonUtil() {}

    static JSONObject obj(String json) {
        try {
            return new JSONObject(json);
        } catch (JSONException e) {
            throw new IllegalArgumentException("JSON 格式不正确：" + e.getMessage(), e);
        }
    }

    static JSONObject copy(JSONObject value) {
        try {
            return value == null ? null : new JSONObject(value.toString());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static JSONArray copy(JSONArray value) {
        try {
            return value == null ? null : new JSONArray(value.toString());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static JSONObject getObject(JSONObject parent, String key) {
        return parent == null ? null : parent.optJSONObject(key);
    }

    static JSONArray getArray(JSONObject parent, String key) {
        if (parent == null) return null;
        JSONArray arr = parent.optJSONArray(key);
        return arr == null ? null : arr;
    }

    static long optLong(JSONObject o, String key, long fallback) {
        if (o == null) return fallback;
        Object v = o.opt(key);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try { return Long.parseLong(((String) v).trim()); } catch (Exception ignored) {}
        }
        return fallback;
    }

    static int optInt(JSONObject o, String key, int fallback) {
        return (int) optLong(o, key, fallback);
    }

    static boolean isTruthy(JSONObject o, String key) {
        if (o == null) return false;
        Object v = o.opt(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        if (v instanceof String) return "true".equalsIgnoreCase((String) v) || "1".equals(v);
        return false;
    }

    static String joinStrings(JSONArray arr, String separator) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append(separator);
            sb.append(arr.optString(i, ""));
        }
        return sb.toString();
    }

    static List<String> stringList(JSONArray arr) {
        List<String> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "").trim();
            if (!s.isEmpty()) list.add(s);
        }
        return list;
    }

    static JSONArray fromStrings(List<String> list) {
        JSONArray arr = new JSONArray();
        for (String s : list) arr.put(s);
        return arr;
    }

    static String formatDuration(int seconds) {
        if (seconds <= 0) return "";
        int m = seconds / 60;
        int s = seconds % 60;
        return String.format(java.util.Locale.ROOT, "%d:%02d", m, s);
    }

    static int parseDurationText(String text) {
        if (text == null) return 0;
        text = text.trim();
        if (text.isEmpty()) return 0;
        try {
            if (!text.contains(":")) return Integer.parseInt(text);
            String[] parts = text.split(":");
            int sec = 0;
            for (String p : parts) sec = sec * 60 + Integer.parseInt(p.trim());
            return sec;
        } catch (Exception e) {
            return 0;
        }
    }

    static String stripHtml(String html) {
        if (html == null) return "";
        return android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                .replace('\u00a0', ' ').trim();
    }

    static String normalizeUrl(String url) {
        if (url == null) return "";
        url = url.trim();
        if (url.startsWith("//")) return "https:" + url;
        if (url.startsWith("http://")) return "https://" + url.substring(7);
        return url;
    }

    static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
