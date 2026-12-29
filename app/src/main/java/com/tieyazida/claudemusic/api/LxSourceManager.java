package com.tieyazida.claudemusic.api;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import com.tieyazida.claudemusic.model.Song;
import com.whl.quickjs.android.QuickJSLoader;
import com.whl.quickjs.wrapper.JSObject;
import com.whl.quickjs.wrapper.QuickJSContext;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * LX Music 自定义音源（userApi 脚本）运行时。
 * 用 QuickJS 在脚本自己的线程里执行用户导入的 JS 脚本，脚本通过 lx.request 经 Java 完成 HTTP。
 * 脚本环境与 LX Music 的 QuickJS 接入方式一致（assets/script/user-api-preload.js 从 LX 源码复制）。
 */
public final class LxSourceManager {
    private static final String TAG = "LxSourceManager";
    private static final String PREFS = "lx_sources";
    private static final String KEY_SCRIPTS = "scripts";
    private static final String KEY_ENABLED = "enabled";
    private static boolean libraryLoaded = false;
    private static volatile LxSourceManager instance;
    private static volatile Context appContext;

    private final Context app;
    private final SharedPreferences prefs;

    /** 脚本运行时（按脚本 id）。 */
    private final Map<String, ScriptRuntime> runtimes = new ConcurrentHashMap<>();

    private static final class ScriptRuntime {
        final JSONObject meta;
        final String id;
        QuickJSContext ctx;
        final CountDownLatch initLatch = new CountDownLatch(1);
        volatile boolean inited = false;
        volatile String initError = null;
        volatile boolean destroyed = false;
        final JSONObject sources = new JSONObject();
        final Object jsLock = new Object();
        /** 等待 JS 回调的 native 请求（requestKey -> PendingResult）。 */
        final Map<String, PendingResult> pendingRequests = new ConcurrentHashMap<>();

        ScriptRuntime(JSONObject meta) {
            this.meta = meta;
            this.id = meta.optString("id");
        }
    }

    private static final class PendingResult {
        final CountDownLatch latch = new CountDownLatch(1);
        volatile JSONObject result;
    }

    private LxSourceManager(Context context) {
        this.app = context.getApplicationContext();
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        appContext = this.app;
    }

    public static LxSourceManager get(Context context) {
        if (context != null) appContext = context.getApplicationContext();
        LxSourceManager local = instance;
        if (local == null) {
            synchronized (LxSourceManager.class) {
                local = instance;
                if (local == null) {
                    local = new LxSourceManager(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    /** 供音乐引擎在不持有 Context 的情况下获取当前应用上下文（可能为 null）。 */
    public static Context peekContext() {
        return appContext;
    }

    /** 在后台线程预加载脚本（应用启动时调用，避免首次播放时卡顿）。 */
    public static void warmUp(Context context) {
        final Context appCtx = context.getApplicationContext();
        new Thread(() -> {
            try {
                LxSourceManager m = get(appCtx);
                if (!m.isEnabled()) return;
                for (JSONObject meta : m.getScripts()) {
                    if (meta == null || !meta.optBoolean("enabled", true)) continue;
                    try {
                        ScriptRuntime rt = m.ensureRuntime(meta);
                        if (rt != null) m.awaitInit(rt);
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "warmUp failed: " + t.getMessage());
            }
        }, "lx-warmup").start();
    }

    private static synchronized void ensureLibrary() {
        if (libraryLoaded) return;
        try {
            QuickJSLoader.init();
        } catch (Throwable t) {
            Log.w(TAG, "QuickJSLoader.init failed: " + t.getMessage());
        }
        libraryLoaded = true;
    }

    // ================= 脚本存储 =================

    public boolean isEnabled() {
        return prefs.getBoolean(KEY_ENABLED, true);
    }

    public void setEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (!enabled) {
            for (String id : new ArrayList<>(runtimes.keySet())) destroyRuntime(id);
        }
    }

    public List<JSONObject> getScripts() {
        List<JSONObject> list = new ArrayList<>();
        String raw = prefs.getString(KEY_SCRIPTS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(o);
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private void saveScripts(List<JSONObject> list) {
        JSONArray arr = new JSONArray();
        for (JSONObject o : list) arr.put(o);
        prefs.edit().putString(KEY_SCRIPTS, arr.toString()).apply();
    }

    /** 导入脚本：解析 @name/@version 等注释，保存到本地。返回 id。 */
    public String addScript(String name, String script) {
        if (script == null || script.trim().isEmpty()) return null;
        List<JSONObject> list = getScripts();
        try {
            String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            String parsedName = parseHeader(script, "name");
            if (name != null && !name.trim().isEmpty()) parsedName = name.trim();
            JSONObject meta = new JSONObject();
            meta.put("id", id);
            meta.put("name", parsedName.isEmpty() ? "自定义音源" : parsedName);
            meta.put("version", parseHeader(script, "version"));
            meta.put("author", parseHeader(script, "author"));
            meta.put("homepage", parseHeader(script, "homepage"));
            meta.put("description", parseHeader(script, "description"));
            meta.put("script", script);
            meta.put("enabled", true);
            list.add(0, meta);
            saveScripts(list);
            return id;
        } catch (Exception e) {
            return null;
        }
    }

    /** 导入或更新（同一 id 已存在则覆盖脚本内容）：用于公开音源池一键导入与刷新。 */
    public String upsertScript(String id, String name, String url, String script) {
        if (script == null || script.trim().isEmpty()) return null;
        if (id == null || id.trim().isEmpty()) id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        List<JSONObject> list = getScripts();
        try {
            JSONObject existing = null;
            for (JSONObject o : list) {
                if (id.equals(o.optString("id"))) { existing = o; break; }
            }
            JSONObject meta;
            if (existing != null) {
                meta = existing;
            } else {
                meta = new JSONObject();
                meta.put("id", id);
                list.add(0, meta);
            }
            String parsedName = parseHeader(script, "name");
            if (name != null && !name.trim().isEmpty()) parsedName = name.trim();
            meta.put("name", parsedName.isEmpty() ? "自定义音源" : parsedName);
            meta.put("version", parseHeader(script, "version"));
            meta.put("author", parseHeader(script, "author"));
            meta.put("homepage", parseHeader(script, "homepage"));
            meta.put("description", parseHeader(script, "description"));
            meta.put("script", script);
            if (url != null) meta.put("url", url);
            meta.put("source", "pool");
            meta.put("updatedAt", System.currentTimeMillis());
            if (existing == null) meta.put("enabled", true);
            saveScripts(list);
            destroyRuntime(id);
            return id;
        } catch (Exception e) {
            return null;
        }
    }

    public void removeScript(String id) {
        List<JSONObject> list = getScripts();
        List<JSONObject> keep = new ArrayList<>();
        for (JSONObject o : list) {
            if (!id.equals(o.optString("id"))) keep.add(o);
        }
        saveScripts(keep);
        destroyRuntime(id);
    }

    public void setScriptEnabled(String id, boolean enabled) {
        List<JSONObject> list = getScripts();
        for (JSONObject o : list) {
            if (id.equals(o.optString("id"))) {
                try {
                    o.put("enabled", enabled);
                } catch (Exception ignored) {
                }
            }
        }
        saveScripts(list);
        if (!enabled) destroyRuntime(id);
    }

    public void destroyRuntime(String id) {
        ScriptRuntime rt = runtimes.remove(id);
        if (rt != null) {
            rt.destroyed = true;
            synchronized (rt.jsLock) {
                try {
                    if (rt.ctx != null) rt.ctx.destroy();
                } catch (Throwable ignored) {
                }
                rt.ctx = null;
            }
        }
    }

    /** 解析脚本头注释里的 @name / @version / @author 等字段。 */
    private static String parseHeader(String script, String field) {
        if (script == null) return "";
        String marker = "@" + field;
        int idx = script.indexOf(marker);
        if (idx < 0) return "";
        int start = idx + marker.length();
        while (start < script.length()
                && (script.charAt(start) == ' ' || script.charAt(start) == '\t' || script.charAt(start) == ':')) {
            start++;
        }
        int end = start;
        while (end < script.length()) {
            char c = script.charAt(end);
            if (c == '\n' || c == '\r') break;
            if (c == '*' && end + 1 < script.length() && script.charAt(end + 1) == '/') break;
            end++;
        }
        String value = script.substring(start, end).trim();
        while (value.endsWith("*") || value.endsWith("/")) {
            value = value.substring(0, value.length() - 1).trim();
        }
        return value;
    }

    // ================= 运行时 =================

    private String readPreload() {
        try {
            InputStream is = app.getAssets().open("script/user-api-preload.js");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private ScriptRuntime ensureRuntime(JSONObject meta) {
        final String id = meta.optString("id");
        if (id.isEmpty()) return null;
        ScriptRuntime existing = runtimes.get(id);
        if (existing != null && !existing.destroyed) return existing;
        synchronized (runtimes) {
            existing = runtimes.get(id);
            if (existing != null && !existing.destroyed) return existing;
            ensureLibrary();
            final String script = meta.optString("script", "");
            final String preload = readPreload();
            if (preload == null) {
                Log.w(TAG, "preload missing");
                return null;
            }
            final ScriptRuntime rt = new ScriptRuntime(meta);
            runtimes.put(id, rt);
            Thread t = new Thread(() -> {
                try {
                    QuickJSContext ctx = QuickJSContext.create();
                    synchronized (rt.jsLock) {
                        rt.ctx = ctx;
                    }
                    ctx.setConsole(new QuickJSContext.Console() {
                        @Override
                        public void log(String msg) {
                            Log.d(TAG, "[js] " + msg);
                        }

                        @Override
                        public void info(String msg) {
                            Log.d(TAG, "[js] " + msg);
                        }

                        @Override
                        public void warn(String msg) {
                            Log.w(TAG, "[js] " + msg);
                        }

                        @Override
                        public void error(String msg) {
                            Log.e(TAG, "[js] " + msg);
                        }
                    });
                    installEnv(rt);
                    synchronized (rt.jsLock) {
                        if (rt.destroyed) return;
                        ctx.evaluate(preload);
                        ctx.getGlobalObject().getJSFunction("lx_setup").call(id,
                                meta.optString("id"), meta.optString("name"), meta.optString("description"),
                                meta.optString("version"), meta.optString("author"),
                                meta.optString("homepage"), script);
                        ctx.evaluate(script);
                    }
                } catch (Throwable e) {
                    Log.e(TAG, "load script failed: " + e.getMessage());
                    rt.initError = e.getMessage();
                    try {
                        callJS(rt, "__run_error__");
                    } catch (Throwable ignored) {
                    }
                } finally {
                    rt.initLatch.countDown();
                }
            }, "lx-js-" + id);
            t.setDaemon(true);
            t.start();
            return rt;
        }
    }

    private void awaitInit(ScriptRuntime rt) {
        try {
            rt.initLatch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
    }

    private void installEnv(final ScriptRuntime rt) {
        JSObject global = rt.ctx.getGlobalObject();
        global.setProperty("__lx_native_call__", (args) -> {
            try {
                if (args == null || args.length < 3) return null;
                String key = String.valueOf(args[0]);
                if (!rt.id.equals(key)) return null;
                onNativeCall(rt, String.valueOf(args[1]), String.valueOf(args[2]));
            } catch (Throwable t) {
                Log.w(TAG, "native call error: " + t.getMessage());
            }
            return null;
        });
        global.setProperty("__lx_native_call__utils_str2b64", (args) -> {
            try {
                return Base64.encodeToString(String.valueOf(args[0]).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            } catch (Exception e) {
                return "";
            }
        });
        global.setProperty("__lx_native_call__utils_b642buf", (args) -> {
            try {
                byte[] bytes = Base64.decode(String.valueOf(args[0]).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                StringBuilder sb = new StringBuilder("[");
                for (int i = 0; i < bytes.length; i++) {
                    if (i > 0) sb.append(",");
                    sb.append(bytes[i] & 0xFF);
                }
                sb.append("]");
                return sb.toString();
            } catch (Exception e) {
                return "";
            }
        });
        global.setProperty("__lx_native_call__utils_str2md5", (args) -> {
            try {
                String str = URLDecoder.decode(String.valueOf(args[0]), "UTF-8");
                MessageDigest md = MessageDigest.getInstance("MD5");
                byte[] digest = md.digest(str.getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (byte b : digest) sb.append(String.format("%02x", b));
                return sb.toString();
            } catch (Exception e) {
                return "";
            }
        });
        global.setProperty("__lx_native_call__utils_aes_encrypt", (args) -> {
            try {
                return aesEncrypt(String.valueOf(args[0]), String.valueOf(args[1]),
                        args.length > 2 ? String.valueOf(args[2]) : "", String.valueOf(args[3]));
            } catch (Exception e) {
                return "";
            }
        });
        global.setProperty("__lx_native_call__utils_rsa_encrypt", (args) -> {
            try {
                return rsaEncrypt(String.valueOf(args[0]), String.valueOf(args[1]), String.valueOf(args[2]));
            } catch (Exception e) {
                return "";
            }
        });
        global.setProperty("__lx_native_call__set_timeout", (args) -> {
            try {
                long id = ((Number) args[0]).longValue();
                long ms = ((Number) args[1]).longValue();
                new Thread(() -> {
                    try {
                        Thread.sleep(Math.max(0, ms));
                    } catch (InterruptedException ignored) {
                    }
                    if (!rt.destroyed) callJS(rt, "__set_timeout__", id);
                }, "lx-timeout").start();
            } catch (Exception ignored) {
            }
            return null;
        });
    }

    private static String aesEncrypt(String dataB64, String keyB64, String ivB64, String mode) throws Exception {
        byte[] data = Base64.decode(dataB64, Base64.DEFAULT);
        byte[] key = Base64.decode(keyB64, Base64.DEFAULT);
        Cipher cipher = Cipher.getInstance(mode);
        SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
        if (ivB64 == null || ivB64.isEmpty()) {
            cipher.init(Cipher.ENCRYPT_MODE, keySpec);
        } else {
            byte[] iv = Base64.decode(ivB64, Base64.DEFAULT);
            byte[] finalIv = new byte[16];
            System.arraycopy(iv, 0, finalIv, 0, Math.min(iv.length, 16));
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new IvParameterSpec(finalIv));
        }
        return Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP);
    }

    private static String rsaEncrypt(String dataB64, String publicKey, String padding) throws Exception {
        byte[] data = Base64.decode(dataB64, Base64.DEFAULT);
        KeyFactory kf = KeyFactory.getInstance("RSA");
        java.security.PublicKey key = kf.generatePublic(new X509EncodedKeySpec(Base64.decode(publicKey.trim(), Base64.DEFAULT)));
        Cipher cipher = Cipher.getInstance(padding);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        return Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP);
    }

    private void callJS(ScriptRuntime rt, String action, Object... args) {
        if (rt.destroyed) return;
        synchronized (rt.jsLock) {
            if (rt.destroyed || rt.ctx == null) return;
            try {
                // QuickJSFunction.call(Object... args)：直接传 Object[] 会按 varargs 展开，
                // 对应 JS 侧 __lx_native__(key, action, ...args)。
                Object[] params = new Object[args.length + 2];
                params[0] = rt.id;
                params[1] = action;
                System.arraycopy(args, 0, params, 2, args.length);
                rt.ctx.getGlobalObject().getJSFunction("__lx_native__").call((Object[]) params);
            } catch (Throwable e) {
                Log.w(TAG, "callJS " + action + " error: " + e.getMessage());
            }
        }
    }

    // ================= native 事件处理 =================

    private void onNativeCall(final ScriptRuntime rt, final String action, final String data) {
        try {
            switch (action) {
                case "init": {
                    JSONObject obj = new JSONObject(data == null ? "{}" : data);
                    JSONObject info = obj.optJSONObject("info");
                    JSONObject sources = info != null ? info.optJSONObject("sources") : null;
                    if (sources != null) {
                        Iterator<String> keys = sources.keys();
                        while (keys.hasNext()) {
                            String key = keys.next();
                            rt.sources.put(key, sources.optJSONObject(key));
                        }
                    }
                    rt.inited = true;
                    rt.initLatch.countDown();
                    break;
                }
                case "request": {
                    final JSONObject obj = new JSONObject(data);
                    final String requestKey = obj.optString("requestKey");
                    final String url = obj.optString("url");
                    final JSONObject options = obj.optJSONObject("options");
                    new Thread(() -> handleHttp(rt, requestKey, url, options), "lx-http").start();
                    break;
                }
                case "response": {
                    JSONObject obj = new JSONObject(data);
                    String requestKey = obj.optString("requestKey");
                    PendingResult pending = rt.pendingRequests.remove(requestKey);
                    if (pending != null) {
                        pending.result = obj;
                        pending.latch.countDown();
                    }
                    break;
                }
                case "log": {
                    Log.d(TAG, "script: " + data);
                    break;
                }
                default:
                    Log.d(TAG, "native call: " + action + " " + data);
                    break;
            }
        } catch (Throwable t) {
            Log.w(TAG, "handleNativeCall " + action + " error: " + t.getMessage());
        }
    }

    private static final class RawResponse {
        int statusCode;
        String statusMessage = "";
        Map<String, List<String>> headers = new HashMap<>();
        byte[] body = new byte[0];
    }

    private static RawResponse rawRequest(String url, String method, Map<String, String> headers,
                                          byte[] body, int timeoutMs, String contentType) throws IOException {
        RawResponse out = new RawResponse();
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestMethod(method);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36");
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) conn.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        if ("POST".equalsIgnoreCase(method) && contentType != null && !contentType.isEmpty()) {
            conn.setRequestProperty("Content-Type", contentType);
        }
        if (body != null && "POST".equalsIgnoreCase(method)) {
            conn.setDoOutput(true);
            OutputStream os = conn.getOutputStream();
            os.write(body);
            os.flush();
            os.close();
        }
        try {
            out.statusCode = conn.getResponseCode();
            out.statusMessage = conn.getResponseMessage() == null ? "" : conn.getResponseMessage();
            Map<String, List<String>> h = conn.getHeaderFields();
            if (h != null) out.headers = h;
            InputStream is = out.statusCode >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (is != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                is.close();
                out.body = bos.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
        return out;
    }

    private void handleHttp(final ScriptRuntime rt, final String requestKey, final String url, final JSONObject options) {
        String method = "GET";
        int timeout = 13000;
        JSONObject headersObj = null;
        byte[] bodyBytes = null;
        String contentType = null;
        boolean binary = false;
        JSONObject formObj = null;
        JSONObject formDataObj = null;
        try {
            if (options != null) {
                method = options.optString("method", "get").toUpperCase();
                timeout = Math.min(Math.max(options.optInt("timeout", 13000), 1000), 30000);
                headersObj = options.optJSONObject("headers");
                Object b = options.opt("body");
                if (b != null && b != JSONObject.NULL) {
                    String s;
                    if (b instanceof String) s = (String) b;
                    else s = b.toString();
                    bodyBytes = s.getBytes(StandardCharsets.UTF_8);
                }
                binary = options.optBoolean("binary", false);
                formObj = options.optJSONObject("form");
                formDataObj = options.optJSONObject("formData");
            }
        } catch (Exception ignored) {
        }
        String error = null;
        RawResponse resp = null;
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept", "application/json");
        if (headersObj != null) {
            Iterator<String> keys = headersObj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                String v = headersObj.optString(k);
                if ("content-type".equalsIgnoreCase(k)) contentType = v;
                if (!"content-length".equalsIgnoreCase(k) && !"host".equalsIgnoreCase(k)) headers.put(k, v);
            }
        }
        try {
            if ("POST".equals(method)) {
                if (formObj != null && contentType == null) {
                    contentType = "application/x-www-form-urlencoded";
                    bodyBytes = encodeForm(formObj).getBytes(StandardCharsets.UTF_8);
                } else if (formDataObj != null && contentType == null) {
                    String boundary = "----LxBoundary" + System.nanoTime();
                    contentType = "multipart/form-data; boundary=" + boundary;
                    bodyBytes = encodeMultipart(formDataObj, boundary).getBytes(StandardCharsets.UTF_8);
                } else if (contentType == null) {
                    contentType = "application/json";
                }
            }
            resp = rawRequest(url, method, headers, bodyBytes, timeout, contentType);
        } catch (Exception e) {
            error = e.getMessage() == null ? e.toString() : e.getMessage();
        }
        JSONObject respObj = new JSONObject();
        try {
            if (resp != null) {
                respObj.put("statusCode", resp.statusCode);
                respObj.put("statusMessage", resp.statusMessage);
                JSONObject rh = new JSONObject();
                for (Map.Entry<String, List<String>> e : resp.headers.entrySet()) {
                    if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                    List<String> v = e.getValue();
                    rh.put(e.getKey(), v.size() == 1 ? v.get(0) : new JSONArray(v));
                }
                respObj.put("headers", rh);
                respObj.put("url", url);
                respObj.put("ok", resp.statusCode >= 200 && resp.statusCode < 300);
                if (binary) {
                    JSONArray arr = new JSONArray();
                    for (byte b : resp.body) arr.put(b & 0xFF);
                    respObj.put("body", arr);
                } else {
                    String text = new String(resp.body, StandardCharsets.UTF_8);
                    respObj.put("body", text);
                }
            }
        } catch (Exception ignored) {
        }
        JSONObject payload = new JSONObject();
        try {
            payload.put("requestKey", requestKey);
            payload.put("error", error == null ? JSONObject.NULL : error);
            payload.put("response", error == null ? respObj : JSONObject.NULL);
        } catch (Exception ignored) {
        }
        callJS(rt, "response", payload.toString());
    }

    private static String encodeForm(JSONObject obj) throws Exception {
        StringBuilder sb = new StringBuilder();
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (sb.length() > 0) sb.append("&");
            sb.append(URLEncoder.encode(k, "UTF-8")).append("=")
                    .append(URLEncoder.encode(obj.optString(k), "UTF-8"));
        }
        return sb.toString();
    }

    private static String encodeMultipart(JSONObject obj, String boundary) throws Exception {
        StringBuilder sb = new StringBuilder();
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            sb.append("--").append(boundary).append("\r\n");
            sb.append("Content-Disposition: form-data; name=\"").append(k).append("\"\r\n\r\n");
            sb.append(obj.optString(k)).append("\r\n");
        }
        sb.append("--").append(boundary).append("--\r\n");
        return sb.toString();
    }

    // ================= 取链接口 =================

    /** 是否启用了脚本。 */
    public boolean hasEnabledScript() {
        if (!isEnabled()) return false;
        for (JSONObject o : getScripts()) {
            if (o.optBoolean("enabled", true)) return true;
        }
        return false;
    }

    /**
     * 依次尝试所有启用的脚本获取播放链接。
     *
     * @return 取到的直链；全部失败返回 null。
     */
    public String resolvePlayUrl(Song song, String quality) {
        return resolvePlayUrl(song, quality, -1);
    }

    /**
     * @param onlyIndex 指定只尝试第几个脚本（-1 表示全部依次尝试）。
     */
    public String resolvePlayUrl(Song song, String quality, int onlyIndex) {
        if (song == null || song.id == null || song.id.isEmpty()) return null;
        String source = song.playbackSource();
        if (source == null || source.isEmpty()) source = "wy";
        if ("local".equals(source)) return null;
        List<JSONObject> scripts = getScripts();
        for (int i = 0; i < scripts.size(); i++) {
            if (onlyIndex >= 0 && i != onlyIndex) continue;
            JSONObject meta = scripts.get(i);
            if (meta == null || !meta.optBoolean("enabled", true)) continue;
            try {
                String url = resolveWith(meta, song, source, quality);
                if (url != null && url.startsWith("http")) return url;
            } catch (Throwable t) {
                Log.w(TAG, "script " + meta.optString("name") + " failed: " + t.getMessage());
            }
        }
        return null;
    }

    private String resolveWith(JSONObject meta, Song song, String source, String quality) {
        ScriptRuntime rt = ensureRuntime(meta);
        if (rt == null) return null;
        awaitInit(rt);
        if (!rt.inited || rt.destroyed) return null;
        try {
            JSONObject support = rt.sources.optJSONObject(source);
            JSONArray actions = support != null ? support.optJSONArray("actions") : null;
            boolean supportsMusicUrl = false;
            if (actions != null) {
                for (int i = 0; i < actions.length(); i++) {
                    if ("musicUrl".equals(actions.optString(i))) supportsMusicUrl = true;
                }
            }
            if (!supportsMusicUrl) return null;

            JSONObject musicInfo = buildMusicInfo(song, source);
            String q = quality == null || quality.isEmpty() ? "128k" : quality;
            JSONArray qualitys = support.optJSONArray("qualitys");
            String selected = q;
            if (qualitys != null && qualitys.length() > 0) {
                boolean ok = false;
                for (int i = 0; i < qualitys.length(); i++) {
                    if (q.equals(qualitys.optString(i))) ok = true;
                }
                if (!ok) selected = qualitys.optString(0, q);
            }
            JSONObject info = new JSONObject();
            info.put("type", selected);
            info.put("musicInfo", musicInfo);
            JSONObject data = new JSONObject();
            data.put("source", source);
            data.put("action", "musicUrl");
            data.put("info", info);
            String requestKey = "request__" + UUID.randomUUID().toString().replace("-", "");
            JSONObject envelope = new JSONObject();
            envelope.put("requestKey", requestKey);
            envelope.put("data", data);

            PendingResult pending = new PendingResult();
            rt.pendingRequests.put(requestKey, pending);
            callJS(rt, "request", envelope.toString());
            boolean ok = pending.latch.await(25, TimeUnit.SECONDS);
            if (!ok) {
                rt.pendingRequests.remove(requestKey);
                return null;
            }
            JSONObject result = pending.result;
            if (result == null || !result.optBoolean("status", false)) return null;
            JSONObject resObj = result.optJSONObject("result");
            if (resObj == null) return null;
            JSONObject resData = resObj.optJSONObject("data");
            if (resData == null) return null;
            return resData.optString("url", "");
        } catch (Throwable t) {
            Log.w(TAG, "resolve error: " + t.getMessage());
            return null;
        }
    }

    private static JSONObject buildMusicInfo(Song song, String source) throws Exception {
        JSONObject info = new JSONObject();
        String id = song.id == null ? "" : song.id.trim();
        String name = song.name == null ? "" : song.name;
        String singer = song.singer == null ? "" : song.singer;
        int duration = song.duration > 0 ? song.duration : 0;
        String interval = formatInterval(duration);
        info.put("source", source);
        info.put("songmid", id);
        info.put("hash", id);
        info.put("name", name);
        info.put("singer", singer);
        info.put("album", song.album == null ? "" : song.album);
        info.put("interval", interval);
        if ("kg".equals(source)) {
            info.put("hash", id);
            info.put("audioId", id);
            info.put("duration", duration);
        } else if ("kw".equals(source)) {
            info.put("songmid", id);
            info.put("rid", id);
            info.put("duration", duration);
        } else if ("mg".equals(source)) {
            info.put("songmid", id);
            info.put("copyrightId", id);
        }
        if (song.ext != null && !song.ext.isEmpty()) {
            try {
                JSONObject ext = new JSONObject(song.ext);
                String songid = ext.optString("songid", "");
                if (!songid.isEmpty() && !info.has("songid")) info.put("songid", songid);
            } catch (Exception ignored) {
            }
        }
        return info;
    }

    private static String formatInterval(int seconds) {
        if (seconds <= 0) return "00:00";
        int m = seconds / 60;
        int s = seconds % 60;
        return String.format("%02d:%02d", m, s);
    }

    /** 将脚本 ID 转成歌曲的 manualSource 标识（如 lx:abc123）。 */
    public static String scriptSourceId(String scriptId) {
        return "lx:" + scriptId;
    }

    public static boolean isScriptSource(String source) {
        return source != null && source.startsWith("lx:");
    }
}
