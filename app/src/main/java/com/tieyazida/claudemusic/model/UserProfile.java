package com.tieyazida.claudemusic.model;

/**
 * 登录账号资料。各平台能拿到的字段不同，缺失时保留空串。
 */
public final class UserProfile {
    public String source = "";
    public String userId = "";
    public String nickname = "";
    public String avatarUrl = "";
    public String signature = "";
    public boolean vip;

    public UserProfile() {
    }

    public UserProfile(String source, String userId, String nickname,
                       String avatarUrl, String signature, boolean vip) {
        this.source = source == null ? "" : source;
        this.userId = userId == null ? "" : userId;
        this.nickname = nickname == null ? "" : nickname;
        this.avatarUrl = avatarUrl == null ? "" : avatarUrl;
        this.signature = signature == null ? "" : signature;
        this.vip = vip;
    }
}
