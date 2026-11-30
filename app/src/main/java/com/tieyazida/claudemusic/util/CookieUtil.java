package com.tieyazida.claudemusic.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Cookie 字符串与 Set-Cookie 响应头的小工具。
 */
public final class CookieUtil {
    private CookieUtil() {
    }

    /** 从 {@code Set-Cookie} 响应头列表中提取 name=value（忽略 Path/Expires 等属性）。 */
    public static Map<String, String> fromSetCookie(List<String> headers) {
        Map<String, String> cookies = new LinkedHashMap<>();
        if (headers == null) {
            return cookies;
        }
        for (String header : headers) {
            if (header == null) {
                continue;
            }
            String pair = header;
            int semicolon = pair.indexOf(';');
            if (semicolon >= 0) {
                pair = pair.substring(0, semicolon);
            }
            putPair(cookies, pair);
        }
        return cookies;
    }

    /** 解析请求头形式的 Cookie 字符串（{@code a=1; b=2}）。 */
    public static Map<String, String> parse(String cookieHeader) {
        Map<String, String> cookies = new LinkedHashMap<>();
        if (cookieHeader == null) {
            return cookies;
        }
        for (String part : cookieHeader.split(";")) {
            putPair(cookies, part);
        }
        return cookies;
    }

    private static void putPair(Map<String, String> cookies, String pair) {
        if (pair == null) {
            return;
        }
        String text = pair.trim();
        int eq = text.indexOf('=');
        if (eq <= 0) {
            return;
        }
        String name = text.substring(0, eq).trim();
        String value = text.substring(eq + 1).trim();
        if (!name.isEmpty()) {
            cookies.put(name, value);
        }
    }

    /** 按名称排序拼接，保持与参考实现的 Cookie 输出一致。 */
    public static String join(Map<String, String> cookies) {
        if (cookies == null || cookies.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> e : new TreeMap<>(cookies).entrySet()) {
            if (e.getKey() != null && !e.getKey().trim().isEmpty()) {
                parts.add(e.getKey().trim() + "=" + (e.getValue() == null ? "" : e.getValue()));
            }
        }
        return joinParts(parts);
    }

    private static String joinParts(List<String> parts) {
        if (parts.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                sb.append("; ");
            }
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    public static String get(Map<String, String> cookies, String name) {
        if (cookies == null || name == null) {
            return "";
        }
        String value = cookies.get(name);
        return value == null ? "" : value;
    }

    public static Map<String, String> emptyIfNull(Map<String, String> cookies) {
        return cookies == null ? Collections.<String, String>emptyMap() : cookies;
    }
}
