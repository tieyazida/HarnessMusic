package com.tieyazida.claudemusic.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 扫码登录会话，对应音乐库中的 {@code model.QRLoginSession}。
 *
 * <p>{@link #key} 是轮询登录状态用的票据；{@link #url} 是编码进二维码的登录地址。</p>
 */
public final class LoginSession {
    public final String source;
    public final String key;
    public final String url;
    public final String imageUrl;
    public final long expiresAt;
    public final Map<String, String> extra;

    public LoginSession(String source, String key, String url, String imageUrl,
                        long expiresAt, Map<String, String> extra) {
        this.source = source == null ? "" : source;
        this.key = key == null ? "" : key;
        this.url = url == null ? "" : url;
        this.imageUrl = imageUrl == null ? "" : imageUrl;
        this.expiresAt = expiresAt;
        this.extra = extra == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(extra));
    }

    public boolean isExpired() {
        return expiresAt > 0 && System.currentTimeMillis() >= expiresAt;
    }
}
