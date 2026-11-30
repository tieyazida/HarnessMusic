package com.tieyazida.claudemusic.api;

import android.os.Build;
import android.util.Log;

import com.tieyazida.claudemusic.model.LoginResult;
import com.tieyazida.claudemusic.model.LoginSession;
import com.tieyazida.claudemusic.model.UserProfile;
import com.tieyazida.claudemusic.util.CookieUtil;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * QQ 音乐登录，支持三种方式：
 *
 * <ul>
 *   <li>微信扫码（移植自 music-lib 的 {@code qq/login.go} 微信分支）；</li>
 *   <li>QQ 网页授权：在 App 内 WebView 登录 QQ 后拿到 code，再换 qm_keyst；</li>
 *   <li>手机号 + 短信验证码：官方 Android 接口，单机免扫码。</li>
 * </ul>
 *
 * <p>后两种都只依赖 QQ 音乐自己的服务端，不需要本 App 在微信开放平台/QQ 互联注册，
 * 因此在同一台手机上也能完成登录。</p>
 */
public final class QQMusicLoginApi {
    public static final String SOURCE = "qqmusic";

    private static final String WX_APP_ID = "wx48db31d50e334801";
    private static final String QQ_APP_ID = "100497308";
    private static final String WX_REDIRECT =
            "https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/";
    private static final String WX_QR_CONNECT = "https://open.weixin.qq.com/connect/qrconnect";
    private static final String WX_QR_CHECK = "https://lp.open.weixin.qq.com/connect/l/qrconnect";
    private static final String QQ_AUTH = "https://graph.qq.com/oauth2.0/authorize";
    private static final String MUSIC_API = "https://u.y.qq.com/cgi-bin/musicu.fcg";
    private static final String PROFILE_API =
            "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg";
    private static final String TAG = "QQMusicLoginApi";

    public static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final String PHONE_UA = "QQMusic 20090008(android 13)";
    private static final int ANDROID_CT = 11;
    private static final int ANDROID_CV = 20090008;

    private static volatile String sDeviceId;

    private QQMusicLoginApi() {
    }

    /** 手机验证码发送结果。 */
    public static final class PhoneCodeResult {
        public final boolean sent;
        public final boolean captcha;
        public final String securityUrl;
        public final String message;

        PhoneCodeResult(boolean sent, boolean captcha, String securityUrl, String message) {
            this.sent = sent;
            this.captcha = captcha;
            this.securityUrl = securityUrl == null ? "" : securityUrl;
            this.message = message == null ? "" : message;
        }
    }

    // ---------------------------------------------------------------- 微信扫码

    public static LoginSession create() throws Exception {
        String state = "claudemusic-" + System.currentTimeMillis();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("appid", WX_APP_ID);
        params.put("redirect_uri", WX_REDIRECT);
        params.put("response_type", "code");
        params.put("scope", "snsapi_login");
        params.put("state", state);
        params.put("href",
                "https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css#wechat_redirect");
        String url = WX_QR_CONNECT + "?" + HttpClient.appendQuery("", params).substring(1);

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", DESKTOP_UA);
        headers.put("Referer", "https://y.qq.com/");
        HttpClient.Response response = HttpClient.request(url, "GET", headers, null, 15000);
        if (response.statusCode >= 400) {
            throw new Exception("微信登录页 HTTP " + response.statusCode);
        }
        String uuid = parseUuid(response.body);
        if (uuid.isEmpty()) {
            throw new Exception("微信登录二维码解析失败");
        }
        String key = "type=wx&uuid=" + enc(uuid) + "&state=" + enc(state);
        String imageUrl = "https://open.weixin.qq.com/connect/qrcode/" + uuid;
        return new LoginSession(SOURCE, key, "", imageUrl,
                System.currentTimeMillis() + 5 * 60 * 1000L, null);
    }

    public static LoginResult check(String key) throws Exception {
        Map<String, String> query = parseQuery(key);
        String uuid = query.get("uuid");
        String state = query.get("state");
        if (uuid == null || uuid.isEmpty()) {
            throw new Exception("微信登录 key 缺少 uuid");
        }
        if (state == null) {
            state = "STATE";
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", DESKTOP_UA);
        headers.put("Referer", WX_QR_CONNECT);
        String url = WX_QR_CHECK + "?uuid=" + enc(uuid) + "&_=" + System.currentTimeMillis();
        HttpClient.Response response = HttpClient.request(url, "GET", headers, null, 12000);
        if (response.statusCode >= 400) {
            throw new Exception("微信扫码状态 HTTP " + response.statusCode);
        }
        String body = response.body == null ? "" : response.body;
        String code = match(body, "wx_errcode\\s*=\\s*'?([0-9]+)'?");
        String wxCode = match(body, "wx_code\\s*=\\s*[\"']([^\"']*)[\"']");

        LoginResult.Status status = mapStatus(code);
        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("code", code);
        extra.put("state", state);
        if (status != LoginResult.Status.SUCCESS) {
            return new LoginResult(SOURCE, key, status, message(code, body), "", null, extra);
        }
        if (wxCode.isEmpty()) {
            return new LoginResult(SOURCE, key, LoginResult.Status.FAILED,
                    "微信授权 code 为空", "", null, extra);
        }
        return exchangeWxCode(wxCode, key, extra);
    }

    /** 用微信网页授权拿到的 code 换取登录态。 */
    private static LoginResult exchangeWxCode(String wxCode, String key,
                                              Map<String, String> extra) throws Exception {
        if (wxCode == null || wxCode.trim().isEmpty()) {
            throw new Exception("微信授权 code 为空");
        }
        JSONObject payload = new JSONObject();
        JSONObject comm = new JSONObject();
        comm.put("tmeAppID", "qqmusic");
        comm.put("tmeLoginType", "1");
        comm.put("g_tk", 5381);
        comm.put("platform", "yqq");
        comm.put("ct", 24);
        comm.put("cv", 0);
        JSONObject req = new JSONObject();
        req.put("module", "music.login.LoginServer");
        req.put("method", "Login");
        JSONObject param = new JSONObject();
        param.put("strAppid", WX_APP_ID);
        param.put("code", wxCode.trim());
        req.put("param", param);
        payload.put("comm", comm);
        payload.put("req", req);

        Map<String, String> loginHeaders = new LinkedHashMap<>();
        loginHeaders.put("User-Agent", DESKTOP_UA);
        loginHeaders.put("Referer", WX_REDIRECT);
        loginHeaders.put("Origin", "https://y.qq.com");
        loginHeaders.put("Accept", "*/*");
        loginHeaders.put("Cookie", "login_type=2");
        HttpClient.Response response = HttpClient.request(MUSIC_API, "POST", loginHeaders,
                payload.toString(), 15000, "application/x-www-form-urlencoded");
        if (response.statusCode >= 400) {
            throw new Exception("QQ 音乐登录 HTTP " + response.statusCode);
        }
        return resultFromResponse(asObject(HttpClient.parseJson(response.body)), "req", key,
                response, extra, "QQ 音乐登录失败");
    }

    // ---------------------------------------------------------------- QQ 网页授权

    /** QQ 互联授权页地址，放进 WebView 让用户直接登录 QQ。 */
    public static String qqWebAuthUrl() {
        String redirect = "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl="
                + enc("https://y.qq.com/");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("response_type", "code");
        params.put("client_id", QQ_APP_ID);
        params.put("redirect_uri", redirect);
        params.put("state", "state");
        params.put("display", "pc");
        params.put("scope", "get_user_info,get_app_friends");
        return QQ_AUTH + "?" + HttpClient.appendQuery("", params).substring(1);
    }

    /** 用 QQ 网页授权回调里的 code 换取登录态。 */
    public static LoginResult qqWebLogin(String code) throws Exception {
        String authCode = code == null ? "" : code.trim();
        if (authCode.isEmpty()) {
            throw new Exception("QQ 授权 code 为空");
        }
        JSONObject payload = new JSONObject();
        JSONObject comm = new JSONObject();
        comm.put("g_tk", 5381);
        comm.put("platform", "yqq");
        comm.put("ct", 24);
        comm.put("cv", 0);
        JSONObject req = new JSONObject();
        req.put("module", "QQConnectLogin.LoginServer");
        req.put("method", "QQLogin");
        JSONObject param = new JSONObject();
        param.put("code", authCode);
        req.put("param", param);
        payload.put("comm", comm);
        payload.put("req", req);

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", DESKTOP_UA);
        headers.put("Referer", "https://y.qq.com/portal/wx_redirect.html");
        headers.put("Origin", "https://y.qq.com");
        headers.put("Accept", "*/*");
        headers.put("Cookie", "login_type=1");
        HttpClient.Response response = HttpClient.request(MUSIC_API, "POST", headers,
                payload.toString(), 15000, "application/x-www-form-urlencoded");
        if (response.statusCode >= 400) {
            throw new Exception("QQ 音乐登录 HTTP " + response.statusCode);
        }
        return resultFromResponse(asObject(HttpClient.parseJson(response.body)), "req", "",
                response, new LinkedHashMap<String, String>(), "QQ 音乐登录失败");
    }

    /** 微信网页授权回调里的 code 换取登录态（QQ/微信网页登录兜底用）。 */
    public static LoginResult wechatWebLogin(String code) throws Exception {
        return exchangeWxCode(code, "", new LinkedHashMap<String, String>());
    }

    /** 兜底：网页已经自己完成登录时，直接从 WebView 的 Cookie 还原登录态。 */
    public static LoginResult fromCookie(String cookieHeader) {
        Map<String, String> cookies = CookieUtil.parse(cookieHeader);
        if (cookies.isEmpty()) {
            return null;
        }
        normalizeCookies(cookies);
        if (CookieUtil.get(cookies, "qm_keyst").isEmpty()) {
            return null;
        }
        Map<String, String> extra = new LinkedHashMap<>();
        String uin = firstNonEmpty(CookieUtil.get(cookies, "uin"),
                CookieUtil.get(cookies, "musicid"));
        if (!uin.isEmpty()) {
            extra.put("userid", uin);
        }
        return new LoginResult(SOURCE, "", LoginResult.Status.SUCCESS, "登录成功",
                CookieUtil.join(cookies), cookies, extra);
    }

    // ---------------------------------------------------------------- 手机号验证码

    /** 发送短信验证码。返回 captcha 时 securityUrl 是安全验证地址。 */
    public static PhoneCodeResult sendPhoneAuthCode(String phone) throws Exception {
        String phoneNo = normalizePhone(phone);
        if (phoneNo.isEmpty()) {
            return new PhoneCodeResult(false, false, "", "请输入正确的手机号");
        }
        JSONObject payload = new JSONObject();
        JSONObject comm = phoneComm();
        comm.put("tmeLoginMethod", 3);
        payload.put("comm", comm);
        payload.put("req_0", phoneRequest("SendPhoneAuthCode", phoneParam(phoneNo, null)));

        HttpClient.Response response = HttpClient.request(MUSIC_API, "POST", phoneHeaders(),
                payload.toString(), 15000, "application/json");
        if (response.statusCode >= 400) {
            throw new Exception("发送验证码 HTTP " + response.statusCode);
        }
        JSONObject root = asObject(HttpClient.parseJson(response.body));
        JSONObject item = root == null ? null : root.optJSONObject("req_0");
        if (item == null) {
            throw new Exception("验证码接口响应解析失败");
        }
        int code = item.optInt("code", -1);
        JSONObject data = item.optJSONObject("data");
        if (code == 0) {
            return new PhoneCodeResult(true, false, "", "验证码已发送");
        }
        if (code == 20276) {
            String url = data == null ? "" : data.optString("securityURL", "");
            return new PhoneCodeResult(false, true, url, "需要完成安全验证");
        }
        if (code == 100001) {
            return new PhoneCodeResult(false, false, "", "操作过于频繁，请稍后再试");
        }
        if (code == 1000 || code == 104400 || code == 104401) {
            return new PhoneCodeResult(false, false, "", "手机号格式不正确或暂不可用");
        }
        return new PhoneCodeResult(false, false, "", phoneMessage(code, data, "验证码发送失败"));
    }

    /** 手机号 + 验证码登录。 */
    public static LoginResult phoneLogin(String phone, String code) throws Exception {
        String phoneNo = normalizePhone(phone);
        if (phoneNo.isEmpty()) {
            return failed("请输入正确的手机号");
        }
        String authCode = code == null ? "" : code.trim();
        if (!authCode.matches("\\d{6}")) {
            return failed("请输入 6 位验证码");
        }
        JSONObject payload = new JSONObject();
        JSONObject comm = phoneComm();
        comm.put("tmeLoginMethod", 3);
        comm.put("tmeLoginType", 0);
        payload.put("comm", comm);
        payload.put("req_0", phoneRequest("Login", phoneParam(phoneNo, authCode)));

        HttpClient.Response response = HttpClient.request(MUSIC_API, "POST", phoneHeaders(),
                payload.toString(), 15000, "application/json");
        if (response.statusCode >= 400) {
            throw new Exception("登录 HTTP " + response.statusCode);
        }
        JSONObject root = asObject(HttpClient.parseJson(response.body));
        JSONObject item = root == null ? null : root.optJSONObject("req_0");
        if (item == null) {
            throw new Exception("登录响应解析失败");
        }
        int codeValue = item.optInt("code", -1);
        if (codeValue != 0) {
            return failed(phoneMessage(codeValue, item.optJSONObject("data"), "登录失败"));
        }
        return resultFromResponse(root, "req_0", "", response,
                new LinkedHashMap<String, String>(), "登录失败");
    }

    private static LoginResult failed(String message) {
        return new LoginResult(SOURCE, "", LoginResult.Status.FAILED,
                message == null ? "" : message, "", null, null);
    }

    private static JSONObject phoneRequest(String method, JSONObject param) throws Exception {
        JSONObject req = new JSONObject();
        req.put("module", "music.login.LoginServer");
        req.put("method", method);
        req.put("param", param);
        return req;
    }

    private static JSONObject phoneParam(String phoneNo, String code) throws Exception {
        JSONObject param = new JSONObject();
        if (code == null) {
            param.put("tmeAppid", "qqmusic");
            param.put("areaCode", "86");
            param.put("phoneNo", phoneNo);
        } else {
            param.put("code", code);
            param.put("loginMode", 1);
            param.put("phoneNo", phoneNo);
        }
        return param;
    }

    /** Android 客户端的公共参数；登录接口不校验签名，参数保持与官方 App 一致即可。 */
    private static JSONObject phoneComm() throws Exception {
        JSONObject comm = new JSONObject();
        comm.put("ct", ANDROID_CT);
        comm.put("cv", ANDROID_CV);
        comm.put("v", ANDROID_CV);
        comm.put("chid", "10003505");
        comm.put("tmeAppID", "qqmusic");
        comm.put("QIMEI36", "");
        String id = deviceId();
        comm.put("OpenUDID", id);
        comm.put("udid", id);
        comm.put("OpenUDID2", id);
        comm.put("aid", id);
        comm.put("os_ver", Build.VERSION.RELEASE == null ? "13" : Build.VERSION.RELEASE);
        comm.put("phonetype",
                Build.MODEL == null || Build.MODEL.isEmpty() ? "Android" : Build.MODEL);
        comm.put("uid", "");
        comm.put("sid", "");
        return comm;
    }

    private static Map<String, String> phoneHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", PHONE_UA);
        headers.put("Accept", "*/*");
        headers.put("Referer", "https://y.qq.com/");
        return headers;
    }

    private static String deviceId() {
        String id = sDeviceId;
        if (id == null) {
            id = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            sDeviceId = id;
        }
        return id;
    }

    private static String normalizePhone(String phone) {
        if (phone == null) {
            return "";
        }
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.length() < 5 || digits.length() > 15) {
            return "";
        }
        return digits;
    }

    private static String phoneMessage(int code, JSONObject data, String fallback) {
        switch (code) {
            case 20271:
                return "验证码错误";
            case 20276:
                return "需要完成安全验证";
            case 100001:
                return "操作过于频繁，请稍后再试";
            case 20279:
                return "登录设备数量已达上限，请先在 QQ 音乐中清理设备";
            case 20277:
            case 20278:
                return "账号受限，暂时无法登录";
            case 20450:
                return "账号已被封禁";
            case 104604:
                return "操作过于频繁，请稍后再试";
            case 1000:
            case 104400:
            case 104401:
                return "登录已失效，请重新获取验证码";
            case 20261:
                return "手机号或验证码格式错误";
            case 20272:
                return "账号绑定异常";
            case 20274:
                return "账号绑定缺失";
            default:
                String msg = data == null ? "" : firstNonEmpty(
                        data.optString("errMsg", ""),
                        data.optString("errTip", ""),
                        data.optString("errTip2", ""));
                if (!msg.isEmpty()) {
                    return msg;
                }
                return code > 0 ? fallback + "（" + code + "）" : fallback;
        }
    }

    /** 统一解析 Login 接口返回，并合并响应 Cookie 与 data 里的凭证字段。 */
    private static LoginResult resultFromResponse(JSONObject root, String itemKey, String key,
                                                  HttpClient.Response response,
                                                  Map<String, String> extra, String fallback) {
        Map<String, String> fields = extra == null
                ? new LinkedHashMap<String, String>() : extra;
        JSONObject item = root == null ? null : root.optJSONObject(itemKey);
        int rootCode = root == null ? -1 : root.optInt("code", -1);
        int itemCode = item == null ? -1 : item.optInt("code", -1);
        if (item == null || rootCode != 0 || itemCode != 0) {
            String msg = item == null ? "" : firstNonEmpty(
                    item.optString("message", ""), item.optString("msg", ""));
            return new LoginResult(SOURCE, key, LoginResult.Status.FAILED,
                    msg.isEmpty() ? fallback : msg, "", null, fields);
        }

        Map<String, String> cookies = CookieUtil.fromSetCookie(
                response == null ? null : response.setCookies());
        JSONObject data = item.optJSONObject("data");
        mergeLoginData(cookies, data);
        normalizeCookies(cookies);
        String cookie = CookieUtil.join(cookies);
        if (CookieUtil.get(cookies, "qm_keyst").isEmpty()) {
            return new LoginResult(SOURCE, key, LoginResult.Status.FAILED,
                    "登录成功但未拿到 qm_keyst", cookie, cookies, fields);
        }
        String uin = firstNumeric(CookieUtil.get(cookies, "uin"),
                CookieUtil.get(cookies, "musicid"));
        if (!uin.isEmpty()) {
            fields.put("userid", uin);
        }
        String nickname = data == null ? "" : firstNonEmpty(
                data.optString("nickname", ""),
                data.optString("nick", ""),
                data.optString("name", ""));
        String avatar = data == null ? "" : firstNonEmpty(
                data.optString("figureurl", ""),
                data.optString("avatar", ""),
                data.optString("headimg", ""),
                data.optString("logo", ""));
        if (!nickname.isEmpty()) {
            fields.put("nickname", nickname);
        }
        if (!avatar.isEmpty()) {
            fields.put("avatar", avatar);
        }
        return new LoginResult(SOURCE, key, LoginResult.Status.SUCCESS,
                "登录成功", cookie, cookies, fields);
    }

    public static UserProfile fetchProfile(LoginResult result) {
        UserProfile profile = new UserProfile();
        profile.source = SOURCE;
        if (result == null) {
            return profile;
        }

        Map<String, String> cookies = new LinkedHashMap<>(result.cookies);
        if (cookies.isEmpty()) {
            cookies.putAll(CookieUtil.parse(result.cookie));
        }
        normalizeCookies(cookies);

        profile.userId = firstNumeric(
                result.extra.get("userid"),
                CookieUtil.get(cookies, "uin"),
                CookieUtil.get(cookies, "wxuin"),
                CookieUtil.get(cookies, "musicid"));
        profile.nickname = firstNonEmpty(result.extra.get("nickname"));
        profile.avatarUrl = normalizeImageUrl(firstNonEmpty(result.extra.get("avatar")));
        profile.signature = "";
        profile.vip = false;

        String cookie = firstNonEmpty(result.cookie, CookieUtil.join(cookies));
        String uin = firstNumeric(
                CookieUtil.get(cookies, "wxuin"),
                CookieUtil.get(cookies, "uin"),
                CookieUtil.get(cookies, "musicid"),
                CookieUtil.get(cookies, "p_uin"),
                CookieUtil.get(cookies, "ptui_loginuin"),
                CookieUtil.get(cookies, "luin"),
                profile.userId);
        if (cookie.isEmpty()) {
            return profile;
        }
        try {
            JSONObject creator = fetchProfileCreator(cookie, uin);
            if (creator != null) {
                fillProfile(profile, creator);
            }
        } catch (Exception e) {
            Log.w(TAG, "QQ 音乐资料获取失败: " + e.getMessage());
        }
        return profile;
    }

    /** 用已保存的 Cookie 刷新资料，供「我的」页补全历史账号头像。 */
    public static UserProfile fetchProfile(String cookie, String userId) {
        Map<String, String> extra = new LinkedHashMap<>();
        String id = userId == null ? "" : userId.trim();
        if (!id.isEmpty()) {
            extra.put("userid", id);
        }
        LoginResult result = new LoginResult(SOURCE, "", LoginResult.Status.SUCCESS,
                "", cookie, CookieUtil.parse(cookie), extra);
        return fetchProfile(result);
    }

    /** 请求 QQ 音乐个人主页接口，成功时返回 creator 节点。 */
    private static JSONObject fetchProfileCreator(String cookie, String uin) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("format", "json");
        params.put("cid", "205360838");
        if (uin != null && !uin.isEmpty()) {
            params.put("userid", uin);
        }
        params.put("reqfrom", "1");
        params.put("from", "0");
        params.put("ct", "20");
        params.put("cv", "0");

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", DESKTOP_UA);
        headers.put("Referer", "https://y.qq.com/portal/profile.html");
        headers.put("Cookie", cookie);

        HttpClient.Response response = HttpClient.request(
                HttpClient.appendQuery(PROFILE_API, params), "GET", headers, null, 10000);
        if (response.statusCode >= 400) {
            return null;
        }
        JSONObject root = asObject(HttpClient.parseJson(response.body));
        if (root == null) {
            return null;
        }
        int code = root.optInt("code", -1);
        if (code != 0) {
            Log.w(TAG, "QQ 音乐资料接口 code=" + code);
            return null;
        }
        JSONObject data = root.optJSONObject("data");
        if (data == null) {
            return null;
        }
        JSONObject creator = firstObject(data, "creator", "userInfo", "userinfo", "user", "profile");
        return creator == null ? data : creator;
    }

    private static void fillProfile(UserProfile profile, JSONObject creator) {
        String nickname = firstNonEmpty(
                creator.optString("nick", ""),
                creator.optString("nickname", ""),
                creator.optString("name", ""));
        String avatar = firstNonEmpty(
                creator.optString("headpic", ""),
                creator.optString("headPic", ""),
                creator.optString("head_pic", ""),
                creator.optString("avatar", ""),
                creator.optString("avatarUrl", ""),
                creator.optString("figureurl", ""),
                creator.optString("headimg", ""),
                creator.optString("logo", ""),
                creator.optString("pic", ""));
        String userId = firstNumeric(
                creator.optString("uin", ""),
                creator.optString("hostuin", ""),
                creator.optString("uin_web", ""),
                creator.optString("musicid", ""));
        String signature = firstNonEmpty(
                creator.optString("signature", ""),
                creator.optString("desc", ""));
        if (!nickname.isEmpty()) {
            profile.nickname = nickname;
        }
        if (!avatar.isEmpty()) {
            profile.avatarUrl = normalizeImageUrl(avatar);
        }
        if (!userId.isEmpty()) {
            profile.userId = userId;
        }
        if (!signature.isEmpty()) {
            profile.signature = signature;
        }
        int vip = creator.optInt("isVip", 0);
        if (vip == 0) {
            vip = creator.optInt("vipType", 0);
        }
        profile.vip = vip > 0;
    }

    private static JSONObject firstObject(JSONObject parent, String... keys) {
        if (parent == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            JSONObject value = parent.optJSONObject(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    /** 部分头像地址是协议相对或 http，统一成可以直接加载的 https 地址。 */
    private static String normalizeImageUrl(String url) {
        String value = url == null ? "" : url.trim();
        if (value.startsWith("//")) {
            return "https:" + value;
        }
        if (value.startsWith("http://")) {
            return "https://" + value.substring("http://".length());
        }
        return value;
    }

    /** 只接受纯数字或 QQ 早期的 {@code o123456} 形式，避免从加密串里误取数字。 */
    private static String firstNumeric(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value == null) {
                continue;
            }
            String text = value.trim();
            if (text.matches("\\d+") && !"0".equals(text)) {
                return text;
            }
            if (text.length() > 1 && text.charAt(0) == 'o'
                    && text.substring(1).matches("\\d+")) {
                return text.substring(1);
            }
        }
        return "";
    }

    private static void mergeLoginData(Map<String, String> cookies, JSONObject data) {
        if (data == null) {
            return;
        }
        String musicId = firstNonEmpty(data.optString("musicid", ""),
                data.optString("musicId", ""), data.optString("userid", ""));
        if (!musicId.isEmpty()) {
            cookies.put("musicid", musicId);
        }
        String musicKey = firstNonEmpty(data.optString("musickey", ""),
                data.optString("music_key", ""), data.optString("qqmusic_key", ""));
        if (!musicKey.isEmpty()) {
            cookies.put("musickey", musicKey);
            cookies.put("qqmusic_key", musicKey);
            cookies.put("qm_keyst", musicKey);
        }
        String refreshKey = firstNonEmpty(data.optString("refresh_key", ""),
                data.optString("refreshKey", ""));
        if (!refreshKey.isEmpty()) {
            cookies.put("refresh_key", refreshKey);
        }
        String openId = firstNonEmpty(data.optString("openid", ""),
                data.optString("wxopenid", ""));
        if (!openId.isEmpty()) {
            cookies.put("openid", openId);
            cookies.put("wxopenid", openId);
        }
        String unionId = firstNonEmpty(data.optString("unionid", ""),
                data.optString("wxunionid", ""));
        if (!unionId.isEmpty()) {
            cookies.put("unionid", unionId);
            cookies.put("wxunionid", unionId);
        }
        String encryptUin = firstNonEmpty(data.optString("encryptUin", ""),
                data.optString("encrypt_uin", ""));
        if (!encryptUin.isEmpty()) {
            cookies.put("encrypt_uin", encryptUin);
        }
    }

    private static void normalizeCookies(Map<String, String> cookies) {
        if (CookieUtil.get(cookies, "uin").isEmpty()) {
            String uin = firstNonEmpty(cookies.get("ptui_loginuin"), cookies.get("luin"),
                    cookies.get("pt2gguin"), cookies.get("p_uin"), cookies.get("musicid"),
                    cookies.get("wxuin"));
            if (!uin.isEmpty()) {
                cookies.put("uin", uin);
            }
        }
        if (CookieUtil.get(cookies, "qm_keyst").isEmpty()) {
            String key = firstNonEmpty(cookies.get("qqmusic_key"), cookies.get("musickey"),
                    cookies.get("music_key"), cookies.get("p_skey"));
            if (!key.isEmpty()) {
                cookies.put("qm_keyst", key);
                cookies.put("qqmusic_key", key);
            }
        }
    }

    private static LoginResult.Status mapStatus(String code) {
        switch (code == null ? "" : code) {
            case "405":
                return LoginResult.Status.SUCCESS;
            case "402":
                return LoginResult.Status.EXPIRED;
            case "404":
                return LoginResult.Status.SCANNED;
            case "408":
                return LoginResult.Status.WAITING;
            default:
                return LoginResult.Status.FAILED;
        }
    }

    private static String message(String code, String raw) {
        switch (code == null ? "" : code) {
            case "405":
                return "登录成功";
            case "402":
                return "二维码已过期";
            case "404":
                return "已扫码，请在微信中确认";
            case "408":
                return "等待扫码";
            default:
                return raw == null ? "微信登录失败" : raw.trim();
        }
    }

    private static String parseUuid(String html) {
        if (html == null) {
            return "";
        }
        String[] patterns = {
                "connect/l/qrconnect\\?uuid=([A-Za-z0-9_-]+)",
                "window\\.QRLogin\\.uuid\\s*=\\s*\"([^\"]+)\"",
                "/connect/qrcode/([A-Za-z0-9_-]+)"
        };
        for (String pattern : patterns) {
            String value = match(html, pattern);
            if (!value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    private static String match(String text, String pattern) {
        if (text == null) {
            return "";
        }
        Matcher matcher = Pattern.compile(pattern).matcher(text);
        if (matcher.find() && matcher.groupCount() >= 1) {
            String value = matcher.group(1);
            return value == null ? "" : value.trim();
        }
        return "";
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> result = new LinkedHashMap<>();
        if (raw == null) {
            return result;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            try {
                String key = java.net.URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                String value = java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                result.put(key, value);
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    private static JSONObject asObject(Object parsed) {
        return parsed instanceof JSONObject ? (JSONObject) parsed : null;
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

    private static String enc(String value) {
        try {
            return java.net.URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (Exception e) {
            return value == null ? "" : value;
        }
    }
}
