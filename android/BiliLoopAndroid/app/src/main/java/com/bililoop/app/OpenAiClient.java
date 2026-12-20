package com.bililoop.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Minimal OpenAI-compatible Chat Completions client with tool calling. */
final class OpenAiClient {
    private OpenAiClient() {}

    static String endpoint(JSONObject settings) {
        String base = settings.optString("apiBaseUrl", "https://api.deepseek.com/v1").trim();
        if (base.isEmpty()) base = "https://api.deepseek.com/v1";
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (base.endsWith("/chat/completions")) return base;
        return base + "/chat/completions";
    }

    static JSONObject chat(JSONObject settings, JSONArray messages, JSONArray tools, double temperature) throws IOException {
        String key = settings.optString("apiKey", "").trim();
        String model = settings.optString("model", "").trim();
        if (key.isEmpty() || model.isEmpty()) throw new IOException("请先在设置里填写 API Key 和模型名。");
        try {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("messages", messages);
            body.put("temperature", temperature);
            if (tools != null && tools.length() > 0) body.put("tools", tools);

            HttpURLConnection conn = (HttpURLConnection) new URL(endpoint(settings)).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(240000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + key);
            conn.setRequestProperty("User-Agent", "BiliLoop-Android/1.0");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int status = conn.getResponseCode();
            InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String text = "";
            if (in != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                text = out.toString("UTF-8");
            }
            conn.disconnect();
            if (status >= 400) {
                String detail = text;
                try {
                    JSONObject err = new JSONObject(text);
                    JSONObject e = err.optJSONObject("error");
                    if (e != null) detail = e.optString("message", detail);
                } catch (Exception ignored) {}
                throw new IOException("云端模型返回 HTTP " + status + "：" + JsonUtil.truncate(detail, 500));
            }
            JSONObject resp;
            try { resp = new JSONObject(text); }
            catch (Exception e) { throw new IOException("云端模型返回了非 JSON：" + JsonUtil.truncate(text, 300), e); }
            JSONArray choices = resp.optJSONArray("choices");
            if (choices == null || choices.length() == 0) throw new IOException("云端模型没有返回候选回复");
            JSONObject choice = choices.optJSONObject(0);
            JSONObject message = choice == null ? null : choice.optJSONObject("message");
            if (message == null) throw new IOException("云端模型返回缺少 message");
            return message;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("调用云端模型失败：" + e.getMessage(), e);
        }
    }

    static String testConnection(JSONObject settings) throws Exception {
        JSONArray messages = new JSONArray();
        JSONObject m = new JSONObject();
        m.put("role", "user");
        m.put("content", "请只回复：连接成功");
        messages.put(m);
        JSONObject reply = chat(settings, messages, null, 0.0);
        return reply.optString("content", "").trim();
    }
}
