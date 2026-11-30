package com.tieyazida.claudemusic.player;

import android.content.Context;
import android.content.SharedPreferences;

import com.tieyazida.claudemusic.api.KugouApi;
import com.tieyazida.claudemusic.api.LoginManager;
import com.tieyazida.claudemusic.model.LoginResult;
import com.tieyazida.claudemusic.model.UserProfile;
import com.tieyazida.claudemusic.util.CookieUtil;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 登录账号持久化。按平台保存 Cookie 与基础资料，同时记录最近登录的平台，
 * 供「我的」页展示和后续会员/个人歌单接口读取。
 */
public final class AccountStore {
    private static final String PREFS = "claude_music_account";
    private static final String KEY_ACCOUNTS = "accounts";
    private static final String KEY_CURRENT = "current";

    private static volatile AccountStore instance;

    private final SharedPreferences prefs;

    private AccountStore(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        syncKugouCookie();
    }

    /** 把酷狗登录 Cookie 同步给 KugouApi / 歌单请求，未登录时清空。 */
    private void syncKugouCookie() {
        Account account = get(LoginManager.KUGOU);
        KugouApi.setCookie(account == null ? "" : account.cookie);
    }

    public static AccountStore get(Context context) {
        if (instance == null) {
            synchronized (AccountStore.class) {
                if (instance == null) {
                    instance = new AccountStore(context);
                }
            }
        }
        return instance;
    }

    public static final class Account {
        public String source = "";
        public String cookie = "";
        public String cookiesJson = "";
        public String userId = "";
        public String nickname = "";
        public String avatar = "";
        public String signature = "";
        public boolean vip;
        public long loginAt;

        public String displayName() {
            if (nickname != null && !nickname.trim().isEmpty()) {
                return nickname;
            }
            String label = LoginManager.displayName(source);
            return label.isEmpty() ? "已登录" : label + "用户";
        }

        public String platformName() {
            return LoginManager.displayName(source);
        }

        public Map<String, String> cookieMap() {
            Map<String, String> map = new LinkedHashMap<>();
            if (cookiesJson != null && !cookiesJson.isEmpty()) {
                try {
                    JSONObject obj = new JSONObject(cookiesJson);
                    Iterator<String> keys = obj.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        String value = obj.optString(key, "");
                        if (!key.trim().isEmpty()) {
                            map.put(key, value);
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            if (map.isEmpty()) {
                map.putAll(CookieUtil.parse(cookie));
            }
            return map;
        }

        JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("source", source);
                obj.put("cookie", cookie);
                obj.put("cookies", cookiesJson);
                obj.put("userId", userId);
                obj.put("nickname", nickname);
                obj.put("avatar", avatar);
                obj.put("signature", signature);
                obj.put("vip", vip);
                obj.put("loginAt", loginAt);
            } catch (Exception ignored) {
            }
            return obj;
        }

        static Account fromJson(String source, JSONObject obj) {
            Account account = new Account();
            if (obj == null) {
                account.source = source;
                return account;
            }
            account.source = obj.optString("source", source);
            account.cookie = obj.optString("cookie", "");
            account.cookiesJson = obj.optString("cookies", "");
            account.userId = obj.optString("userId", "");
            account.nickname = obj.optString("nickname", "");
            account.avatar = obj.optString("avatar", "");
            account.signature = obj.optString("signature", "");
            account.vip = obj.optBoolean("vip", false);
            account.loginAt = obj.optLong("loginAt", 0);
            return account;
        }
    }

    /** 保存一次成功登录；profile 为空时按平台生成兜底昵称。 */
    public synchronized Account save(LoginResult result, UserProfile profile) {
        if (result == null || !result.isSuccess()) {
            return null;
        }
        Account account = new Account();
        account.source = result.source;
        account.cookie = result.cookie;
        account.cookiesJson = cookiesToJson(result.cookies);
        account.loginAt = System.currentTimeMillis();
        if (profile != null) {
            account.userId = profile.userId;
            account.nickname = profile.nickname;
            account.avatar = profile.avatarUrl;
            account.signature = profile.signature;
            account.vip = profile.vip;
        }
        if (account.userId == null || account.userId.trim().isEmpty()
                || "0".equals(account.userId.trim())) {
            String extraId = result.extra.get("userid");
            account.userId = extraId == null ? "" : extraId.trim();
            if ("0".equals(account.userId)) {
                account.userId = "";
            }
        }
        if (account.nickname == null || account.nickname.trim().isEmpty()) {
            account.nickname = LoginManager.displayName(account.source) + "用户";
        }
        if (account.avatar == null) {
            account.avatar = "";
        }
        if (account.cookie == null) {
            account.cookie = "";
        }

        Map<String, Account> accounts = readAccounts();
        accounts.put(account.source, account);
        writeAccounts(accounts);
        prefs.edit().putString(KEY_CURRENT, account.source).apply();
        syncKugouCookie();
        return account;
    }

    /** 更新已保存账号的展示资料，不影响 Cookie 与登录时间。 */
    public synchronized Account updateProfile(String source, UserProfile profile) {
        if (source == null || profile == null) {
            return null;
        }
        Map<String, Account> accounts = readAccounts();
        Account account = accounts.get(source);
        if (account == null) {
            return null;
        }
        if (profile.userId != null && !profile.userId.trim().isEmpty()) {
            account.userId = profile.userId.trim();
        }
        if (profile.nickname != null && !profile.nickname.trim().isEmpty()) {
            account.nickname = profile.nickname.trim();
        }
        if (profile.avatarUrl != null && !profile.avatarUrl.trim().isEmpty()) {
            account.avatar = profile.avatarUrl.trim();
        }
        if (profile.signature != null && !profile.signature.trim().isEmpty()) {
            account.signature = profile.signature.trim();
        }
        account.vip = profile.vip;
        writeAccounts(accounts);
        return account;
    }

    public synchronized Account current() {
        String source = prefs.getString(KEY_CURRENT, "");
        if (!source.isEmpty()) {
            Account account = readAccounts().get(source);
            if (account != null) {
                return account;
            }
        }
        Map<String, Account> accounts = readAccounts();
        if (accounts.isEmpty()) {
            return null;
        }
        // 当前平台丢失时，任取一个仍登录的账号
        Account any = accounts.values().iterator().next();
        return any;
    }

    public synchronized Account get(String source) {
        if (source == null) {
            return null;
        }
        return readAccounts().get(source);
    }

    public synchronized boolean isLoggedIn(String source) {
        return get(source) != null;
    }

    public synchronized boolean hasAny() {
        return !readAccounts().isEmpty();
    }

    public synchronized List<Account> all() {
        return new ArrayList<>(readAccounts().values());
    }

    /** 读取指定平台的 Cookie 头，未登录返回空串。 */
    public synchronized String cookie(String source) {
        Account account = get(source);
        return account == null ? "" : account.cookie;
    }

    /** 预留：网易云歌单/会员接口需要的 MUSIC_U。 */
    public synchronized String neteaseMusicU() {
        Account account = get(LoginManager.NETEASE);
        if (account == null) {
            return "";
        }
        String musicU = CookieUtil.get(account.cookieMap(), "MUSIC_U");
        return musicU == null ? "" : musicU;
    }

    public synchronized Map<String, String> cookies(String source) {
        Account account = get(source);
        return account == null ? new LinkedHashMap<String, String>() : account.cookieMap();
    }

    public synchronized void logout(String source) {
        if (source == null) {
            return;
        }
        Map<String, Account> accounts = readAccounts();
        accounts.remove(source);
        writeAccounts(accounts);
        String current = prefs.getString(KEY_CURRENT, "");
        if (source.equals(current)) {
            String next = accounts.isEmpty() ? "" : accounts.keySet().iterator().next();
            prefs.edit().putString(KEY_CURRENT, next).apply();
        }
        syncKugouCookie();
    }

    public synchronized void logoutAll() {
        prefs.edit().remove(KEY_ACCOUNTS).remove(KEY_CURRENT).apply();
        KugouApi.setCookie("");
    }

    private Map<String, Account> readAccounts() {
        Map<String, Account> accounts = new LinkedHashMap<>();
        String raw = prefs.getString(KEY_ACCOUNTS, null);
        if (raw == null) {
            return accounts;
        }
        try {
            JSONObject root = new JSONObject(raw);
            Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String source = keys.next();
                Account account = Account.fromJson(source, root.optJSONObject(source));
                if (account != null && account.cookie != null && !account.cookie.isEmpty()) {
                    accounts.put(source, account);
                }
            }
        } catch (Exception ignored) {
        }
        return accounts;
    }

    private void writeAccounts(Map<String, Account> accounts) {
        JSONObject root = new JSONObject();
        for (Map.Entry<String, Account> e : accounts.entrySet()) {
            try {
                root.put(e.getKey(), e.getValue().toJson());
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY_ACCOUNTS, root.toString()).apply();
    }

    private static String cookiesToJson(Map<String, String> cookies) {
        JSONObject obj = new JSONObject();
        if (cookies != null) {
            for (Map.Entry<String, String> e : cookies.entrySet()) {
                if (e.getKey() == null || e.getKey().trim().isEmpty()) {
                    continue;
                }
                try {
                    obj.put(e.getKey().trim(), e.getValue() == null ? "" : e.getValue());
                } catch (Exception ignored) {
                }
            }
        }
        return obj.toString();
    }
}
