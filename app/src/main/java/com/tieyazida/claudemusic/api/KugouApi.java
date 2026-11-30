package com.tieyazida.claudemusic.api;

import android.util.Log;

import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.util.CookieUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 酷狗音乐官方接口（移植自 LenoMusic 的 kugou_core.leno）。
 *
 * <ul>
 *   <li>搜索：{@code mobilecdn.kugou.com/api/v3/search/song}，一次就带回
 *       128 / 320 / 无损（sq）三档的 hash 与体积；</li>
 *   <li>母带档：再请求一次 {@code songsearch.kugou.com/song_search_v2}，按 hash 对齐补 ResFileHash；</li>
 *   <li>取直链：{@code trackercdn.kugou.com/i/v2/}，key = md5(hash + "kgcloudv2")，直链在
 *       {@code mp3Url} 数组里，{@code status == 1} 才可用。</li>
 * </ul>
 *
 * <p>注意：hash **大小写敏感**，必须原样使用；搜索与 CDN 都走 http，
 * 因为酷狗部分 CDN 证书在系统校验下会报主机名不匹配。
 */
public final class KugouApi {

    private static final String TAG = "KugouApi";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";

    private static final String SEARCH_API = "http://mobilecdn.kugou.com/api/v3/search/song";
    private static final String WEB_SEARCH_API = "http://songsearch.kugou.com/song_search_v2";
    private static final String CDN_API = "http://trackercdn.kugou.com/i/v2/";

    // 账号云歌单接口（扫码登录拿到的 token 属于概念版 3116/11440，必须按概念版签名）。
    private static final String CLOUD_BASE = "https://gateway.kugou.com";
    private static final String CLOUD_LIST_ROUTER = "cloudlist.service.kugou.com";
    private static final String LITE_APP_ID = "3116";
    private static final String LITE_CLIENT_VER = "11440";
    private static final String LITE_UA =
            "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi";
    private static final String ANDROID_SIGN_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA";

    /** 当前酷狗登录 Cookie；由 AccountStore 在登录态变化时同步。 */
    private static volatile String cookie = "";

    private KugouApi() {
    }

    public static void setCookie(String value) {
        cookie = value == null ? "" : value.trim();
    }

    public static String getCookie() {
        return cookie;
    }

    /** 当前登录酷狗账号的 userid；未登录返回空串。 */
    public static String getUserId() {
        return CookieUtil.get(CookieUtil.parse(cookie), "userid");
    }

    /** 当前登录酷狗账号的 token；未登录返回空串。 */
    public static String getToken() {
        return CookieUtil.get(CookieUtil.parse(cookie), "token");
    }

    /**
     * 在「当前账号的歌单列表」里找到目标云歌单 ID。
     *
     * <p>酷狗分享页对「我喜欢」这类歌单只内嵌前 10 首，且不带
     * {@code global_collection_id}；带上账号后可以从 {@code /v7/get_all_list}
     * 拿到形如 {@code collection_3_<userid>_2_0} 的完整歌单 ID。</p>
     *
     * @param name  分享页上的歌单名
     * @param liked 是否为「我喜欢」（分享页 {@code is_def == 2}）
     */
    public static String findUserCollectionId(String name, boolean liked) throws Exception {
        List<JSONObject> collections = getUserCollections();
        for (JSONObject item : collections) {
            String gid = item.optString("global_collection_id", "");
            if (gid.isEmpty()) {
                continue;
            }
            if (liked && item.optInt("is_def", 0) == 2) {
                return gid;
            }
            String listName = item.optString("name", "");
            if (name == null || name.isEmpty() || listName.isEmpty()) {
                continue;
            }
            if (name.equals(listName)) {
                return gid;
            }
        }
        for (JSONObject item : collections) {
            String gid = item.optString("global_collection_id", "");
            String listName = item.optString("name", "");
            if (!gid.isEmpty() && name != null && !name.isEmpty() && !listName.isEmpty()
                    && (listName.contains(name) || name.contains(listName))) {
                return gid;
            }
        }
        return "";
    }

    /**
     * 当前账号的全部云歌单（含「我喜欢」和收藏的歌单）。
     *
     * <p>接口按页返回，酷狗单页上限 100；这里翻页并去重，避免只导入第一页。</p>
     */
    public static List<JSONObject> getUserCollections() throws Exception {
        List<JSONObject> result = new ArrayList<>();
        if (getUserId().isEmpty() || getToken().isEmpty()) {
            return result;
        }
        Set<String> seen = new HashSet<>();
        final int pageSize = 100;
        for (int page = 1; page <= 50; page++) {
            JSONObject body = new JSONObject();
            body.put("userid", getUserId());
            body.put("token", getToken());
            body.put("total_ver", 979);
            body.put("type", 2);
            body.put("page", page);
            body.put("pagesize", pageSize);

            Map<String, String> params = new LinkedHashMap<>();
            params.put("plat", "1");
            params.put("userid", getUserId());
            params.put("token", getToken());
            JSONObject root = cloudRequest("/v7/get_all_list", CLOUD_LIST_ROUTER,
                    "POST", params, body, 15000);
            JSONObject data = root.optJSONObject("data");
            JSONArray info = data == null ? null : data.optJSONArray("info");
            if (info == null || info.length() == 0) {
                if (page == 1) {
                    Log.w(TAG, "酷狗账号歌单列表为空: " + root.optInt("error_code", -1));
                }
                break;
            }
            int before = result.size();
            for (int i = 0; i < info.length(); i++) {
                JSONObject item = info.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String gid = item.optString("global_collection_id", "");
                if (gid.isEmpty() || !seen.add(gid)) {
                    continue;
                }
                result.add(item);
            }
            int total = data.optInt("total", data.optInt("count", -1));
            if (info.length() < pageSize || result.size() == before
                    || (total > 0 && result.size() >= total)) {
                break;
            }
        }
        Log.i(TAG, "酷狗账号歌单共 " + result.size() + " 个");
        return result;
    }

    /** 云歌单的一页歌曲；返回 {@code data} 节点（含 songs / count / begin_idx）。 */
    public static JSONObject getCollectionSongsPage(String collectionId, int beginIdx,
                                                    int pageSize) throws Exception {
        if (collectionId == null || collectionId.isEmpty()) {
            return null;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("area_code", "1");
        params.put("begin_idx", String.valueOf(Math.max(0, beginIdx)));
        params.put("plat", "1");
        params.put("type", "1");
        params.put("mode", "1");
        params.put("personal_switch", "1");
        params.put("extend_fields", "abtags,hot_cmt,popularization");
        params.put("pagesize", String.valueOf(pageSize));
        params.put("global_collection_id", collectionId);
        JSONObject root = cloudRequest("/pubsongs/v2/get_other_list_file_nofilt", null,
                "GET", params, null, 20000);
        if (root.optInt("status", 0) == 0 && root.optInt("error_code", 0) != 0) {
            Log.w(TAG, "酷狗云歌单分页失败: " + root.optInt("error_code", -1));
            return null;
        }
        return root.optJSONObject("data");
    }

    /** 统一构造带 Android 签名的云接口请求；token 失效时抛异常。 */
    private static JSONObject cloudRequest(String path, String router, String method,
                                           Map<String, String> params, JSONObject body,
                                           int timeoutMs) throws Exception {
        String userId = getUserId();
        String token = getToken();
        if (userId.isEmpty() || token.isEmpty()) {
            throw new Exception("酷狗账号未登录");
        }
        Map<String, String> all = new LinkedHashMap<>();
        Map<String, String> cookieMap = CookieUtil.parse(cookie);
        String clienttime = String.valueOf(System.currentTimeMillis() / 1000L);
        all.put("dfid", CookieUtil.get(cookieMap, "dfid").isEmpty()
                ? "-" : CookieUtil.get(cookieMap, "dfid"));
        all.put("mid", CookieUtil.get(cookieMap, "KUGOU_API_MID").isEmpty()
                ? "-" : CookieUtil.get(cookieMap, "KUGOU_API_MID"));
        all.put("uuid", "-");
        all.put("appid", LITE_APP_ID);
        all.put("clientver", LITE_CLIENT_VER);
        all.put("clienttime", clienttime);
        all.put("token", token);
        all.put("userid", userId);
        if (params != null) {
            all.putAll(params);
        }
        String bodyText = body == null ? "" : body.toString();
        all.put("signature", androidSignature(all, bodyText));

        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", LITE_UA);
        headers.put("dfid", all.get("dfid"));
        headers.put("clienttime", clienttime);
        headers.put("mid", all.get("mid"));
        headers.put("kg-rc", "1");
        headers.put("kg-thash", "5d816a0");
        headers.put("kg-rec", "1");
        headers.put("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F");
        if (router != null && !router.isEmpty()) {
            headers.put("x-router", router);
        }
        String url = HttpClient.appendQuery(CLOUD_BASE + path, all);
        HttpClient.Response resp = HttpClient.request(url, method, headers,
                body == null ? null : bodyText, timeoutMs);
        if (resp.statusCode >= 400 || resp.body == null) {
            throw new Exception("酷狗云接口 HTTP " + resp.statusCode);
        }
        JSONObject root = asObject(HttpClient.parseJson(resp.body));
        if (root == null) {
            throw new Exception("酷狗云接口返回异常");
        }
        if (root.optInt("status", 0) == 0 && root.optInt("error_code", 0) != 0) {
            Log.w(TAG, "酷狗云接口失败 " + path + " error_code="
                    + root.optInt("error_code", -1));
        }
        return root;
    }

    /** 概念版 Android 签名：md5(salt + 按 key 排序的 k=v + body + salt)。 */
    private static String androidSignature(Map<String, String> params, String body) {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            sb.append(key).append('=').append(params.get(key));
        }
        return md5(ANDROID_SIGN_SALT + sb + (body == null ? "" : body)
                + ANDROID_SIGN_SALT);
    }

    /** 按关键词搜索，返回带三档（含母带）hash 的歌曲。 */
    public static List<Song> search(String keyword, int page, int pageSize) throws Exception {
        List<Song> list = new ArrayList<>();
        if (keyword == null || keyword.trim().isEmpty()) {
            return list;
        }
        Map<String, String> params = new HashMap<>();
        params.put("format", "json");
        params.put("keyword", keyword);
        params.put("page", String.valueOf(Math.max(1, page)));
        params.put("pagesize", String.valueOf(Math.max(1, pageSize)));
        params.put("showtype", "1");

        HttpClient.Response resp = HttpClient.request(
                HttpClient.appendQuery(SEARCH_API, params), "GET", browserHeaders(), null, 12000);
        if (resp.statusCode >= 400) {
            throw new Exception("酷狗搜索 HTTP " + resp.statusCode);
        }
        JSONObject root = asObject(HttpClient.parseJson(resp.body));
        JSONObject data = root == null ? null : root.optJSONObject("data");
        JSONArray info = data == null ? null : data.optJSONArray("info");
        if (info == null) {
            return list;
        }
        // 先解析移动端三档；母带映射按需合并
        for (int i = 0; i < info.length(); i++) {
            Song song = parseSong(info.optJSONObject(i));
            if (song != null) {
                list.add(song);
            }
        }
        mergeResTier(list, webResMap(keyword, pageSize));
        return list;
    }

    private static Song parseSong(JSONObject s) {
        if (s == null) {
            return null;
        }
        String hash128 = s.optString("hash", "");
        String name = s.optString("songname", "");
        if (hash128.isEmpty() || name.isEmpty()) {
            return null;
        }
        boolean free = payOk(s, "pay_type") && payOk(s, "price") && payOk(s, "privilege");

        String id = hash128;
        String ext = "";
        int size = 0;
        StringBuilder alts = new StringBuilder();
        appendAlt(alts, "128", hash128);

        if (free && tierOk(s, "sqhash", "sqfilesize")
                && payOk(s, "pay_type_sq") && payOk(s, "price_sq") && payOk(s, "sqprivilege")) {
            id = s.optString("sqhash", hash128);
            ext = "flac";
            size = s.optInt("sqfilesize", 0);
            appendAlt(alts, "sq", id);
        } else if (free && tierOk(s, "320hash", "320filesize")
                && payOk(s, "pay_type_320") && payOk(s, "price_320") && payOk(s, "320privilege")) {
            id = s.optString("320hash", hash128);
            ext = "mp3";
            size = s.optInt("320filesize", 0);
            appendAlt(alts, "320", id);
        } else if (free && s.optInt("filesize", 0) > 0) {
            ext = "mp3";
            size = s.optInt("filesize", 0);
        }
        // 备选档（即使当前选中的不是最高档，也把可下的档都记下来）
        if (s.optInt("320filesize", 0) > 0 && s.optString("320hash", "").length() > 0) {
            appendAlt(alts, "320", s.optString("320hash", ""));
        }
        if (s.optInt("sqfilesize", 0) > 0 && s.optString("sqhash", "").length() > 0) {
            appendAlt(alts, "sq", s.optString("sqhash", ""));
        }

        Song song = new Song(id, name, s.optString("singername", ""),
                s.optString("album_name", ""), s.optInt("duration", 0),
                cover(s), "kg");
        song.ext = ext;
        song.alts = alts.toString();
        song.sizeBytes = size;
        return song;
    }

    private static String cover(JSONObject s) {
        JSONObject trans = s.optJSONObject("trans_param");
        if (trans != null) {
            String union = trans.optString("union_cover", "");
            if (!union.isEmpty()) {
                return union.replace("{size}", "400").replace("\\/", "/");
            }
        }
        String albumId = s.optString("album_id", "");
        if (!albumId.isEmpty()) {
            return "http://imge.kugou.com/std/" + albumId + "_200.jpg";
        }
        return "";
    }

    private static boolean tierOk(JSONObject s, String hashKey, String sizeKey) {
        return s.optString(hashKey, "").length() > 0 && s.optInt(sizeKey, 0) > 0;
    }

    private static boolean payOk(JSONObject s, String key) {
        return s.optInt(key, 0) == 0;
    }

    private static void appendAlt(StringBuilder sb, String key, String hash) {
        if (hash == null || hash.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append(';');
        }
        sb.append(key).append(':').append(hash);
    }

    // ---------------- 歌词 ----------------

    private static final String LYRIC_SEARCH_API = "https://krcs.kugou.com/search";
    private static final String LYRIC_DOWNLOAD_API = "https://lyrics.kugou.com/download";

    private static final class LyricCandidate {
        String id = "";
        String accessKey = "";
        String song = "";
        String singer = "";
        long duration = 0;
        int type = 0; // 1=原词，2=翻译/其他
    }

    /**
     * 取酷狗歌词。hash 走 krcs 搜索（任一音质 hash 均可），再用
     * {@code lyrics.kugou.com/download} 下载（内容为 Base64 LRC）。
     */
    public static String lyric(String songId, String name, String singer, int durationSec) {
        String hash = songId == null ? "" : songId;
        if (hash.isEmpty() && isEmpty(name)) {
            return "";
        }
        String keyword = buildKeyword(name, singer);
        long durationMs = Math.max(0, durationSec) * 1000L;
        return findLyric(searchCandidates(hash, keyword, durationMs),
                name, singer, durationMs, 10000L);
    }

    /**
     * 跨平台兜底：用「歌手 - 歌名」搜酷狗歌词，并按标题/时长严格过滤，
     * 避免把别的版本的歌词贴到当前歌曲上。
     */
    public static String lyricByKeyword(String name, String singer, int durationSec) {
        if (isEmpty(name)) {
            return "";
        }
        String keyword = buildKeyword(name, singer);
        long durationMs = Math.max(0, durationSec) * 1000L;
        return findLyric(searchCandidates("", keyword, durationMs),
                name, singer, durationMs, 7000L);
    }

    /**
     * 从候选里挑歌词。优先原词（krctype != 2），没有再退到翻译候选；
     * 歌名/歌手/时长任何一项明显对不上都跳过，避免贴错歌词。
     */
    private static String findLyric(List<LyricCandidate> candidates, String name, String singer,
                                    long durationMs, long durationToleranceMs) {
        for (int pass = 0; pass < 2; pass++) {
            for (LyricCandidate c : candidates) {
                if (c.id.isEmpty() || c.accessKey.isEmpty()) {
                    continue;
                }
                if (pass == 0 && c.type == 2) {
                    continue;
                }
                if (pass == 1 && c.type != 2) {
                    continue;
                }
                if (!candidateMatches(c, name, singer, durationMs, durationToleranceMs)) {
                    continue;
                }
                String lrc = downloadLyric(c.id, c.accessKey);
                if (!lrc.isEmpty()) {
                    return lrc;
                }
            }
        }
        return "";
    }

    private static boolean candidateMatches(LyricCandidate c, String name, String singer,
                                            long durationMs, long durationToleranceMs) {
        if (!isEmpty(name) && !isEmpty(c.song) && !LyricMatch.titleMatches(c.song, name)) {
            return false;
        }
        if (!isEmpty(singer) && !isEmpty(c.singer) && !LyricMatch.artistMatches(singer, c.singer)) {
            return false;
        }
        if (durationMs > 0 && c.duration > 0
                && Math.abs(c.duration - durationMs) > durationToleranceMs) {
            return false;
        }
        return true;
    }

    private static List<LyricCandidate> searchCandidates(String hash, String keyword, long durationMs) {
        List<LyricCandidate> list = new ArrayList<>();
        try {
            Map<String, String> params = new HashMap<>();
            params.put("ver", "1");
            params.put("man", "yes");
            params.put("client", "mobi");
            params.put("keyword", keyword == null ? "" : keyword);
            params.put("duration", String.valueOf(Math.max(0, durationMs)));
            if (hash != null && !hash.isEmpty()) {
                params.put("hash", hash);
            }
            HttpClient.Response resp = HttpClient.request(
                    HttpClient.appendQuery(LYRIC_SEARCH_API, params),
                    "GET", browserHeaders(), null, 10000);
            if (resp.statusCode >= 400) {
                return list;
            }
            JSONObject root = asObject(HttpClient.parseJson(resp.body));
            JSONArray arr = root == null ? null : root.optJSONArray("candidates");
            if (arr == null) {
                return list;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                LyricCandidate c = new LyricCandidate();
                c.id = o.optString("id", "");
                c.accessKey = o.optString("accesskey", "");
                c.song = o.optString("song", "");
                c.singer = o.optString("singer", "");
                c.duration = o.optLong("duration", 0);
                c.type = o.optInt("krctype", 0);
                if (!c.id.isEmpty() && !c.accessKey.isEmpty()) {
                    list.add(c);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "酷狗歌词搜索失败: " + e.getMessage());
        }
        return list;
    }

    private static String downloadLyric(String id, String accessKey) {
        try {
            Map<String, String> params = new HashMap<>();
            params.put("ver", "1");
            params.put("client", "pc");
            params.put("id", id);
            params.put("accesskey", accessKey);
            params.put("fmt", "lrc");
            params.put("charset", "utf8");
            HttpClient.Response resp = HttpClient.request(
                    HttpClient.appendQuery(LYRIC_DOWNLOAD_API, params),
                    "GET", browserHeaders(), null, 10000);
            if (resp.statusCode >= 400) {
                return "";
            }
            JSONObject root = asObject(HttpClient.parseJson(resp.body));
            String content = root == null ? "" : root.optString("content", "");
            String lrc = LyricUtil.decodeMaybeBase64(content);
            return LyricUtil.hasTimedLine(lrc) ? lrc : "";
        } catch (Exception e) {
            Log.w(TAG, "酷狗歌词下载失败: " + e.getMessage());
            return "";
        }
    }

    private static String buildKeyword(String name, String singer) {
        String n = name == null ? "" : name.trim();
        String s = singer == null ? "" : singer.trim();
        if (s.isEmpty()) {
            return n;
        }
        if (n.isEmpty()) {
            return s;
        }
        return s + " - " + n;
    }

    private static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
    }

    // ---------------- 母带（Res）档 ----------------

    /** Web 搜索补母带档；失败一律返回空表，绝不影响主结果。 */
    private static Map<String, String[]> webResMap(String keyword, int pageSize) {
        Map<String, String[]> out = new HashMap<>();
        try {
            Map<String, String> params = new HashMap<>();
            params.put("format", "json");
            params.put("keyword", keyword);
            params.put("platform", "WebFilter");
            params.put("page", "1");
            params.put("pagesize", String.valueOf(Math.max(1, pageSize)));
            HttpClient.Response resp = HttpClient.request(
                    HttpClient.appendQuery(WEB_SEARCH_API, params), "GET", browserHeaders(), null, 12000);
            if (resp.statusCode >= 400) {
                return out;
            }
            JSONObject root = asObject(HttpClient.parseJson(resp.body));
            JSONObject data = root == null ? null : root.optJSONObject("data");
            JSONArray lists = data == null ? null : data.optJSONArray("lists");
            if (lists == null) {
                return out;
            }
            for (int i = 0; i < lists.length(); i++) {
                JSONObject item = lists.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String resHash = item.optString("ResFileHash", "");
                int resSize = item.optInt("ResFileSize", 0);
                if (resHash.isEmpty() || resSize <= 0) {
                    continue;
                }
                String[] value = {resHash, String.valueOf(resSize)};
                putKey(out, item.optString("FileHash", ""), value);
                putKey(out, item.optString("HQFileHash", ""), value);
                putKey(out, item.optString("SQFileHash", ""), value);
            }
        } catch (Exception e) {
            Log.w(TAG, "酷狗母带档获取失败: " + e.getMessage());
        }
        return out;
    }

    private static void putKey(Map<String, String[]> map, String hash, String[] value) {
        if (hash != null && !hash.isEmpty()) {
            map.put(hash.toUpperCase(Locale.US), value);
        }
    }

    private static void mergeResTier(List<Song> songs, Map<String, String[]> webMap) {
        if (webMap.isEmpty()) {
            return;
        }
        for (Song song : songs) {
            String[] res = webMap.get(song.id.toUpperCase(Locale.US));
            if (res == null) {
                // alts 里的 sq / 320 hash 也可能对上 Web 的 FileHash
                for (String part : song.alts.split(";")) {
                    int colon = part.indexOf(':');
                    if (colon > 0) {
                        res = webMap.get(part.substring(colon + 1).toUpperCase(Locale.US));
                        if (res != null) {
                            break;
                        }
                    }
                }
            }
            if (res == null || res.length < 2) {
                continue;
            }
            int resSize = parseInt(res[1]);
            if (resSize <= 0) {
                continue;
            }
            // 只升级本来就“可下”的行；且只在母带更大时替换（防止档位倒挂）
            if (song.ext == null || song.ext.isEmpty()) {
                continue;
            }
            if (resSize <= song.sizeBytes) {
                continue;
            }
            song.id = res[0];
            song.ext = "flac";
            song.sizeBytes = resSize;
            song.alts = song.alts.isEmpty()
                    ? "res:" + res[0]
                    : song.alts + ";res:" + res[0];
        }
    }

    // ---------------- 取直链 ----------------

    /**
     * 取酷狗直链。quality 仅是偏好：会优先用对应档的 hash，缺失时退回当前最佳档。
     * 返回空串表示该曲付费/无权限/已下架。
     */
    public static String directUrl(String songId, String alts, String quality) {
        String hash = pickHash(songId, alts, quality);
        if (hash == null || hash.isEmpty()) {
            return "";
        }
        String url = cdnUrl(hash);
        try {
            HttpClient.Response resp = HttpClient.request(url, "GET", browserHeaders(), null, 15000);
            if (resp.statusCode >= 400) {
                return "";
            }
            JSONObject d = asObject(HttpClient.parseJson(resp.body));
            if (d == null || d.optInt("status", -1) != 1) {
                return "";
            }
            JSONArray urls = d.optJSONArray("mp3Url");
            if (urls == null) {
                return "";
            }
            for (int i = 0; i < urls.length(); i++) {
                String link = urls.optString(i, "");
                if (!link.isEmpty()) {
                    return preferPlainCdn(link);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "酷狗取链失败: " + e.getMessage());
        }
        return "";
    }

    /** 按音质偏好从 alts 里挑 hash；缺失时退回当前最佳档。 */
    public static String pickHash(String songId, String alts, String quality) {
        Map<String, String> map = new HashMap<>();
        if (alts != null) {
            for (String part : alts.split(";")) {
                int colon = part.indexOf(':');
                if (colon > 0) {
                    map.put(part.substring(0, colon), part.substring(colon + 1));
                }
            }
        }
        String q = quality == null ? "320k" : quality.toLowerCase(Locale.US);
        String[] order;
        if (q.contains("flac") || q.contains("24") || q.contains("hires")
                || q.contains("master") || q.contains("atmos")) {
            order = new String[]{"res", "sq", "320", "128"};
        } else if ("128k".equals(q)) {
            order = new String[]{"128", "320", "sq", "res"};
        } else if ("192k".equals(q)) {
            order = new String[]{"320", "sq", "128", "res"};
        } else {
            order = new String[]{"320", "sq", "128", "res"};
        }
        for (String key : order) {
            String hash = map.get(key);
            if (hash != null && !hash.isEmpty()) {
                return hash;
            }
        }
        return songId == null ? "" : songId;
    }

    /** 长青SVIP v1.2 取链。rid 必须是 hash：按音质偏好从 {@code alts} 里挑，缺档时退回当前最佳档。 */
    public static String changqingVipUrl(String songId, String alts, String quality) throws Exception {
        String hash = pickHash(songId, alts, quality);
        if (hash == null || hash.isEmpty()) {
            throw new Exception("长青 v1.2 缺少酷狗 hash");
        }
        return ChangqingVipApi.fetch("kg", hash, quality);
    }

    public static String cdnUrl(String hash) {
        return CDN_API + "?cdnBackup=1&behavior=download&pid=1&cmd=21&appid=1001&hash="
                + hash + "&key=" + md5(hash + "kgcloudv2");
    }

    /** 第三方 302 兜底（api.baka.plus/meting）；只读取 Location，不下载音频。 */
    public static String metingUrl(String hash, String quality) {
        String[] brs = quality != null && quality.toLowerCase(Locale.US).contains("flac")
                ? new String[]{"999000", "2000"}
                : new String[]{"2000", "999000"};
        for (String br : brs) {
            try {
                String api = "https://api.baka.plus/meting/?server=kugou&type=url&id="
                        + hash + "&br=" + br;
                String loc = HttpClient.redirectLocation(api, browserHeaders(), 10000);
                if (loc != null && loc.startsWith("http")) {
                    return preferPlainCdn(loc);
                }
            } catch (Exception e) {
                Log.w(TAG, "酷狗 baka 兜底失败: " + e.getMessage());
            }
        }
        return "";
    }

    /**
     * 酷狗第三方兜底常回 {@code fs.youthandroid*.kugou.com}，该 CDN 的证书是
     * {@code default.chinanetcenter.com}（主机名不匹配）⇒ Android 校验必挂。
     * 酷狗 CDN 同时支持 http，这里直接降成 http，避免下载/校验阶段的 TLS 失败。
     */
    private static String preferPlainCdn(String url) {
        if (url.startsWith("https://") && url.toLowerCase(Locale.US).contains(".kugou.com")) {
            return "http://" + url.substring("https://".length());
        }
        return url;
    }

    // ---------------- 工具 ----------------

    private static Map<String, String> browserHeaders() {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", UA);
        if (!cookie.isEmpty()) {
            h.put("Cookie", cookie);
        }
        return h;
    }

    private static JSONObject asObject(Object o) {
        return o instanceof JSONObject ? (JSONObject) o : null;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 0;
        }
    }

    private static String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
