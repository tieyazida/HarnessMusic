package com.tieyazida.claudemusic.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 扫码登录轮询结果，对应音乐库中的 {@code model.QRLoginResult}。
 */
public final class LoginResult {
    public enum Status {
        WAITING,
        SCANNED,
        SUCCESS,
        EXPIRED,
        FAILED
    }

    public final String source;
    public final String key;
    public final Status status;
    public final String message;
    public final String cookie;
    public final Map<String, String> cookies;
    public final Map<String, String> extra;
    public final long checkedAt;

    public LoginResult(String source, String key, Status status, String message,
                       String cookie, Map<String, String> cookies, Map<String, String> extra) {
        this.source = source == null ? "" : source;
        this.key = key == null ? "" : key;
        this.status = status == null ? Status.FAILED : status;
        this.message = message == null ? "" : message;
        this.cookie = cookie == null ? "" : cookie;
        this.cookies = cookies == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(cookies));
        this.extra = extra == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(extra));
        this.checkedAt = System.currentTimeMillis();
    }

    public boolean isSuccess() {
        return status == Status.SUCCESS;
    }

    public boolean isTerminal() {
        return status == Status.SUCCESS || status == Status.EXPIRED || status == Status.FAILED;
    }
}
