package com.tieyazida.claudemusic.api;

import org.json.JSONObject;

/**
 * 长青SVIP音源 v1.2.0（LX 混淆源还原）的取链接口。
 *
 * <p>协议：POST {@code {"source":"tx|kg","rid":<songmid|hash>,"level":<档位>}}
 * → {@code {"code":0,"message":"ok","data":{"url":"..."}}}，code 非 0 时 {@code message} 为原因。
 *
 * <p>该接口不需要 Cookie / 签名；QQ 必须传 songmid（数字 songid 会被服务端 503 拒绝），
 * 酷狗必须传 hash（大小写敏感）。
 */
public final class ChangqingVipApi {

    /** 长青 v1.2.0 的取链地址。 */
    public static final String API = "https://musicserver.haitangw.cc/v1/music/resolve-url";

    private ChangqingVipApi() {
    }

    /**
     * 取直链。rid 中的 {@code #} 及之后内容会被忽略（兼容 {@code songmid#音质前缀} 格式）。
     *
     * @param source 平台：tx / kg
     * @param rid    QQ songmid 或酷狗 hash
     * @param quality 应用内音质（24bit / flac / 320k / 192k / 128k）
     * @return 可播放的音频直链
     * @throws Exception 网络异常或接口明确拒绝
     */
    public static String fetch(String source, String rid, String quality) throws Exception {
        if (!"tx".equals(source) && !"kg".equals(source)) {
            throw new Exception("长青 v1.2 仅支持QQ/酷狗");
        }
        String id = rid == null ? "" : rid.trim();
        int sharp = id.indexOf('#');
        if (sharp >= 0) {
            id = id.substring(0, sharp).trim();
        }
        if (id.isEmpty()) {
            throw new Exception("长青 v1.2 缺少歌曲标识（songmid / hash）");
        }
        String lastMsg = "";
        for (String level : levels(source, quality)) {
            JSONObject body = new JSONObject();
            try {
                body.put("source", source);
                body.put("rid", id);
                body.put("level", level);
            } catch (Exception ignored) {
                // JSONObject.put 不会失败，这里只是让编译器闭嘴
            }
            HttpClient.Response res;
            try {
                res = HttpClient.request(API, "POST", null, body.toString(), 12000, "application/json");
            } catch (Exception e) {
                throw new Exception("长青 v1.2 网络错误: " + e.getMessage());
            }
            Object parsed = HttpClient.parseJson(res.body);
            JSONObject j = parsed instanceof JSONObject ? (JSONObject) parsed : null;
            if (j != null && j.optInt("code", -1) == 0) {
                JSONObject data = j.optJSONObject("data");
                String url = data == null ? "" : data.optString("url", "");
                if (!url.isEmpty()) {
                    return url;
                }
            }
            if (j != null) {
                String msg = j.optString("message", "");
                if (!msg.isEmpty()) {
                    lastMsg = msg;
                }
            }
            // 5xx 一般是歌曲标识无效（UPSTREAM_INVALID_RESPONSE），换档位也没用
            if (res.statusCode >= 500) {
                break;
            }
        }
        throw new Exception("长青 v1.2 取链失败: " + (lastMsg.isEmpty() ? "未返回有效URL" : lastMsg));
    }

    /** 请求音质 → 接口 level 候选（从高到低，失败再降档）。 */
    static String[] levels(String source, String quality) {
        String q = quality == null ? "128k" : quality.toLowerCase();
        if ("kg".equals(source)) {
            if (isHighest(q)) {
                return new String[]{"clear", "hires", "lossless", "exhigh"};
            }
            if ("flac".equals(q)) {
                return new String[]{"lossless", "exhigh", "standard"};
            }
            if ("320k".equals(q) || "192k".equals(q)) {
                return new String[]{"exhigh", "standard"};
            }
            return new String[]{"standard"};
        }
        // QQ 的 hires(RS01) 实测返回 404（需登录），24bit 降档到无损 FLAC 即可
        if (isHighest(q)) {
            return new String[]{"lossless", "exhigh"};
        }
        if ("flac".equals(q)) {
            return new String[]{"lossless", "exhigh", "standard"};
        }
        if ("320k".equals(q) || "192k".equals(q)) {
            return new String[]{"exhigh", "standard"};
        }
        return new String[]{"standard"};
    }

    private static boolean isHighest(String q) {
        return "24bit".equals(q) || "flac24bit".equals(q) || "hires".equals(q)
                || "master".equals(q) || "atmos".equals(q);
    }
}
