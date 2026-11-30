package com.tieyazida.claudemusic.api;

import com.tieyazida.claudemusic.model.LoginResult;
import com.tieyazida.claudemusic.model.LoginSession;
import com.tieyazida.claudemusic.model.UserProfile;

/**
 * 扫码登录统一入口。新增平台时在这里分派即可，UI 不依赖具体实现。
 */
public final class LoginManager {
    public static final String NETEASE = NeteaseLoginApi.SOURCE;
    public static final String KUGOU = KugouLoginApi.SOURCE;
    public static final String QQMUSIC = QQMusicLoginApi.SOURCE;
    public static final String[] SOURCES = {NETEASE, QQMUSIC, KUGOU};

    private LoginManager() {
    }

    public static String displayName(String source) {
        if (NETEASE.equals(source)) {
            return "网易云音乐";
        }
        if (KUGOU.equals(source)) {
            return "酷狗音乐";
        }
        if (QQMUSIC.equals(source)) {
            return "QQ音乐";
        }
        return source == null ? "" : source;
    }

    public static String shortName(String source) {
        if (NETEASE.equals(source)) {
            return "网易云";
        }
        if (KUGOU.equals(source)) {
            return "酷狗";
        }
        if (QQMUSIC.equals(source)) {
            return "QQ音乐";
        }
        return source == null ? "" : source;
    }

    public static LoginSession create(String source) throws Exception {
        if (NETEASE.equals(source)) {
            return NeteaseLoginApi.create();
        }
        if (KUGOU.equals(source)) {
            return KugouLoginApi.create();
        }
        if (QQMUSIC.equals(source)) {
            return QQMusicLoginApi.create();
        }
        throw new Exception("暂不支持该平台登录: " + source);
    }

    public static LoginResult check(String source, String key) throws Exception {
        if (NETEASE.equals(source)) {
            return NeteaseLoginApi.check(key);
        }
        if (KUGOU.equals(source)) {
            return KugouLoginApi.check(key);
        }
        if (QQMUSIC.equals(source)) {
            return QQMusicLoginApi.check(key);
        }
        throw new Exception("暂不支持该平台登录: " + source);
    }

    /** 用登录结果补充昵称/头像；失败由调用方兜底，不影响 Cookie 保存。 */
    public static UserProfile fetchProfile(String source, LoginResult result) throws Exception {
        if (result == null) {
            return null;
        }
        if (NETEASE.equals(source)) {
            return NeteaseLoginApi.fetchProfile(result.cookie);
        }
        if (KUGOU.equals(source)) {
            return KugouLoginApi.fetchProfile(result.cookie, result);
        }
        if (QQMUSIC.equals(source)) {
            return QQMusicLoginApi.fetchProfile(result);
        }
        return null;
    }
}
