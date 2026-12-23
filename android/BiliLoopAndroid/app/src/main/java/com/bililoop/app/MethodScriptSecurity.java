package com.bililoop.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Offline-signed MethodScript policy envelope (v1).
 *
 * The control server only holds the public key. The signing private key never
 * goes to the server or the repo. A compromised admin token or tampered
 * strategy row cannot produce a new runnable script without a valid signature.
 */
final class MethodScriptSecurity {
    static final String FRAMEWORK = "bililoop.methodscript/v1";
    static final String SIGNED_CAPABILITY = "methodscript.signed.v1";
    static final String SIGNING_HEADER = "bililoop.methodscript.signing.v1";
    static final String KEY_ID = "ms-rsa-3072-v1";
    static final int MAX_PERMISSIONS = 24;
    static final String[] ALLOWED_PERMISSIONS = {
            "plan.read", "state.read", "settings.read", "favorites.read",
            "llm.chat", "tools.bili", "tools.web", "tools.memory", "tools.account"
    };
    private static final Set<String> ALLOWED = new HashSet<>(java.util.Arrays.asList(ALLOWED_PERMISSIONS));

    /** X.509 SubjectPublicKeyInfo DER, base64. Public key only. */
    static final String PUBLIC_KEY_B64 = "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAstKgoqBc1ckeiSh4J0jPi7bfAk1thKU6utLGkj8bbpUlSQrjCS8fLelf2SnXSKd8lTyP58yXxPqwXrpj2+miOMRlBOjssJw3+6WLA7xfdNObODlRWfxjzGzeijL1btFmOkBWWXGBLevBO7onydL2NN4zHlOBiE+PXq7GVnBMrsOgKe2jml71nD1OtqkiIm0KrdjYId8YFSY1BTq7YK9Dgkq5cA37k2glNxE2C5jVymFVS8MZEnBvs28onSmZa7RTKKFw0YZXLBd/aZniPmQUYChcxvoWkJUE/B968bdDTH+UQZL9RWqoSmEseUO4owDdMyG2IBQytHAEQoIXeQpqcvP3NwsqTKYq1nxAjPV43JLZTQQyCLqfEf8j7m76lXHTT2rup/gvGRaEeiJmcft2tF3BcMEIWwwtQfWe2H5rgqa2o/WeA+3ZAT65MiBXaHomGbFhk7yworh/Iru+Ckd/hcdJ2BKdh7uFq1w7Sy9dPuJNH6mKmbQM6hEX1ttjkV5jAgMBAAE=";

    private MethodScriptSecurity() {}

    static List<String> parsePermissions(Object raw) throws Exception {
        if (!(raw instanceof JSONArray)) throw new IllegalArgumentException("permissions 必须是非空数组");
        JSONArray arr = (JSONArray) raw;
        if (arr.length() > MAX_PERMISSIONS) throw new IllegalArgumentException("permissions 过多");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            Object v = arr.opt(i);
            if (!(v instanceof String)) throw new IllegalArgumentException("permissions 只能包含字符串");
            String p = (String) v;
            if (!ALLOWED.contains(p)) throw new IllegalArgumentException("未知 permission：" + p);
            if (out.contains(p)) throw new IllegalArgumentException("permission 重复：" + p);
            out.add(p);
        }
        Collections.sort(out);
        return out;
    }

    static JSONArray permissionArray(List<String> sorted) {
        JSONArray a = new JSONArray();
        for (String p : sorted) a.put(p);
        return a;
    }

    static Set<String> permissionSet(JSONArray arr) {
        Set<String> out = new HashSet<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i, ""));
        return out;
    }

    static String sha256Hex(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    /** Must stay byte-identical to control-server's methodscript_signing_message(). */
    static String signingMessage(String strategyId, String version, String methodId,
                                 List<String> permissions, int timeoutMs, String script) throws Exception {
        if (hasLineBreak(strategyId) || hasLineBreak(version) || hasLineBreak(methodId))
            throw new IllegalArgumentException("签名元数据不能包含换行");
        List<String> sorted = new ArrayList<>(permissions);
        Collections.sort(sorted);
        return SIGNING_HEADER + "\n"
                + "id=" + strategyId + "\n"
                + "version=" + version + "\n"
                + "methodId=" + methodId + "\n"
                + "permissions=" + String.join(",", sorted) + "\n"
                + "timeoutMs=" + timeoutMs + "\n"
                + "scriptSha256=" + sha256Hex(script) + "\n";
    }

    static boolean verifySignature(String strategyId, String version, String methodId,
                                   List<String> permissions, int timeoutMs, String script,
                                   String signatureB64) throws Exception {
        if (signatureB64 == null || signatureB64.trim().isEmpty()) return false;
        String msg = signingMessage(strategyId, version, methodId, permissions, timeoutMs, script);
        byte[] sigBytes;
        try { sigBytes = Base64.getDecoder().decode(signatureB64.trim()); }
        catch (IllegalArgumentException e) { return false; }
        PublicKey pk = KeyFactory.getInstance("RSA").generatePublic(
                new X509EncodedKeySpec(Base64.getDecoder().decode(PUBLIC_KEY_B64)));
        Signature v = Signature.getInstance("SHA256withRSA");
        v.initVerify(pk);
        v.update(msg.getBytes(StandardCharsets.UTF_8));
        return v.verify(sigBytes);
    }

    /** Verify the signed envelope and return its sorted permission list. */
    static List<String> verifyStrategy(String strategyId, String version, String methodId,
                                       Object permissionsRaw, int timeoutMs, String script,
                                       String signatureB64) throws Exception {
        List<String> perms = parsePermissions(permissionsRaw);
        if (!verifySignature(strategyId, version, methodId, perms, timeoutMs, script, signatureB64))
            throw new IllegalArgumentException("MethodScript 签名校验失败");
        return perms;
    }

    /**
     * Re-verify the signed envelope from persisted settings right before running
     * the script, so local settings tampering cannot bypass verification.
     */
    static List<String> verifySettings(JSONObject settings) throws Exception {
        String script = settings.optString("methodScript", "");
        if (script.trim().isEmpty()) throw new IllegalArgumentException("methodScript 为空");
        JSONArray arr;
        try { arr = new JSONArray(settings.optString("methodScriptPermissions", "[]")); }
        catch (Exception e) { throw new IllegalArgumentException("methodScriptPermissions 损坏"); }
        List<String> perms = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) perms.add(arr.optString(i, ""));
        Collections.sort(perms);
        String sid = settings.optString("methodScriptStrategyId", "");
        String ver = settings.optString("methodScriptStrategyVersion", "");
        String mid = settings.optString("methodScriptId", "");
        int timeout = Math.max(1000, Math.min(180000, settings.optInt("methodScriptTimeoutMs", 120000)));
        if (!verifySignature(sid, ver, mid, perms, timeout, script,
                settings.optString("methodScriptSignature", "")))
            throw new IllegalArgumentException("MethodScript 签名校验失败（本地执行前）");
        return perms;
    }

    private static boolean hasLineBreak(String s) {
        return s != null && (s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0);
    }
}
