package com.bililoop.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Read-only check for a newer BiliLoop APK (served by the same public
 * control-plane host as the optional experiment service).
 *
 * <p>This only sends the installed version code/name and platform; it does not
 * send a user id, experiment token, account, API key or any local content.
 * The app never downloads or installs an APK silently: a newer release merely
 * exposes a browser link that the user has to open explicitly.</p>
 */
final class UpdateChecker {
    private static final String UPDATE_PATH = "/v1/app/update";
    private static final String PREFS = "bililoop_update";
    private static final String KEY_REMINDERS = "remindersEnabled";
    private static final String KEY_AUTO_BACKOFF_UNTIL = "autoCheckBackoffUntil";
    private static final long AUTO_CHECK_BACKOFF_MS = 12L * 60 * 60 * 1000;
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 12000;

    private final Context ctx;
    private final SharedPreferences prefs;

    UpdateChecker(Context context) {
        this.ctx = context.getApplicationContext();
        this.prefs = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    boolean remindersEnabled() {
        return prefs.getBoolean(KEY_REMINDERS, true);
    }

    JSONObject prefsJson() throws Exception {
        JSONObject out = new JSONObject();
        out.put("ok", true);
        out.put("remindersEnabled", remindersEnabled());
        return out;
    }

    JSONObject setRemindersEnabled(boolean enabled) throws Exception {
        prefs.edit().putBoolean(KEY_REMINDERS, enabled).apply();
        return prefsJson();
    }

    /** Auto-check is skipped while the server was unreachable recently. */
    boolean autoCheckAllowed() {
        return System.currentTimeMillis() >= prefs.getLong(KEY_AUTO_BACKOFF_UNTIL, 0L);
    }

    private void markAutoCheckFailure() {
        prefs.edit().putLong(KEY_AUTO_BACKOFF_UNTIL,
                System.currentTimeMillis() + AUTO_CHECK_BACKOFF_MS).apply();
    }

    private void markAutoCheckSuccess() {
        if (prefs.getLong(KEY_AUTO_BACKOFF_UNTIL, 0L) != 0L) {
            prefs.edit().remove(KEY_AUTO_BACKOFF_UNTIL).apply();
        }
    }

    JSONObject info() throws Exception {
        JSONObject out = new JSONObject();
        PackageInfo pi = packageInfo();
        out.put("platform", "android");
        out.put("versionCode", longVersionCode(pi));
        out.put("versionName", pi.versionName == null ? "" : pi.versionName);
        out.put("remindersEnabled", remindersEnabled());
        out.put("autoCheckAllowed", autoCheckAllowed());
        return out;
    }

    JSONObject check() throws IOException {
        JSONObject inst;
        try {
            inst = info();
        } catch (Exception e) {
            throw new IOException("读取本机版本失败");
        }
        String versionName = inst.optString("versionName", "");
        long versionCode = inst.optLong("versionCode", 0);
        HttpURLConnection conn = null;
        try {
            String qs = "?platform=android&versionCode=" + versionCode
                    + "&versionName=" + URLEncoder.encode(versionName, "UTF-8");
            URL url = new URL(ExperimentManager.BASE_URL + UPDATE_PATH + qs);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "BiliLoop/" + versionName
                    + " (Android " + Build.VERSION.RELEASE + ")");
            conn.setUseCaches(false);

            int status = conn.getResponseCode();
            InputStream stream = status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(stream);
            JSONObject out;
            try {
                out = new JSONObject(body);
            } catch (Exception e) {
                throw new IOException("更新服务返回异常（HTTP " + status + "）");
            }
            if (status < 200 || status >= 300) {
                String msg = out.optString("error", "HTTP " + status);
                throw new IOException(msg);
            }
            // Keep the canonical server shape but make installed info explicit
            // so the UI can still show it if a future server omits `current`.
            try {
                out.put("installedVersionCode", versionCode);
                out.put("installedVersionName", versionName);
                out.put("remindersEnabled", remindersEnabled());
            } catch (Exception ignored) {}
            markAutoCheckSuccess();
            return out;
        } catch (SocketTimeoutException e) {
            markAutoCheckFailure();
            throw new IOException("检查超时，请检查网络后重试");
        } catch (IOException e) {
            markAutoCheckFailure();
            String m = e.getMessage();
            if (m != null && m.startsWith("检查超时")) throw e;
            throw new IOException("检查更新失败：" + (m == null || m.isEmpty() ? "网络异常" : m));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private PackageInfo packageInfo() throws PackageManager.NameNotFoundException {
        PackageManager pm = ctx.getPackageManager();
        if (Build.VERSION.SDK_INT >= 33) {
            return pm.getPackageInfo(ctx.getPackageName(), PackageManager.PackageInfoFlags.of(0));
        }
        return pm.getPackageInfo(ctx.getPackageName(), 0);
    }

    private static long longVersionCode(PackageInfo pi) {
        if (Build.VERSION.SDK_INT >= 28) return pi.getLongVersionCode();
        return pi.versionCode;
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try { in.close(); } catch (Exception ignored) {}
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
