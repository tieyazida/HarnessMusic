package com.tieyazida.claudemusic.api;

import android.util.Base64;

import com.tieyazida.claudemusic.model.LoginResult;
import com.tieyazida.claudemusic.model.LoginSession;
import com.tieyazida.claudemusic.model.UserProfile;
import com.tieyazida.claudemusic.util.CookieUtil;

import org.json.JSONObject;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 酷狗音乐扫码登录（移植自 music-lib 的 {@code kugou/login.go}）。
 *
 * <p>二维码 key 来自 {@code login-user.kugou.com/v2/qrcode}；轮询成功后会拿到
 * {@code token / userid}，再尽力注册设备换取 {@code dfid}，最终拼成酷狗 Cookie。</p>
 */
public final class KugouLoginApi {
    public static final String SOURCE = "kugou";

    private static final String QR_KEY_API = "https://login-user.kugou.com/v2/qrcode";
    private static final String QR_CHECK_API = "https://login-user.kugou.com/v2/get_userinfo_qrcode";
    private static final String REGISTER_API = "https://userservice.kugou.com/risk/v2/r_register_dev";

    private static final String SIGN_KEY = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt";
    private static final String LITE_SIGN = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA";
    private static final String LITE_APP_ID = "3116";
    private static final String LITE_VER = "11440";
    private static final String PUBLIC_KEY =
            "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDECi0Np2UR87scwrvTr72L6oO01rBbbBPriSDFPxr3Z5syug0O24QyQO8bg27"
                    + "+0+4kBzTBTBOZ/WWU0WryL1JSXRTXLgFVxtzIY41Pe7lPOgsfTCn5kZcvKhYKJesKnnJDNr5/abvTGf+rHG3YRwsCHcQ08"
                    + "/q6ifSioBszvb3QiwIDAQAB";
    private static final String UA = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi";
    private static final String RANDOM_CHARS = "1234567890ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private KugouLoginApi() {
    }

    public static LoginSession create() throws Exception {
        Map<String, String> cookies = initDevice();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("appid", "1001");
        params.put("type", "1");
        params.put("plat", "4");
        params.put("qrcode_txt", "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid="
                + LITE_APP_ID + "&");
        params.put("srcappid", "2919");

        JSONObject json = loginGet(QR_KEY_API, params, cookies);
        JSONObject data = json == null ? null : json.optJSONObject("data");
        String key = data == null ? "" : data.optString("qrcode", "").trim();
        if (key.isEmpty()) {
            int status = json == null ? -1 : json.optInt("status", -1);
            int errorCode = json == null ? -1 : json.optInt("error_code", -1);
            String error = json == null ? "" : json.optString("error", "");
            throw new Exception("酷狗二维码获取失败（status=" + status
                    + " error_code=" + errorCode + (error.isEmpty() ? "" : " " + error) + "）");
        }
        String url = "https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode=" + enc(key);
        return new LoginSession(SOURCE, key, url, "",
                System.currentTimeMillis() + 5 * 60 * 1000L, null);
    }

    public static LoginResult check(String key) throws Exception {
        String qrcode = key == null ? "" : key.trim();
        if (qrcode.isEmpty()) {
            throw new Exception("酷狗登录 key 为空");
        }
        Map<String, String> cookies = initDevice();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("plat", "4");
        params.put("appid", LITE_APP_ID);
        params.put("srcappid", "2919");
        params.put("qrcode", qrcode);

        JSONObject json = loginGet(QR_CHECK_API, params, cookies);
        JSONObject data = json == null ? null : json.optJSONObject("data");
        int state = data == null ? -1 : data.optInt("status", -1);
        LoginResult.Status status = mapStatus(state);

        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("status", String.valueOf(state));
        extra.put("error_code", String.valueOf(json == null ? -1 : json.optInt("error_code", -1)));
        String nickname = firstNonEmpty(
                data == null ? "" : data.optString("nickname", ""),
                data == null ? "" : data.optString("username", ""),
                data == null ? "" : data.optString("user_name", ""));
        String avatar = firstNonEmpty(
                data == null ? "" : data.optString("pic", ""),
                data == null ? "" : data.optString("avatar", ""),
                data == null ? "" : data.optString("headimg", ""));
        String message = json == null ? "" : json.optString("error", "");
        if (message.isEmpty()) {
            message = "status=" + state;
        }

        if (status != LoginResult.Status.SUCCESS) {
            return new LoginResult(SOURCE, qrcode, status, message, "", null, extra);
        }

        String token = data == null ? "" : data.optString("token", "").trim();
        String userId = data == null ? "" : formatNumeric(data.opt("userid"));
        if (token.isEmpty() || userId.isEmpty() || "0".equals(userId)) {
            extra.put("token", token);
            return new LoginResult(SOURCE, qrcode, LoginResult.Status.FAILED,
                    "扫码成功，但未拿到 token/userid", "", null, extra);
        }
        cookies.put("token", token);
        cookies.put("userid", userId);
        try {
            registerDevice(cookies);
        } catch (Exception e) {
            extra.put("register_error", e.getMessage() == null ? "unknown" : e.getMessage());
        }
        extra.put("userid", userId);
        if (!nickname.isEmpty()) {
            extra.put("nickname", nickname);
        }
        if (!avatar.isEmpty()) {
            extra.put("avatar", avatar);
        }
        String cookie = CookieUtil.join(cookies);
        return new LoginResult(SOURCE, qrcode, LoginResult.Status.SUCCESS,
                "登录成功", cookie, cookies, extra);
    }

    /**
     * 酷狗二维码接口不直接返回昵称/头像。若响应里带了就使用，否则用 userid 生成占位资料。
     */
    public static UserProfile fetchProfile(String cookie, LoginResult result) {
        Map<String, String> cookies = CookieUtil.parse(cookie);
        String userId = result == null ? "" : result.extra.get("userid");
        if (userId == null || userId.isEmpty()) {
            userId = CookieUtil.get(cookies, "userid");
        }
        String nickname = result == null ? "" : result.extra.get("nickname");
        if (nickname == null) {
            nickname = "";
        }
        if (nickname.isEmpty()) {
            nickname = userId.isEmpty() ? "酷狗用户" : "酷狗用户 " + mask(userId);
        }
        String avatar = result == null ? "" : result.extra.get("avatar");
        UserProfile profile = new UserProfile();
        profile.source = SOURCE;
        profile.userId = userId == null ? "" : userId;
        profile.nickname = nickname;
        profile.avatarUrl = avatar == null ? "" : avatar;
        profile.vip = false;
        return profile;
    }

    // ---------------- 设备与签名 ----------------

    private static Map<String, String> initDevice() {
        Map<String, String> cookies = new LinkedHashMap<>();
        String guid = randomGuid();
        cookies.put("KUGOU_API_GUID", guid);
        cookies.put("KUGOU_API_MID", new BigInteger(1, md5Bytes(guid)).toString());
        cookies.put("KUGOU_API_MAC", randomString(12));
        cookies.put("KUGOU_API_DEV", randomString(16));
        return cookies;
    }

    private static JSONObject loginGet(String apiUrl, Map<String, String> params,
                                       Map<String, String> cookies) throws Exception {
        String clienttime = String.valueOf(System.currentTimeMillis() / 1000L);
        Map<String, String> finalParams = new LinkedHashMap<>();
        finalParams.put("dfid", firstNonEmpty(cookies.get("dfid"), "-"));
        finalParams.put("mid", firstNonEmpty(cookies.get("KUGOU_API_MID"), "-"));
        finalParams.put("uuid", "-");
        finalParams.put("appid", LITE_APP_ID);
        finalParams.put("clientver", LITE_VER);
        finalParams.put("clienttime", clienttime);
        if (params != null) {
            finalParams.putAll(params);
        }
        finalParams.put("signature", sign(finalParams, SIGN_KEY, ""));

        String url = apiUrl + "?" + sortedQuery(finalParams);
        Map<String, String> headers = loginHeaders(finalParams, clienttime, cookies);
        HttpClient.Response response = HttpClient.request(url, "GET", headers, null, 12000);
        if (response.statusCode >= 400) {
            throw new Exception("酷狗登录接口 HTTP " + response.statusCode);
        }
        return asObject(HttpClient.parseJson(response.body));
    }

    private static Map<String, String> loginHeaders(Map<String, String> params, String clienttime,
                                                    Map<String, String> cookies) {
        Map<String, String> headers = new LinkedHashMap<>();
        String dfid = firstNonEmpty(params.get("dfid"), "-");
        String mid = firstNonEmpty(params.get("mid"), "-");
        headers.put("User-Agent", UA);
        headers.put("dfid", dfid);
        headers.put("clienttime", clienttime);
        headers.put("mid", mid);
        headers.put("kg-rc", "1");
        headers.put("kg-thash", "5d816a0");
        headers.put("kg-rec", "1");
        headers.put("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F");
        headers.put("Cookie", CookieUtil.join(cookies));
        addRandomIp(headers);
        return headers;
    }

    private static void addRandomIp(Map<String, String> headers) {
        String[] prefixes = {"116.255", "116.228", "218.192", "124.0", "14.132",
                "183.14", "58.14", "113.116", "120.230"};
        String prefix = prefixes[RANDOM.nextInt(prefixes.length)];
        String ip = prefix + "." + (RANDOM.nextInt(254) + 1) + "." + (RANDOM.nextInt(254) + 1);
        headers.put("X-Forwarded-For", ip);
        headers.put("X-Real-IP", ip);
    }

    private static String sign(Map<String, String> params, String key, String data) {
        StringBuilder joined = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(params).entrySet()) {
            joined.append(e.getKey()).append('=').append(e.getValue());
        }
        return md5(key + joined + (data == null ? "" : data) + key);
    }

    private static String sortedQuery(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(params).entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        return sb.toString();
    }

    // ---------------- 设备注册 ----------------

    /** 登录后注册设备，换取 dfid；失败只记录，不影响登录。 */
    private static void registerDevice(Map<String, String> cookies) throws Exception {
        String aesSeed = randomString(6).toLowerCase(Locale.US);
        String digest = md5(aesSeed);
        byte[] aesKey = digest.substring(0, 16).getBytes(StandardCharsets.UTF_8);
        byte[] aesIv = digest.substring(16, 32).getBytes(StandardCharsets.UTF_8);

        JSONObject device = new JSONObject();
        device.put("availableRamSize", 4983533568L);
        device.put("availableRomSize", 48114719);
        device.put("availableSDSize", 48114717);
        device.put("basebandVer", "");
        device.put("batteryLevel", 100);
        device.put("batteryStatus", 3);
        device.put("brand", "Redmi");
        device.put("buildSerial", "unknown");
        device.put("device", "marble");
        device.put("imei", firstNonEmpty(cookies.get("KUGOU_API_GUID"), ""));
        device.put("imsi", "");
        device.put("manufacturer", "Xiaomi");
        device.put("uuid", firstNonEmpty(cookies.get("KUGOU_API_GUID"), ""));
        device.put("accelerometer", false);
        device.put("accelerometerValue", "");
        device.put("gravity", false);
        device.put("gravityValue", "");
        device.put("gyroscope", false);
        device.put("gyroscopeValue", "");
        device.put("light", false);
        device.put("lightValue", "");
        device.put("magnetic", false);
        device.put("magneticValue", "");
        device.put("orientation", false);
        device.put("orientationValue", "");
        device.put("pressure", false);
        device.put("pressureValue", "");
        device.put("step_counter", false);
        device.put("step_counterValue", "");
        device.put("temperature", false);
        device.put("temperatureValue", "");

        byte[] encrypted = aesCbcEncrypt(
                device.toString().getBytes(StandardCharsets.UTF_8), aesKey, aesIv);
        String data = Base64.encodeToString(encrypted, Base64.NO_WRAP);

        JSONObject pPayload = new JSONObject();
        pPayload.put("aes", aesSeed);
        pPayload.put("uid", firstNonEmpty(cookies.get("userid"), ""));
        pPayload.put("token", firstNonEmpty(cookies.get("token"), ""));
        String p = rsaPkcs1Hex(pPayload.toString());

        String clienttime = String.valueOf(System.currentTimeMillis() / 1000L);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("dfid", firstNonEmpty(cookies.get("dfid"), "-"));
        params.put("mid", firstNonEmpty(cookies.get("KUGOU_API_MID"), "-"));
        params.put("uuid", "-");
        params.put("appid", LITE_APP_ID);
        params.put("clientver", LITE_VER);
        params.put("clienttime", clienttime);
        params.put("token", firstNonEmpty(cookies.get("token"), ""));
        params.put("userid", firstNonEmpty(cookies.get("userid"), ""));
        params.put("part", "1");
        params.put("platid", "1");
        params.put("p", p);
        params.put("signature", sign(params, LITE_SIGN, data));

        String url = REGISTER_API + "?" + sortedQuery(params);
        Map<String, String> headers = new LinkedHashMap<>();
        String dfid = firstNonEmpty(params.get("dfid"), "-");
        String mid = firstNonEmpty(params.get("mid"), "-");
        headers.put("User-Agent", UA);
        headers.put("dfid", dfid);
        headers.put("clienttime", clienttime);
        headers.put("mid", mid);
        headers.put("kg-rc", "1");
        headers.put("kg-thash", "5d816a0");
        headers.put("kg-rec", "1");
        headers.put("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F");
        headers.put("Cookie", CookieUtil.join(cookies));
        addRandomIp(headers);

        HttpClient.Response response = HttpClient.request(url, "POST", headers, data, 12000, "");
        if (response.statusCode >= 400) {
            throw new Exception("酷狗设备注册 HTTP " + response.statusCode);
        }
        String body = response.body == null ? "" : response.body.trim();
        if (!body.startsWith("{")) {
            throw new Exception("酷狗设备注册返回非 JSON");
        }
        JSONObject json = asObject(HttpClient.parseJson(body));
        if (json == null || json.optInt("status", -1) != 1) {
            throw new Exception("酷狗设备注册失败");
        }
        JSONObject result = json.optJSONObject("data");
        String newDfid = result == null ? "" : result.optString("dfid", "").trim();
        if (!newDfid.isEmpty()) {
            cookies.put("dfid", newDfid);
        }
    }

    private static byte[] aesCbcEncrypt(byte[] data, byte[] key, byte[] iv) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return cipher.doFinal(data);
    }

    private static String rsaPkcs1Hex(String payload) throws Exception {
        byte[] keyBytes = Base64.decode(PUBLIC_KEY, Base64.DEFAULT);
        KeyFactory factory = KeyFactory.getInstance("RSA");
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, factory.generatePublic(new X509EncodedKeySpec(keyBytes)));
        byte[] encrypted = cipher.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(encrypted.length * 2);
        for (byte b : encrypted) {
            sb.append(String.format(Locale.US, "%02X", b & 0xFF));
        }
        return sb.toString();
    }

    // ---------------- 状态映射与工具 ----------------

    private static LoginResult.Status mapStatus(int status) {
        switch (status) {
            case 4:
                return LoginResult.Status.SUCCESS;
            case 2:
            case 3:
                return LoginResult.Status.SCANNED;
            case -1:
            case 5:
            case 6:
                return LoginResult.Status.EXPIRED;
            case 0:
            case 1:
                return LoginResult.Status.WAITING;
            default:
                return LoginResult.Status.FAILED;
        }
    }

    private static String randomString(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(RANDOM_CHARS.charAt(RANDOM.nextInt(RANDOM_CHARS.length())));
        }
        return sb.toString();
    }

    private static String randomGuid() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        bytes[6] = (byte) ((bytes[6] & 0x0F) | 0x40);
        bytes[8] = (byte) ((bytes[8] & 0x3F) | 0x80);
        String hex = hex(bytes);
        return hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" + hex.substring(12, 16)
                + "-" + hex.substring(16, 20) + "-" + hex.substring(20);
    }

    private static String md5(String input) {
        return hex(md5Bytes(input == null ? "" : input));
    }

    private static byte[] md5Bytes(String input) {
        try {
            return MessageDigest.getInstance("MD5").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new byte[16];
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    private static JSONObject asObject(Object parsed) {
        return parsed instanceof JSONObject ? (JSONObject) parsed : null;
    }

    private static String formatNumeric(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Number) {
            return String.valueOf(((Number) value).longValue());
        }
        String text = String.valueOf(value).trim();
        if (text.endsWith(".0")) {
            text = text.substring(0, text.length() - 2);
        }
        return text;
    }

    private static String firstNonEmpty(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return "";
    }

    private static String mask(String userId) {
        if (userId == null || userId.isEmpty()) {
            return "";
        }
        if (userId.length() <= 4) {
            return userId;
        }
        return "****" + userId.substring(userId.length() - 4);
    }

    private static String enc(String value) {
        try {
            return java.net.URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (Exception e) {
            return value == null ? "" : value;
        }
    }
}
