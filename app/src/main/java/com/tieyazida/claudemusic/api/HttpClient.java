package com.tieyazida.claudemusic.api;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 基于 HttpURLConnection 的轻量 HTTP 客户端，返回解析后的 JSON（或原始字符串）。
 */
public final class HttpClient {
    public static final String MOBILE_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) AppleWebKit/605.1.15 "
                    + "(KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1";

    public static final class Response {
        public final int statusCode;
        public final String body;
        /** 原始响应头，键名大小写不固定，用 {@link #headerValues(String)} 安全读取。 */
        public final Map<String, List<String>> headers;

        Response(int code, String body) {
            this(code, body, Collections.<String, List<String>>emptyMap());
        }

        Response(int code, String body, Map<String, List<String>> headers) {
            this.statusCode = code;
            this.body = body;
            this.headers = headers == null
                    ? Collections.<String, List<String>>emptyMap()
                    : headers;
        }

        public List<String> headerValues(String name) {
            if (name == null) {
                return Collections.emptyList();
            }
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)) {
                    return e.getValue() == null ? Collections.<String>emptyList() : e.getValue();
                }
            }
            return Collections.emptyList();
        }

        public String header(String name) {
            List<String> values = headerValues(name);
            return values.isEmpty() ? "" : (values.get(0) == null ? "" : values.get(0));
        }

        /** 所有 Set-Cookie 头（已按响应顺序展开）。 */
        public List<String> setCookies() {
            return new ArrayList<>(headerValues("Set-Cookie"));
        }
    }

    private HttpClient() {
    }

    public static Response request(String url, String method, Map<String, String> headers,
                                   String body, int timeoutMs) throws IOException {
        return request(url, method, headers, body, timeoutMs, null);
    }

    /**
     * @param contentType POST 体的 Content-Type。传 null 使用 application/json；
     *                    传空串表示不设置 Content-Type（对齐 Go 参考实现的原始 POST）。
     */
    public static Response request(String url, String method, Map<String, String> headers,
                                   String body, int timeoutMs, String contentType)
            throws IOException {
        String currentUrl = url;
        String currentMethod = method;
        String currentBody = body;
        for (int redirect = 0; redirect <= 5; redirect++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(currentUrl).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod(currentMethod);
            // 手动处理重定向，兼容 http/https 跨协议跳转（HttpURLConnection 默认不跟随）
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", MOBILE_UA);
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        conn.setRequestProperty(e.getKey(), e.getValue());
                    }
                }
            }
            if ("POST".equalsIgnoreCase(currentMethod)) {
                conn.setDoOutput(true);
                if (currentBody != null) {
                    String type = contentType == null ? "application/json" : contentType;
                    if (!type.isEmpty()) {
                        conn.setRequestProperty("Content-Type", type);
                    }
                    OutputStream os = conn.getOutputStream();
                    os.write(currentBody.getBytes("UTF-8"));
                    os.flush();
                    os.close();
                }
            }
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    return new Response(code, "");
                }
                currentUrl = resolve(currentUrl, location);
                if (code == 303) {
                    currentMethod = "GET";
                    currentBody = null;
                }
                continue;
            }
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String respBody = is == null ? "" : readAll(is);
            Map<String, List<String>> responseHeaders = conn.getHeaderFields();
            conn.disconnect();
            return new Response(code, respBody, responseHeaders);
        }
        throw new IOException("重定向次数过多: " + currentUrl);
    }

    private static String resolve(String base, String location) throws IOException {
        return new URL(new URL(base), location).toString();
    }

    private static String readAll(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toString("UTF-8");
    }

    public static Object getJson(String url, Map<String, String> params, int timeoutMs) throws IOException {
        String full = appendQuery(url, params);
        Response r = request(full, "GET", null, null, timeoutMs);
        if (r.statusCode >= 400) {
            throw new IOException("HTTP " + r.statusCode);
        }
        return parseJson(r.body);
    }

    /**
     * 只读取重定向目标（Location），**不下载响应体**。
     * 用于第三方 302 直链接口（例如 api.baka.plus/meting）—— 若用普通 GET，
     * 会把整个音频文件拉进内存。
     */
    public static String redirectLocation(String url, Map<String, String> headers, int timeoutMs)
            throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent", MOBILE_UA);
        conn.setRequestProperty("Accept", "*/*");
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        try {
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                return conn.getHeaderField("Location");
            }
            // 少数实例不 302，而是直接返回 {"url":"..."}
            if (code == 200) {
                InputStream is = conn.getInputStream();
                String body = readAll(is);
                Object parsed = parseJson(body);
                if (parsed instanceof JSONObject) {
                    String u = ((JSONObject) parsed).optString("url", "");
                    return u.startsWith("http") ? u : "";
                }
            }
            return "";
        } finally {
            conn.disconnect();
        }
    }

    public static Object getJson(String url, Map<String, String> params) throws IOException {
        return getJson(url, params, 2000);
    }

    public static Object postJson(String url, JSONObject body, int timeoutMs) throws IOException {
        Response r = request(url, "POST", null, body == null ? "{}" : body.toString(), timeoutMs);
        if (r.statusCode >= 400) {
            throw new IOException("HTTP " + r.statusCode);
        }
        return parseJson(r.body);
    }

    public static String appendQuery(String url, Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            return url;
        }
        StringBuilder sb = new StringBuilder(url);
        sb.append(url.contains("?") ? "&" : "?");
        boolean first = true;
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getValue() == null) {
                continue;
            }
            if (!first) {
                sb.append("&");
            }
            sb.append(enc(e.getKey())).append("=").append(enc(e.getValue()));
            first = false;
        }
        return sb.toString();
    }

    public static Object parseJson(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        // 部分接口返回带 UTF-8 BOM，需要去掉，否则无法解析为 JSON
        if (!t.isEmpty() && t.charAt(0) == '﻿') {
            t = t.substring(1).trim();
        }
        if (t.isEmpty()) {
            return null;
        }
        char c = t.charAt(0);
        try {
            if (c == '{') {
                return new JSONObject(t);
            }
            if (c == '[') {
                return new JSONArray(t);
            }
        } catch (JSONException e) {
            return t;
        }
        return t;
    }

    private static String enc(String v) {
        try {
            return URLEncoder.encode(v, "UTF-8");
        } catch (Exception e) {
            return v;
        }
    }
}
