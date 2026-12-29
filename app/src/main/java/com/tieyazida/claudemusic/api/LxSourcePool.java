package com.tieyazida.claudemusic.api;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 公开 LX Music 音源池：一键导入（自动下载内置池里的脚本）。
 * 脚本来源：kpchen0508/lx-music-sources 与 szyshr199312/lx-source 等公开社区仓库，
 * 也可通过设置里的「音源池地址」换成自己的 JSON 清单。
 */
public final class LxSourcePool {
    private static final String TAG = "LxSourcePool";
    /** 国内直连 raw.githubusercontent 经常超时：与更新下载一致，走加速前缀按顺序换源。 */
    private static final String[] MIRRORS = {
            "https://gh-proxy.org/",
            "https://v6.gh-proxy.org/",
            "https://v4.gh-proxy.org/",
            "https://cdn.gh-proxy.org/",
            "https://axisnow.gh-proxy.org/",
            "https://ghproxy.net/",
            "https://ghfast.top/",
    };
    private static final String PREFS = "lx_sources_pool";
    private static final String KEY_POOL_URL = "pool_url";

    /** 公开默认池：一个聚合脚本（覆盖 QQ/网易云/酷我/酷狗/咪咕/汽水）。 */
    public static final String DEFAULT_POOL_URL =
            "https://raw.githubusercontent.com/szyshr199312/lx-source/main/allinone/latest.js";

    public static final class Item {
        public final String id;
        public final String name;
        public final String description;
        public final String url;
        public final String homepage;

        Item(String id, String name, String description, String url, String homepage) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.url = url;
            this.homepage = homepage == null ? "" : homepage;
        }
    }

    private LxSourcePool() {
    }

    /** 内置公开池：与 kpchen0508/lx-music-sources（sources-2026-12-01 标签）保持一致。 */
    public static List<Item> builtIn() {
        List<Item> list = new ArrayList<>();
        String base = "https://raw.githubusercontent.com/kpchen0508/lx-music-sources/sources-2026-12-01/sources/";
        list.add(new Item("xinghai", "星海音乐源", "v3.2.20", base + "xinghai-3.2.20.js", "https://zrcdy.dpdns.org/lx/vers.php"));
        list.add(new Item("netease-public", "网易云公开外链", "v1.0.0 · 网易云公开播放地址", base + "netease-public.js", ""));
        list.add(new Item("huibq", "Huibq", "v1.2.0 · 在线试听", base + "huibq-1.2.0.js", "https://github.com/Huibq/keep-alive"));
        list.add(new Item("flower", "野花 Flower", "v1 · 社区存档", base + "flower-1.js", ""));
        list.add(new Item("grass", "野草 Grass", "v1 · 社区存档", base + "grass-1.js", ""));
        list.add(new Item("ikun", "IKun 音源", "v22 · 社区存档", base + "ikun-22.js", ""));
        list.add(new Item("xinghai-old", "星海音乐源（旧版）", "v3.2.12", base + "xinghai-3.2.12.js", ""));
        return list;
    }

    public static String getPoolUrl(Context context) {
        SharedPreferences p = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String u = p.getString(KEY_POOL_URL, "");
        return (u == null || u.trim().isEmpty()) ? DEFAULT_POOL_URL : u.trim();
    }

    public static void setPoolUrl(Context context, String url) {
        SharedPreferences p = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putString(KEY_POOL_URL, url == null ? "" : url.trim()).apply();
    }

    /** 在后台线程下载并导入内置池全部脚本；结果通过回调返回（在调用线程之外）。 */
    public static void importBuiltIn(Context context, Callback cb) {
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            int ok = 0;
            int fail = 0;
            List<String> errors = new ArrayList<>();
            LxSourceManager manager = LxSourceManager.get(app);
            List<Item> items = builtIn();
            int total = items.size();
            for (int i = 0; i < total; i++) {
                Item item = items.get(i);
                if (cb != null) cb.onProgress(i, total, item.name);
                try {
                    String script = downloadWithFallback(item.url, 30000);
                    if (script == null || script.trim().isEmpty()) throw new IllegalStateException("empty");
                    String id = manager.upsertScript(item.id, item.name, item.url, script);
                    if (id != null) ok++;
                    else fail++;
                } catch (Exception e) {
                    fail++;
                    errors.add(item.name + ": " + e.getMessage());
                    Log.w(TAG, "import " + item.id + " failed: " + e.getMessage());
                }
                if (cb != null) cb.onProgress(i + 1, total, item.name);
            }
            final int fOk = ok, fFail = fail;
            if (cb != null) cb.onDone(fOk, fFail, errors);
        }, "lx-pool").start();
    }

    /** 导入设置里自定义的池地址（单个脚本 URL 或 JSON 清单）。 */
    public static void importCustom(Context context, Callback cb) {
        final Context app = context.getApplicationContext();
        final String url = getPoolUrl(app);
        new Thread(() -> {
            int ok = 0, fail = 0;
            List<String> errors = new ArrayList<>();
            LxSourceManager manager = LxSourceManager.get(app);
            try {
                String body = downloadWithFallback(url, 30000);
                if (body == null) throw new IllegalStateException("empty");
                String trimmed = body.trim();
                if (trimmed.startsWith("[")) {
                    JSONArray arr = new JSONArray(trimmed);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String itemUrl = o.optString("url", "");
                        if (itemUrl.isEmpty()) continue;
                        try {
                            String script = downloadWithFallback(itemUrl, 30000);
                            String id = manager.upsertScript(o.optString("id", "pool-" + i),
                                    o.optString("name", ""), itemUrl, script);
                            if (id != null) ok++; else fail++;
                        } catch (Exception e) {
                            fail++;
                            errors.add(o.optString("name", itemUrl) + ": " + e.getMessage());
                        }
                    }
                } else {
                    String id = manager.upsertScript("pool-custom", "", url, body);
                    if (id != null) ok++; else fail++;
                }
            } catch (Exception e) {
                fail++;
                errors.add(e.getMessage());
                Log.w(TAG, "import custom pool failed: " + e.getMessage());
            }
            final int fOk = ok, fFail = fail;
            if (cb != null) cb.onDone(fOk, fFail, errors);
        }, "lx-pool-custom").start();
    }

    /** 依次尝试加速前缀，全部失败再直连原始地址（直连放最后，避免国内网络白等）。 */
    private static String downloadWithFallback(String rawUrl, int timeoutMs) throws Exception {
        List<String> candidates = new ArrayList<>();
        if (rawUrl.startsWith("https://raw.githubusercontent.com/")
                || rawUrl.startsWith("https://github.com/")) {
            for (String mirror : MIRRORS) candidates.add(mirror + rawUrl);
        }
        candidates.add(rawUrl);
        Exception last = null;
        for (String candidate : candidates) {
            try {
                String body = download(candidate, timeoutMs);
                if (body != null && !body.trim().isEmpty()) return body;
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new IllegalStateException("no mirror");
    }

    private static String download(String rawUrl, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(rawUrl).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestProperty("User-Agent", "HarnessMusic");
        try {
            int code = conn.getResponseCode();
            if (code >= 400) throw new IllegalStateException("HTTP " + code);
            InputStream is = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 4 * 1024 * 1024) throw new IllegalStateException("脚本过大");
            }
            is.close();
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    public interface Callback {
        /** 进度：done/total，name 为当前脚本名（实现可选）. */
        default void onProgress(int done, int total, String name) {
        }

        void onDone(int ok, int fail, List<String> errors);
    }
}
