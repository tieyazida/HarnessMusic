package com.tieyazida.claudemusic.api;

import com.tieyazida.claudemusic.model.LoginResult;
import com.tieyazida.claudemusic.model.LoginSession;
import com.tieyazida.claudemusic.model.UserProfile;
import com.tieyazida.claudemusic.util.CookieUtil;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 网易云音乐扫码登录（移植自 music-lib 的 {@code netease/login.go}）。
 *
 * <p>流程：申请 unikey -> 展示 {@code https://music.163.com/login?codekey=xxx} 二维码 ->
 * 轮询 {@code client/login}；803 表示成功，Set-Cookie 中带 MUSIC_U。</p>
 */
public final class NeteaseLoginApi {
    public static final String SOURCE = "netease";

    private static final String KEY_API = "https://interface.music.163.com/api/login/qrcode/unikey";
    private static final String CHECK_API = "https://interface.music.163.com/api/login/qrcode/client/login";
    private static final String ACCOUNT_API = "https://music.163.com/api/nuser/account/get";
    private static final String REFERER = "https://music.163.com/";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/3.0.18.203152";

    private NeteaseLoginApi() {
    }

    public static LoginSession create() throws Exception {
        Map<String, String> headers = baseHeaders();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        HttpClient.Response response = HttpClient.request(
                KEY_API, "POST", headers, "type=3", 12000,
                "application/x-www-form-urlencoded");
        if (response.statusCode >= 400) {
            throw new Exception("网易云二维码接口 HTTP " + response.statusCode);
        }
        JSONObject json = asObject(HttpClient.parseJson(response.body));
        int code = json == null ? -1 : json.optInt("code", -1);
        String key = json == null ? "" : json.optString("unikey", "").trim();
        if (code != 200 || key.isEmpty()) {
            throw new Exception("网易云二维码获取失败（code=" + code + "）");
        }
        String url = "https://music.163.com/login?codekey=" + enc(key);
        return new LoginSession(SOURCE, key, url, "",
                System.currentTimeMillis() + 5 * 60 * 1000L, null);
    }

    public static LoginResult check(String key) throws Exception {
        String unikey = key == null ? "" : key.trim();
        if (unikey.isEmpty()) {
            throw new Exception("网易云登录 key 为空");
        }
        Map<String, String> headers = baseHeaders();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        String form = "key=" + enc(unikey) + "&type=3";
        HttpClient.Response response = HttpClient.request(
                CHECK_API, "POST", headers, form, 12000,
                "application/x-www-form-urlencoded");
        if (response.statusCode >= 400) {
            throw new Exception("网易云登录状态接口 HTTP " + response.statusCode);
        }
        JSONObject json = asObject(HttpClient.parseJson(response.body));
        int code = json == null ? -1 : json.optInt("code", -1);
        String message = json == null ? "" : json.optString("message", "");

        Map<String, String> cookies = CookieUtil.fromSetCookie(response.setCookies());
        String bodyCookie = json == null ? "" : json.optString("cookie", "").trim();
        if (!bodyCookie.isEmpty()) {
            cookies.putAll(CookieUtil.parse(bodyCookie));
        }
        String cookie = bodyCookie.isEmpty() ? CookieUtil.join(cookies) : bodyCookie;

        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("code", String.valueOf(code));
        return new LoginResult(SOURCE, unikey, mapStatus(code),
                message.isEmpty() ? defaultMessage(code) : message,
                cookie, cookies, extra);
    }

    /** 用登录 Cookie 拉取账号昵称/头像；失败不影响登录态保存。 */
    public static UserProfile fetchProfile(String cookie) throws Exception {
        String cookieHeader = cookie == null ? "" : cookie.trim();
        if (cookieHeader.isEmpty()) {
            return null;
        }
        Map<String, String> headers = baseHeaders();
        headers.put("Cookie", cookieHeader);
        HttpClient.Response response = HttpClient.request(ACCOUNT_API, "GET", headers, null, 10000);
        if (response.statusCode >= 400) {
            return null;
        }
        JSONObject root = asObject(HttpClient.parseJson(response.body));
        if (root == null) {
            return null;
        }
        JSONObject profile = root.optJSONObject("profile");
        if (profile == null) {
            return null;
        }
        UserProfile user = new UserProfile();
        user.source = SOURCE;
        user.userId = profile.optString("userId", "");
        user.nickname = profile.optString("nickname", "");
        user.avatarUrl = profile.optString("avatarUrl", "");
        user.signature = profile.optString("signature", "");
        user.vip = profile.optInt("vipType", 0) > 0;
        return user.nickname.isEmpty() && user.userId.isEmpty() ? null : user;
    }

    private static Map<String, String> baseHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", UA);
        headers.put("Referer", REFERER);
        return headers;
    }

    private static LoginResult.Status mapStatus(int code) {
        switch (code) {
            case 803:
                return LoginResult.Status.SUCCESS;
            case 802:
                return LoginResult.Status.SCANNED;
            case 800:
                return LoginResult.Status.EXPIRED;
            case 801:
                return LoginResult.Status.WAITING;
            default:
                return LoginResult.Status.FAILED;
        }
    }

    private static String defaultMessage(int code) {
        switch (code) {
            case 803:
                return "登录成功";
            case 802:
                return "已扫码，请在手机上确认";
            case 800:
                return "二维码已过期";
            case 801:
                return "等待扫码";
            default:
                return "登录失败（code=" + code + "）";
        }
    }

    private static JSONObject asObject(Object parsed) {
        return parsed instanceof JSONObject ? (JSONObject) parsed : null;
    }

    private static String enc(String value) {
        try {
            return java.net.URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (Exception e) {
            return value == null ? "" : value;
        }
    }
}
