package com.tieyazida.claudemusic.api;

import android.util.Log;

import com.tieyazida.claudemusic.model.Song;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * QQ 音乐官方接口（移植自 LenoMusic 的 qq_core.leno / qq_crypto.leno）。
 *
 * <p>搜索走 {@code musicu.fcg}（GET + data 参数；POST 会被回 500001），必须携带 QIMEI36；
 * 取直链走 {@code music.vkey.GetVkey.UrlGetVkey}，返回 {@code sip[0] + midurlinfo[0].purl}。
 *
 * <p>QIMEI36 先尝试自己注册（RSA + AES，见 qq_crypto），注册失败则使用公开兜底值；
 * 兜底值会被短时限流（响应变成 2KB 空壳），因此搜索带 4 次指数退避重试，
 * 仍为空时退回老接口 {@code client_search_cp}（只影响列表，不影响下载）。
 *
 * <p>免登录时无损档通常拿不到，取链会逐级回落 flac → 320k → 128k；
 * 官方全部失败时再用第三方 302 接口兜底。
 */
public final class QQMusicApi {

    private static final String TAG = "QQMusicApi";
    private static final String API = "https://u.y.qq.com/cgi-bin/musicu.fcg";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";

    private static final String MOD_SEARCH = "music.search.SearchCgiService";
    private static final String METH_SEARCH = "DoSearchForQQMusicMobile";
    private static final String MOD_VKEY = "music.vkey.GetVkey";
    private static final String METH_VKEY = "UrlGetVkey";
    private static final String MOD_LYRIC = "music.musichallSong.PlayLyricInfo";
    private static final String METH_LYRIC = "GetPlayLyricInfo";

    private static final String CV = "13020508";
    private static final String UID = "3931641530";
    private static final String GUID = "1000000000";

    /** 公网兜底值：QQ 客户端设备指纹，注册失败时使用（会被限流）。 */
    private static final String FALLBACK_Q36 = "6c9d3cd110abca9b16311cee10001e717614";

    private static final String SECRET = "ZdJqM15EeO2zWc08";
    private static final String APP_KEY = "0AND0HD6FE4HY80F";
    private static final String PROXY = "https://api.tencentmusic.com/tme/trpc/proxy";
    private static final String PROXY_APPID = "qimei_qq_android";
    private static final String PROXY_SIGN_SALT = "qimei_qq_androidpzAuCmaFAaFaHrdakPjLIEqKrGnSOOvH";
    private static final String APP_VERSION = "13.2.5.8";
    private static final String MODULUS_HEX =
            "c4231830a2eb5fc2827170641e79d80fec51bda9a22e4b4ab37d1f205a4ae44d"
                    + "928cda25879f66a3429051663312a127faf8a246bdaaf63918417e90d7c95b5"
                    + "908aa6a2d0f852e4a6770294a548ac1c2fe8f1f252fb826f4ac86ab9a00e7ce47"
                    + "d002a56e7c4b51eb889acc60ca6adbc9f72e81f4d31b1dd7464805264530ab1d";

    private static volatile String q36 = FALLBACK_Q36;
    private static final SecureRandom RANDOM = new SecureRandom();

    private QQMusicApi() {
    }

    // ==================== 搜索 ====================

    /** 官方搜索（失败/被限流时退回老接口）。 */
    public static List<Song> search(String keyword, int page, int pageSize) throws Exception {
        if (keyword == null || keyword.trim().isEmpty()) {
            return new ArrayList<>();
        }
        List<Song> list = new ArrayList<>();
        int wait = 300;
        for (int attempt = 0; attempt < 4; attempt++) {
            try {
                list = searchOnce(keyword, page, pageSize);
            } catch (Exception e) {
                Log.w(TAG, "QQ 官方搜索异常: " + e.getMessage());
                list = new ArrayList<>();
            }
            if (!list.isEmpty()) {
                return list;
            }
            // 说明：QIMEI 自注册（registerQimei）在当前服务端固定回 -30000，
            // 放在搜索热路径里只会白白多等 8 秒，故这里不调用；保留实现以备恢复。
            try {
                Thread.sleep(wait);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
            wait *= 2;
        }
        // 老接口不依赖 QIMEI，作为列表兜底（不带各档体积）
        List<Song> legacy = searchLegacy(keyword, page, pageSize);
        return legacy.isEmpty() ? list : legacy;
    }

    private static List<Song> searchOnce(String keyword, int page, int pageSize) {
        List<Song> list = new ArrayList<>();
        try {
            JSONObject param = new JSONObject();
            param.put("searchid", searchId());
            param.put("query", keyword);
            param.put("search_type", 0);
            param.put("num_per_page", pageSize);
            param.put("page_num", Math.max(1, page));
            param.put("highlight", 1);
            param.put("grp", 1);

            JSONObject request = new JSONObject();
            request.put("comm", comm("11"));
            JSONObject node = new JSONObject();
            node.put("module", MOD_SEARCH);
            node.put("method", METH_SEARCH);
            node.put("param", param);
            request.put(MOD_SEARCH + "." + METH_SEARCH, node);

            JSONObject root = getMusicu(request);
            if (root == null) {
                return list;
            }
            JSONObject mod = root.optJSONObject(MOD_SEARCH + "." + METH_SEARCH);
            JSONObject data = mod == null ? null : mod.optJSONObject("data");
            JSONObject body = data == null ? null : data.optJSONObject("body");
            JSONArray items = body == null ? null : body.optJSONArray("item_song");
            if (items == null) {
                return list;
            }
            for (int i = 0; i < items.length(); i++) {
                Song song = parseOfficial(items.optJSONObject(i));
                if (song != null) {
                    list.add(song);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "QQ 官方搜索解析失败: " + e.getMessage());
        }
        return list;
    }

    private static Song parseOfficial(JSONObject s) {
        if (s == null) {
            return null;
        }
        String mid = s.optString("mid", "");
        String name = s.optString("name", "");
        if (mid.isEmpty() || name.isEmpty()) {
            return null;
        }
        JSONObject file = s.optJSONObject("file");
        JSONObject pay = s.optJSONObject("pay");
        int payDown = pay == null ? 0 : pay.optInt("pay_down", 0);
        if (file == null) {
            return null;
        }
        int size128 = file.optInt("size_128mp3", 0);
        int size320 = file.optInt("size_320mp3", 0);
        int size192 = file.optInt("size_192ogg", 0);
        int sizeFlac = file.optInt("size_flac", 0);
        int sizeApe = file.optInt("size_ape", 0);

        String prefix = "";
        String ext = "";
        int size = 0;
        if (payDown == 0) {
            if (sizeFlac > 0) {
                prefix = "F000";
                ext = "flac";
                size = sizeFlac;
            } else if (sizeApe > 0) {
                prefix = "A000";
                ext = "ape";
                size = sizeApe;
            } else if (size320 > 0) {
                prefix = "M800";
                ext = "mp3";
                size = size320;
            } else if (size192 > 0) {
                prefix = "O600";
                ext = "ogg";
                size = size192;
            } else if (size128 > 0) {
                prefix = "M500";
                ext = "mp3";
                size = size128;
            }
        }

        StringBuilder singer = new StringBuilder();
        JSONArray singers = s.optJSONArray("singer");
        if (singers != null) {
            for (int i = 0; i < singers.length(); i++) {
                JSONObject one = singers.optJSONObject(i);
                if (one == null) {
                    continue;
                }
                String n = one.optString("name", "");
                if (n.isEmpty()) {
                    continue;
                }
                if (singer.length() > 0) {
                    singer.append("/");
                }
                singer.append(n);
            }
        }
        String album = "";
        String albumMid = "";
        JSONObject al = s.optJSONObject("album");
        if (al != null) {
            album = al.optString("name", "");
            albumMid = al.optString("mid", "");
        }
        String pic = albumMid.isEmpty() ? ""
                : "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";

        Song song = new Song(mid + "#" + prefix, name, singer.toString(), album,
                s.optInt("interval", 0), pic, "tx");
        song.ext = ext;
        song.sizeBytes = size;
        return song;
    }

    /** 老接口：不依赖 QIMEI，仅用于列表兜底。 */
    private static List<Song> searchLegacy(String keyword, int page, int pageSize) {
        List<Song> list = new ArrayList<>();
        try {
            Map<String, String> params = new HashMap<>();
            params.put("w", keyword);
            params.put("p", String.valueOf(Math.max(1, page)));
            params.put("n", String.valueOf(Math.max(1, pageSize)));
            params.put("format", "json");
            params.put("cr", "1");
            params.put("new_json", "1");
            Map<String, String> headers = browserHeaders();
            HttpClient.Response resp = HttpClient.request(
                    HttpClient.appendQuery("https://c.y.qq.com/soso/fcgi-bin/client_search_cp", params),
                    "GET", headers, null, 12000);
            if (resp.statusCode >= 400) {
                return list;
            }
            JSONObject root = asObject(HttpClient.parseJson(resp.body));
            JSONObject data = root == null ? null : root.optJSONObject("data");
            JSONObject songNode = data == null ? null : data.optJSONObject("song");
            JSONArray arr = songNode == null ? null : songNode.optJSONArray("list");
            if (arr == null) {
                return list;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject raw = arr.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String mid = raw.optString("mid", "");
                String name = raw.optString("name", "");
                if (mid.isEmpty() || name.isEmpty()) {
                    continue;
                }
                StringBuilder singer = new StringBuilder();
                JSONArray singers = raw.optJSONArray("singer");
                if (singers != null) {
                    for (int j = 0; j < singers.length(); j++) {
                        JSONObject sg = singers.optJSONObject(j);
                        if (sg == null) {
                            continue;
                        }
                        String n = sg.optString("name", "");
                        if (!n.isEmpty()) {
                            if (singer.length() > 0) {
                                singer.append("/");
                            }
                            singer.append(n);
                        }
                    }
                }
                JSONObject alb = raw.optJSONObject("album");
                String album = alb == null ? "" : alb.optString("name", "");
                String albumMid = alb == null ? "" : alb.optString("mid", "");
                String pic = albumMid.isEmpty() ? ""
                        : "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                list.add(new Song(mid + "#", name, singer.toString(), album,
                        raw.optInt("interval", 0), pic, "tx"));
            }
        } catch (Exception e) {
            Log.w(TAG, "QQ 老接口搜索失败: " + e.getMessage());
        }
        return list;
    }

    // ==================== 取直链 ====================

    /**
     * 取 QQ 直链。id 为 {@code mid#前缀}；免登录无损拿不到时逐级回落到 320k / 128k。
     * 官方失败后再走第三方 302 接口。
     */
    public static String directUrl(String songId, String quality) {
        String mid = songId == null ? "" : songId;
        String want = "";
        int hash = mid.indexOf('#');
        if (hash >= 0) {
            want = mid.substring(hash + 1);
            mid = mid.substring(0, hash);
        }
        if (mid.isEmpty()) {
            return "";
        }
        String qualityPrefix = prefixForQuality(quality);
        if (want.isEmpty()) {
            want = qualityPrefix;
        }
        List<String> tiers = new ArrayList<>();
        tiers.add(want);
        if (!"F000".equals(want) && !"A000".equals(want) && "flac".equals(songExt(quality))) {
            tiers.add("F000");
        }
        if (!"M800".equals(want)) {
            tiers.add("M800");
        }
        if (!"M500".equals(want)) {
            tiers.add("M500");
        }
        for (String prefix : tiers) {
            String link = vkey(mid, prefix);
            if (link != null && !link.isEmpty()) {
                return link;
            }
        }
        return metingUrl(mid, quality);
    }

    private static String songExt(String quality) {
        return quality != null && quality.toLowerCase(Locale.US).contains("flac") ? "flac" : "mp3";
    }

    private static String prefixForQuality(String quality) {
        String q = quality == null ? "320k" : quality.toLowerCase(Locale.US);
        if (q.contains("flac") || q.contains("24") || q.contains("hires")
                || q.contains("master") || q.contains("atmos")) {
            return "F000";
        }
        if ("128k".equals(q)) {
            return "M500";
        }
        if ("192k".equals(q)) {
            return "O600";
        }
        return "M800";
    }

    private static String extForPrefix(String prefix) {
        if ("F000".equals(prefix)) {
            return "flac";
        }
        if ("A000".equals(prefix)) {
            return "ape";
        }
        if ("O600".equals(prefix)) {
            return "ogg";
        }
        return "mp3";
    }

    private static String vkey(String mid, String prefix) {
        try {
            JSONObject param = new JSONObject();
            param.put("guid", GUID);
            param.put("songmid", new JSONArray().put(mid));
            param.put("songtype", new JSONArray().put(0));
            param.put("uin", "0");
            param.put("loginflag", 1);
            param.put("platform", "20");
            String filename = prefix + mid + "." + extForPrefix(prefix);
            param.put("filename", new JSONArray().put(filename));

            JSONObject request = new JSONObject();
            request.put("comm", comm("19"));
            JSONObject node = new JSONObject();
            node.put("module", MOD_VKEY);
            node.put("method", METH_VKEY);
            node.put("param", param);
            request.put(MOD_VKEY + "." + METH_VKEY, node);

            JSONObject root = getMusicu(request);
            if (root == null) {
                return "";
            }
            JSONObject mod = root.optJSONObject(MOD_VKEY + "." + METH_VKEY);
            JSONObject data = mod == null ? null : mod.optJSONObject("data");
            if (data == null) {
                return "";
            }
            String sip = "";
            JSONArray sips = data.optJSONArray("sip");
            if (sips != null && sips.length() > 0) {
                sip = sips.optString(0, "");
            }
            String purl = "";
            JSONArray infos = data.optJSONArray("midurlinfo");
            if (infos != null && infos.length() > 0) {
                JSONObject info = infos.optJSONObject(0);
                if (info != null) {
                    purl = info.optString("purl", "");
                }
            }
            if (purl.isEmpty() || sip.isEmpty()) {
                return "";
            }
            return sip + purl;
        } catch (Exception e) {
            Log.w(TAG, "QQ vkey 失败(" + prefix + "): " + e.getMessage());
            return "";
        }
    }

    /** 第三方兜底：api.baka.plus/meting（302 到 QQ CDN），只读 Location。 */
    private static String metingUrl(String mid, String quality) {
        String[] brs = songExt(quality).equals("flac")
                ? new String[]{"999000", "320000", "128000"}
                : new String[]{"320000", "128000", "999000"};
        for (String br : brs) {
            try {
                String api = "https://api.baka.plus/meting/?server=tencent&type=url&id="
                        + mid + "&br=" + br;
                String loc = HttpClient.redirectLocation(api, browserHeaders(), 10000);
                if (loc != null && loc.startsWith("http")) {
                    return loc;
                }
            } catch (Exception e) {
                Log.w(TAG, "QQ baka 兜底失败: " + e.getMessage());
            }
        }
        return "";
    }

    // ==================== 长青 v1.2 取链 ====================

    /** 从 {@code songmid#音质前缀} 里取出纯 songmid（搜索结果与汽水 id 都可能是前者）。 */
    public static String songMid(String songId) {
        if (songId == null) {
            return "";
        }
        String id = songId.trim();
        int sharp = id.indexOf('#');
        if (sharp >= 0) {
            id = id.substring(0, sharp).trim();
        }
        return id;
    }

    /**
     * 长青SVIP v1.2 取链。rid 必须是 songmid：把数字 songid 或 {@code mid#前缀}
     * 直接传给接口会被服务端 503 拒绝。
     */
    public static String changqingVipUrl(String songId, String quality) throws Exception {
        String mid = songMid(songId);
        if (mid.isEmpty()) {
            throw new Exception("长青 v1.2 缺少QQ songmid");
        }
        return ChangqingVipApi.fetch("tx", mid, quality);
    }

    // ==================== 歌词 ====================

    /**
     * 取 QQ 音乐歌词（原文 + 翻译合并后的 LRC）。
     *
     * <p>走 {@code music.musichallSong.PlayLyricInfo.GetPlayLyricInfo}：与
     * {@code c.y.qq.com/lyric} 不同，这个接口不需要 Referer 校验，返回的
     * {@code lyric}/{@code trans} 是 Base64（UTF-8 LRC）。
     *
     * @param songId 形如 {@code mid#前缀} 的歌曲 ID，前缀会被忽略
     */
    public static String lyric(String songId) {
        String mid = songId == null ? "" : songId;
        int hash = mid.indexOf('#');
        if (hash >= 0) {
            mid = mid.substring(0, hash);
        }
        if (mid.isEmpty()) {
            return "";
        }
        try {
            JSONObject param = new JSONObject();
            param.put("songMID", mid);
            param.put("songID", 0);
            param.put("songType", 0);
            param.put("format", "lrc");
            param.put("type", 1);
            param.put("trans", 1);

            JSONObject request = new JSONObject();
            request.put("comm", comm("11"));
            JSONObject node = new JSONObject();
            node.put("module", MOD_LYRIC);
            node.put("method", METH_LYRIC);
            node.put("param", param);
            request.put(MOD_LYRIC + "." + METH_LYRIC, node);

            JSONObject root = getMusicu(request);
            if (root == null) {
                return "";
            }
            JSONObject mod = root.optJSONObject(MOD_LYRIC + "." + METH_LYRIC);
            JSONObject data = mod == null ? null : mod.optJSONObject("data");
            if (data == null) {
                return "";
            }
            String lrc = LyricUtil.decodeMaybeBase64(data.optString("lyric", ""));
            String trans = LyricUtil.decodeMaybeBase64(data.optString("trans", ""));
            String merged = LyricUtil.merge(lrc, trans);
            if (!LyricUtil.hasTimedLine(merged)) {
                Log.w(TAG, "QQ 歌词为空或无时间轴: " + mid);
                return "";
            }
            return merged;
        } catch (Exception e) {
            Log.w(TAG, "QQ 歌词获取失败: " + e.getMessage());
            return "";
        }
    }

    // ==================== musicu.fcg ====================

    private static JSONObject getMusicu(JSONObject request) throws Exception {
        String data = URLEncoder.encode(request.toString(), "UTF-8");
        String url = API + "?format=json&data=" + data;
        HttpClient.Response resp = HttpClient.request(url, "GET", browserHeaders(), null, 15000);
        if (resp.statusCode >= 400) {
            return null;
        }
        return asObject(HttpClient.parseJson(resp.body));
    }

    private static JSONObject comm(String ct) throws Exception {
        JSONObject comm = new JSONObject();
        comm.put("ct", Integer.parseInt(ct));
        comm.put("cv", Integer.parseInt(CV));
        comm.put("v", Integer.parseInt(CV));
        comm.put("QIMEI36", q36);
        comm.put("tmeAppID", "qqmusic");
        comm.put("format", "json");
        comm.put("inCharset", "-utf-8");
        comm.put("outCharset", "-utf-8");
        comm.put("uid", UID);
        return comm;
    }

    /** 上游 randomsearchid：纯装饰，服务端不校验。 */
    private static String searchId() {
        long t = (long) (RANDOM.nextDouble() * 20) * 18014398509481984L;
        long n = (long) (RANDOM.nextDouble() * 4194304) * 4294967296L;
        long r = System.currentTimeMillis() / 1000L % 86400L;
        return String.valueOf(t + n + r);
    }

    // ==================== QIMEI36 注册 ====================

    /**
     * 注册设备指纹 QIMEI36。失败返回空串。
     *
     * <p>2026-10 实测：报文与上游逐项一致，但服务端固定回 {@code -30000 接口鉴权失败}
     * （与 LenoMusic 记录一致）⇒ 调用方回落 {@link #FALLBACK_Q36}。
     */
    static String registerQimei() {
        try {
            String cryptKey = randomChars(16);
            String nonce = randomChars(16);
            long ts = System.currentTimeMillis() / 1000L;

            byte[] rsa = rsaPkcs1(cryptKey);
            if (rsa == null) {
                return "";
            }
            String key = Base64.getEncoder().encodeToString(rsa);
            String params = aesBase64(payloadJson(), cryptKey);
            String extra = "{\"appKey\":\"" + APP_KEY + "\"}";
            String sign = md5(key + params + (ts * 1000L) + nonce + SECRET + extra);
            String headerSign = md5(PROXY_APPID + PROXY_SIGN_SALT + ts);

            JSONObject qimeiParams = new JSONObject();
            qimeiParams.put("key", key);
            qimeiParams.put("params", params);
            qimeiParams.put("time", String.valueOf(ts));
            qimeiParams.put("nonce", nonce);
            qimeiParams.put("sign", sign);
            qimeiParams.put("extra", extra);
            JSONObject body = new JSONObject();
            body.put("app", 0);
            body.put("os", 1);
            body.put("qimeiParams", qimeiParams);

            Map<String, String> headers = new HashMap<>();
            headers.put("method", "GetQimei");
            headers.put("service", "trpc.tme_datasvr.qimeiproxy.QimeiProxy");
            headers.put("appid", PROXY_APPID);
            headers.put("sign", headerSign);
            headers.put("user-agent", "QQMusic");
            headers.put("timestamp", String.valueOf(ts));
            headers.put("Content-Type", "application/json");

            HttpClient.Response resp = HttpClient.request(PROXY, "POST", headers, body.toString(), 8000);
            if (resp.statusCode >= 400) {
                return "";
            }
            JSONObject root = asObject(HttpClient.parseJson(resp.body));
            if (root == null) {
                return "";
            }
            String inner = root.optString("data", "");
            if (inner.isEmpty()) {
                return "";
            }
            JSONObject mid = asObject(HttpClient.parseJson(inner));
            if (mid == null) {
                return "";
            }
            JSONObject d = mid.optJSONObject("data");
            String value = d == null ? mid.optString("q36", "") : d.optString("q36", "");
            return value == null ? "" : value;
        } catch (Exception e) {
            Log.w(TAG, "QIMEI 注册失败: " + e.getMessage());
            return "";
        }
    }

    private static byte[] rsaPkcs1(String message) throws Exception {
        byte[] msg = message.getBytes(StandardCharsets.UTF_8);
        int psLen = 128 - 3 - msg.length;
        if (psLen < 8) {
            return null;
        }
        byte[] em = new byte[128];
        em[0] = 0;
        em[1] = 2;
        for (int i = 0; i < psLen; i++) {
            int b;
            do {
                b = RANDOM.nextInt(255) + 1;
            } while (b == 0);
            em[2 + i] = (byte) b;
        }
        em[2 + psLen] = 0;
        System.arraycopy(msg, 0, em, 3 + psLen, msg.length);

        BigInteger m = new BigInteger(1, em);
        BigInteger n = new BigInteger(MODULUS_HEX, 16);
        BigInteger c = m.modPow(BigInteger.valueOf(65537), n);
        byte[] cb = c.toByteArray();
        byte[] out = new byte[128];
        int len = Math.min(cb.length, 128);
        System.arraycopy(cb, cb.length - len, out, 128 - len, len);
        return out;
    }

    private static String aesBase64(String plain, String key) throws Exception {
        byte[] k = key.getBytes(StandardCharsets.UTF_8);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        SecretKeySpec spec = new SecretKeySpec(k, "AES");
        cipher.init(Cipher.ENCRYPT_MODE, spec, new IvParameterSpec(k));
        byte[] out = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(out);
    }

    private static String payloadJson() throws Exception {
        String androidId = toHex(randomBytes(8));
        JSONObject device = new JSONObject();
        device.put("harmony", "0");
        device.put("oz", "UhYmelwouA+V2nPWbOvLTgN2/m8jwGB+yUB5v9tysQg=");
        device.put("oo", "Xecjt+9S1+f8Pz2VLSxgpw==");
        device.put("kelong", "0");
        device.put("uptimes", "2026-10-08 12:00:00");
        device.put("clone", "0");
        device.put("containe", "");
        device.put("multiUser", "0");
        device.put("bod", "Xiaomi");
        device.put("dv", "sagit");
        device.put("firstLevel", "");
        device.put("manufact", "Xiaomi");
        device.put("name", "MI 6");
        device.put("host", "se.infra");
        device.put("kernel", "Linux 5.4.0-54-generic");

        JSONObject out = new JSONObject();
        out.put("androidId", androidId);
        out.put("platformId", 1);
        out.put("appKey", APP_KEY);
        out.put("appVersion", APP_VERSION);
        out.put("beaconIdSrc", randomBeacon());
        out.put("brand", "Xiaomi");
        out.put("channelId", "10003505");
        out.put("cid", "");
        out.put("imei", randomImei());
        out.put("imsi", "");
        out.put("mac", "");
        out.put("model", "MI 6");
        out.put("networkType", "unknown");
        out.put("oaid", "");
        out.put("osVersion", "Android 10,level 29");
        out.put("qimei", "");
        out.put("qimei36", "");
        out.put("sdkVersion", "1.2.13.6");
        out.put("targetSdkVersion", "33");
        out.put("audit", "");
        out.put("userId", "{}");
        out.put("packageId", "com.tencent.qqmusic");
        out.put("deviceType", "Phone");
        out.put("sdkName", "");
        out.put("reserved", device.toString());
        return out.toString();
    }

    private static String randomImei() {
        StringBuilder head = new StringBuilder(14);
        for (int i = 0; i < 14; i++) {
            head.append(RANDOM.nextInt(10));
        }
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int d = head.charAt(i) - '0';
            if (i % 2 == 0) {
                int t = d * 2;
                sum += t / 10 + t % 10;
            } else {
                sum += d;
            }
        }
        return head.toString() + (sum * 9 % 10);
    }

    private static String randomBeacon() {
        String stamp = "2026-10-01";
        String r1 = String.valueOf(100000 + RANDOM.nextInt(900000));
        String r2 = String.valueOf(100000000 + RANDOM.nextInt(900000000));
        StringBuilder out = new StringBuilder();
        for (int i = 1; i <= 40; i++) {
            if (i == 1 || i == 2 || i == 13 || i == 14 || i == 17 || i == 18 || i == 21
                    || i == 22 || i == 25 || i == 26 || i == 29 || i == 30 || i == 33
                    || i == 34 || i == 37 || i == 38) {
                out.append("k").append(i).append(':').append(stamp).append(r1).append('.').append(r2);
            } else if (i == 3) {
                out.append("k3:0000000000000000");
            } else if (i == 4) {
                out.append("k4:").append(randomChars(16));
            } else {
                out.append("k").append(i).append(':').append(RANDOM.nextInt(10000));
            }
            out.append(';');
        }
        return out.toString();
    }

    private static String randomChars(int n) {
        String chars = "adbcdef1234567890";
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private static byte[] randomBytes(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static String md5(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        return toHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
    }

    // ==================== 工具 ====================

    private static Map<String, String> browserHeaders() {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", UA);
        h.put("Referer", "https://y.qq.com/");
        h.put("Origin", "https://y.qq.com");
        return h;
    }

    private static JSONObject asObject(Object o) {
        return o instanceof JSONObject ? (JSONObject) o : null;
    }
}
