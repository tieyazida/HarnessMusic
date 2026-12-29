package com.tieyazida.claudemusic.api;

import android.util.Log;

import com.tieyazida.claudemusic.model.LyricLine;
import com.tieyazida.claudemusic.model.SearchResult;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.util.CookieUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 聚合音源引擎 —— 将「全豆要[聚合音源] v4.1」脚本逻辑移植为 Java。
 * 聚合 星海 / 溯音 / 长青 / 念心 / 汽水VIP，多链路自动回退。
 *
 * 说明：原脚本中的 Huibq / 聆川 两个源因常量（HUIBQ_API / LINGCHUAN_API）在原始
 * 文本中缺失，故此处跳过，回退链为：星海 → 溯音(按平台) → 长青SVIP → 念心SVIP。
 */
public final class MusicSourceEngine {

    private static final String TAG = "MusicSourceEngine";

    /** 整条 fallback 链都失败过的平台，短时间内不再尝试，避免每首歌都在死源上白等好几秒。 */
    private static final Map<String, Long> DEAD_SOURCES = new ConcurrentHashMap<>();
    /** 平台连续失败次数：单个歌曲取链失败不足以说明平台挂了，连续两首才冷却。 */
    private static final Map<String, Integer> SOURCE_FAIL_STREAK = new ConcurrentHashMap<>();
    private static final long DEAD_SOURCE_TTL_MS = 180_000L;

    // ---------------- 常量 ----------------
    private static final long CACHE_TTL_MS = 21600000L;
    private static final int CACHE_MAX_SIZE = 500;
    private static final Pattern HTTP_URL_REGEX = Pattern.compile("^https?://", Pattern.CASE_INSENSITIVE);

    public static final String DEFAULT_QUALITY = "320k";

    private static final String XINGHAI_MAIN_API =
            "https://music-api.gdstudio.xyz/api.php?use_xbridge3=true&loader_name=forest"
                    + "&need_sec_link=1&sec_link_scene=im&theme=light";
    private static final String XINGHAI_BACKUP_API = "https://music-dl.sayqz.com/api/";
    private static final String SUYIN_QQ_API = "https://oiapi.net/api/QQ_Music";
    private static final String SUYIN_QQ_KEY = "oiapi-ef6133b7-ac2f-dc7d-878c-d3e207a82575";
    private static final String SUYIN_163_API = "https://oiapi.net/api/Music_163";
    private static final String SUYIN_KUWO_API = "https://oiapi.net/api/Kuwo";
    private static final String SUYIN_MIGU_API = "https://api.xcvts.cn/api/music/migu";
    // 替换原来的 CHANGQING_URL_TEMPLATES
    private static final String CHANGQING_API_V2 = "https://api.vsaa.cn/api/music.changqing.vip";
    // 长青SVIP音源 v1.2.0（二改修复版）反混淆后还原出的取链接口在 ChangqingVipApi，
    // 由 QQMusicApi.changqingVipUrl / KugouApi.changqingVipUrl 负责 ID 归一化后调用

    private static final Map<String, String> CHANGQING_URL_TEMPLATES = new HashMap<String, String>() {{
        put("tx", "http://175.27.166.236/kgqq/qq.php?type=mp3&id={id}&level={level}");
        put("wy", "http://175.27.166.236/wy/wy.php?type=mp3&id={id}&level={level}");
        put("kw", "https://musicapi.haitangw.net/music/kw.php?type=mp3&id={id}&level={level}");
        put("kg", "https://music.haitangw.cc/kgqq/kg.php?type=mp3&id={id}&level={level}");
        put("mg", "https://music.haitangw.cc/musicapi/mg.php?type=mp3&id={id}&level={level}");
    }};

    private static final Map<String, String> NIANXIN_URL_TEMPLATES = new HashMap<String, String>() {{
        put("tx", "https://music.nxinxz.com/kgqq/tx.php?id={id}&level={level}&type=mp3");
        put("wy", "http://music.nxinxz.com/wy.php?id={id}&level={level}&type=mp3");
        put("kw", "http://music.nxinxz.com/kw.php?id={id}&level={level}&type=mp3");
        put("kg", "https://music.nxinxz.com/kgqq/kg.php?id={id}&level={level}&type=mp3");
        put("mg", "http://music.nxinxz.com/mg.php?id={id}&level={level}&type=mp3");
    }};

    private static final String QISHUI_API_HTTPS = "https://api.vsaa.cn/api/music.qishui.vip";

    /** 网易云 MUSIC_U 登录 Cookie，用于 v6 歌单接口（导入歌单）。 */
    public static final String NETEASE_MUSIC_U =
            "";
    private static final String QISHUI_API_HTTP = "http://api.vsaa.cn/api/music.qishui.vip";
    private static final String QISHUI_PROXY_API = "https://proxy.qishui.vsaa.cn/qishui/proxy";

    private static final String[] QUALITY_ORDER = {"flac24bit", "flac", "320k", "192k", "128k"};

    private static final Map<String, String[]> PLATFORM_QUALITIES = new HashMap<String, String[]>() {{
        put("wy", new String[]{"24bit", "flac", "320k", "192k", "128k"});
        put("tx", new String[]{"24bit", "flac", "320k", "192k", "128k"});
        put("kw", new String[]{"24bit", "flac", "320k", "192k", "128k"});
        put("kg", new String[]{"24bit", "flac", "320k", "192k", "128k"});
        put("mg", new String[]{"24bit", "flac", "320k", "192k", "128k"});
    }};

    private static final Map<String, String> PLATFORM_TO_XINGHAI = new HashMap<String, String>() {{
        put("wy", "netease");
        put("tx", "tencent");
        put("kw", "kuwo");
        put("kg", "kugou");
        put("mg", "migu");
    }};

    private static final Map<String, String> QUALITY_TO_BR = new HashMap<String, String>() {{
        put("128k", "128");
        put("192k", "192");
        put("320k", "320");
        put("flac", "740");
        put("flac24bit", "999");
        put("24bit", "999");
    }};

    private static final Map<String, String> PLATFORM_TO_XINGHAI_BACKUP = new HashMap<String, String>() {{
        put("wy", "netease");
        put("tx", "qq");
        put("kw", "kuwo");
    }};

    private static final Map<String, Integer> QUALITY_TO_SUYIN_QQ_BR = new HashMap<String, Integer>() {{
        put("128k", 7);
        put("320k", 5);
        put("flac", 4);
        put("hires", 3);
        put("atmos", 2);
        put("master", 1);
        put("24bit", 1);
    }};

    private static final Map<String, Integer> QUALITY_TO_KUWO_BR = new HashMap<String, Integer>() {{
        put("flac", 1);
        put("320k", 5);
        put("128k", 7);
        put("24bit", 1);
    }};

    private static final Set<String> HIRES_QUALITY_SET =
            new HashSet<>(Arrays.asList("24bit", "flac", "flac24bit", "hires", "master", "atmos"));

    // ---------------- URL 缓存 ----------------
    private static final Map<String, CacheEntry> URL_CACHE =
            Collections.synchronizedMap(new LinkedHashMap<String, CacheEntry>());

    private static final Map<String, String> LYRIC_CACHE =
            Collections.synchronizedMap(new LinkedHashMap<String, String>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 100;
                }
            });

    private static final class CacheEntry {
        final String url;
        final long ts;

        CacheEntry(String url) {
            this.url = url;
            this.ts = System.currentTimeMillis();
        }
    }

    // ---------------- 内部类型 ----------------
    private static final class QQId {
        final String type; // "mid" | "songid"
        final String value;

        QQId(String type, String value) {
            this.type = type;
            this.value = value;
        }
    }

    private static final class Keyword {
        final String keyword;
        final boolean strict;

        Keyword(String keyword, boolean strict) {
            this.keyword = keyword;
            this.strict = strict;
        }
    }

    private interface Handler {
        String name();

        String call(String platform, String songId, String quality, Song song) throws Exception;
    }

    /** 实际取到的播放链接与来源（跨源兜底后 source 可能不同于原歌曲）。 */
    public static final class PlayUrlResult {
        public final String url;
        public final String source;

        PlayUrlResult(String url, String source) {
            this.url = url;
            this.source = source;
        }
    }

    private MusicSourceEngine() {
    }

    // ================= 对外公开接口 =================

    /** 搜索：优先网易云官方搜索，再星海(网易云)，最后汽水VIP。 */
    public static SearchResult search(String keyword, int page, int pageSize) throws Exception {
        if (keyword == null || keyword.trim().isEmpty()) {
            return new SearchResult(new ArrayList<Song>(), true, 0);
        }
        // 1) 网易云官方搜索
        try {
            List<Song> list = searchViaNetease163(keyword, page, pageSize);
            if (!list.isEmpty()) {
                return new SearchResult(list, list.size() < pageSize, list.size());
            }
        } catch (Exception e) {
            Log.w(TAG, "网易云搜索失败: " + e.getMessage());
        }
        // 2) 星海(网易云)
        try {
            List<Song> list = searchViaXinghai(keyword, page, pageSize);
            if (!list.isEmpty()) {
                return new SearchResult(list, list.size() < pageSize, list.size());
            }
        } catch (Exception e) {
            Log.w(TAG, "星海搜索失败: " + e.getMessage());
        }
        // 3) 回退汽水VIP
        Object res = httpGetWithFallback(QISHUI_API_HTTPS, params(
                "act", "search",
                "keywords", keyword,
                "page", String.valueOf(page),
                "pagesize", String.valueOf(pageSize),
                "type", "music"), 15000);
        if (!(res instanceof JSONObject) && !(res instanceof JSONArray)) {
            String snippet = res == null ? "空" : String.valueOf(res);
            if (snippet.length() > 160) {
                snippet = snippet.substring(0, 160) + "...";
            }
            throw new Exception("搜索接口返回异常: " + snippet);
        }
        JSONObject j = toJsonObject(res);
        JSONObject data = j != null ? j.optJSONObject("data") : null;
        JSONArray lists = data != null ? data.optJSONArray("lists") : null;
        List<Song> list = new ArrayList<>();
        if (lists != null) {
            for (int i = 0; i < lists.length(); i++) {
                JSONObject raw = lists.optJSONObject(i);
                if (raw != null) {
                    list.add(normalizeSongInfo(raw));
                }
            }
        }
        int total = data != null ? data.optInt("total", list.size()) : list.size();
        boolean isEnd = list.size() < pageSize;
        return new SearchResult(list, isEnd, total);
    }

    /** 按指定平台搜索：wy=网易云，tx=QQ音乐，kg=酷狗音乐。 */
    public static SearchResult search(String keyword, int page, int pageSize, String source) throws Exception {
        if (source == null || source.isEmpty() || "wy".equals(source)) {
            return search(keyword, page, pageSize);
        }
        List<Song> list;
        if ("tx".equals(source)) {
            list = searchViaQQ(keyword, page, pageSize);
        } else if ("kg".equals(source)) {
            list = searchViaKugou(keyword, page, pageSize);
        } else if ("kw".equals(source)) {
            list = searchViaKuwo(keyword, page, pageSize);
        } else {
            return search(keyword, page, pageSize);
        }
        return new SearchResult(list, list.size() < pageSize, list.size());
    }

    /** QQ音乐搜索：官方 musicu.fcg（带 QIMEI36）→ 老接口兜底。 */
    private static List<Song> searchViaQQ(String keyword, int page, int pageSize) throws Exception {
        try {
            List<Song> list = QQMusicApi.search(keyword, page, pageSize);
            if (!list.isEmpty()) {
                return list;
            }
        } catch (Exception e) {
            Log.w(TAG, "QQ 官方搜索失败: " + e.getMessage());
        }
        return searchViaQQLegacy(keyword, page, pageSize);
    }

    /** 老版 QQ 搜索（c.y.qq.com client_search_cp），在官方接口被限流时兜底。 */
    private static List<Song> searchViaQQLegacy(String keyword, int page, int pageSize) throws Exception {
        Object res = HttpClient.getJson("https://c.y.qq.com/soso/fcgi-bin/client_search_cp", params(
                "w", keyword,
                "p", String.valueOf(page),
                "n", String.valueOf(pageSize),
                "format", "json",
                "cr", "1",
                "new_json", "1"), 8000);
        JSONObject root = toJsonObject(res);
        JSONObject data = root != null ? root.optJSONObject("data") : null;
        JSONObject song = data != null ? data.optJSONObject("song") : null;
        JSONArray arr = song != null ? song.optJSONArray("list") : null;
        List<Song> list = new ArrayList<>();
        if (arr != null) {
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
                        if (sg != null) {
                            String n = sg.optString("name", "");
                            if (!n.isEmpty()) {
                                if (singer.length() > 0) {
                                    singer.append(" / ");
                                }
                                singer.append(n);
                            }
                        }
                    }
                }
                String album = "";
                String albumMid = "";
                JSONObject alb = raw.optJSONObject("album");
                if (alb != null) {
                    album = alb.optString("name", "");
                    albumMid = alb.optString("mid", "");
                }
                int duration = raw.optInt("interval", 0);
                String pic = albumMid.isEmpty() ? ""
                        : "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                Song txSong = new Song(mid, name, singer.toString(), album, duration, pic, "tx");
                // QQ 音乐 payplay=1 表示付费（VIP/数字专辑）
                txSong.vip = raw.optInt("payplay", 0) == 1;
                list.add(txSong);
            }
        }
        return list;
    }

    /** 酷狗搜索：官方 mobilecdn（含无损/母带档），失败再走老接口。 */
    private static List<Song> searchViaKugou(String keyword, int page, int pageSize) throws Exception {
        try {
            List<Song> list = KugouApi.search(keyword, page, pageSize);
            if (!list.isEmpty()) {
                return list;
            }
        } catch (Exception e) {
            Log.w(TAG, "酷狗官方搜索失败: " + e.getMessage());
        }
        return searchViaKugouLegacy(keyword, page, pageSize);
    }

    /** 老版酷狗搜索（mobilecdn，仅 128k 信息）。 */
    private static List<Song> searchViaKugouLegacy(String keyword, int page, int pageSize) throws Exception {
        Object res = HttpClient.getJson("http://mobilecdn.kugou.com/api/v3/search/song", params(
                "format", "json",
                "keyword", keyword,
                "page", String.valueOf(page),
                "pagesize", String.valueOf(pageSize),
                "showtype", "1"), 8000);
        JSONObject root = toJsonObject(res);
        JSONObject data = root != null ? root.optJSONObject("data") : null;
        JSONArray arr = data != null ? data.optJSONArray("info") : null;
        List<Song> list = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject raw = arr.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String hash = raw.optString("hash", "");
                String name = raw.optString("songname", "");
                if (hash.isEmpty() || name.isEmpty()) {
                    continue;
                }
                String singer = raw.optString("singername", "");
                String album = raw.optString("album_name", "");
                int duration = raw.optInt("duration", 0);
                if (duration <= 0) {
                    duration = raw.optInt("timelength", 0);
                }
                String albumId = raw.optString("album_id", "");
                String pic = albumId.isEmpty() ? ""
                        : "http://imge.kugou.com/std/" + albumId + "_200.jpg";
                list.add(new Song(hash, name, singer, album, duration, pic, "kg"));
            }
        }
        return list;
    }

    /** 酷我搜索：官方 search.kuwo.cn（mobi=1 返回标准 JSON），失败再走老接口。 */
    private static List<Song> searchViaKuwo(String keyword, int page, int pageSize) throws Exception {
        try {
            List<Song> list = KuwoApi.search(keyword, page, pageSize);
            if (!list.isEmpty()) {
                return list;
            }
        } catch (Exception e) {
            Log.w(TAG, "酷我官方搜索失败: " + e.getMessage());
        }
        return searchViaKuwoLegacy(keyword, page, pageSize);
    }

    /** 老版酷我搜索（search.kuwo.cn/r.s）。 */
    private static List<Song> searchViaKuwoLegacy(String keyword, int page, int pageSize) throws Exception {
        Object res = HttpClient.getJson("http://search.kuwo.cn/r.s", params(
                "client", "kt",
                "all", keyword,
                "pn", String.valueOf(page - 1),
                "rn", String.valueOf(pageSize),
                "ft", "music",
                "rformat", "json",
                "encoding", "utf8"), 8000);
        JSONObject root = toJsonObject(res);
        JSONArray arr = root != null ? root.optJSONArray("abslist") : null;
        List<Song> list = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject raw = arr.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String musicRid = raw.optString("MUSICRID", "");
                String name = raw.optString("SONGNAME", "");
                if (musicRid.isEmpty() || name.isEmpty()) {
                    continue;
                }
                String rid = musicRid.startsWith("MUSIC_") ? musicRid.substring(6) : musicRid;
                String singer = raw.optString("ARTIST", "");
                String album = raw.optString("ALBUM", "");
                int duration = raw.optInt("DURATION", 0);
                String pic = raw.optString("web_albumpic_short", "");
                if (!pic.isEmpty() && !pic.startsWith("http")) {
                    pic = "https://img1.kuwo.cn/star/albumcover/" + pic;
                }
                list.add(new Song(rid, name, singer, album, duration, pic, "kw"));
            }
        }
        return list;
    }

    /** 导入网易云歌单：v6 取 trackIds（全部），再批量取歌曲详情。 */
    public static PlaylistInfo getNeteasePlaylist(long id, String token) throws Exception {
        Map<String, String> headers = neteaseHeaders(token);
        // 1) 歌单信息 + trackIds
        HttpClient.Response r1 = HttpClient.request(
                "https://music.163.com/api/v6/playlist/detail?id=" + id, "GET", headers, null, 10000);
        if (r1.statusCode >= 400) {
            throw new Exception("歌单接口异常 HTTP " + r1.statusCode);
        }
        JSONObject root = toJsonObject(HttpClient.parseJson(r1.body));
        JSONObject playlist = root != null ? root.optJSONObject("playlist") : null;
        if (playlist == null) {
            throw new Exception("歌单不存在或需要登录");
        }
        String name = playlist.optString("name", "");
        JSONArray trackIds = playlist.optJSONArray("trackIds");
        List<Long> ids = new ArrayList<>();
        if (trackIds != null) {
            for (int i = 0; i < trackIds.length(); i++) {
                JSONObject t = trackIds.optJSONObject(i);
                if (t != null) {
                    long sid = t.optLong("id", 0);
                    if (sid > 0) {
                        ids.add(sid);
                    }
                }
            }
        }
        Log.d(TAG, "歌单[" + id + "] trackIds 原始长度=" + (trackIds == null ? 0 : trackIds.length())
                + "，有效 ids 数量=" + ids.size()
                + "，歌单名=" + name);

        if (ids.isEmpty()) {
            return new PlaylistInfo(name, new ArrayList<Song>());
        }

        // 2) 分批请求歌曲详情（含封面），避免单次 URL 过长或接口截断
        final int batchSize = 150;
        List<Song> songs = new ArrayList<>();
        for (int start = 0; start < ids.size(); start += batchSize) {
            int end = Math.min(start + batchSize, ids.size());
            List<Long> batch = ids.subList(start, end);

            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < batch.size(); i++) {
                if (i > 0) {
                    sb.append(",");
                }
                sb.append(batch.get(i));
            }
            sb.append("]");

            HttpClient.Response r2 = HttpClient.request(
                    "https://music.163.com/api/song/detail?ids=" + enc(sb.toString()),
                    "GET", headers, null, 10000);
            if (r2.statusCode >= 400) {
                Log.w(TAG, "song/detail 批次 [" + start + "," + end + ") 异常 HTTP " + r2.statusCode);
                continue;
            }
            JSONObject detail = toJsonObject(HttpClient.parseJson(r2.body));
            JSONArray songsArr = detail != null ? detail.optJSONArray("songs") : null;
            int got = songsArr == null ? 0 : songsArr.length();
            Log.d(TAG, "song/detail 批次 [" + start + "," + end + ") 请求 " + batch.size()
                    + " 首，返回 " + got + " 首");
            if (songsArr != null) {
                for (int i = 0; i < songsArr.length(); i++) {
                    JSONObject raw = songsArr.optJSONObject(i);
                    if (raw == null) {
                        continue;
                    }
                    Song s = songFromNetease(raw);
                    if (s != null) {
                        songs.add(s);
                    }
                }
            }
        }
        Log.d(TAG, "歌单[" + id + "] 合并后歌曲总数=" + songs.size());
        return new PlaylistInfo(name, songs);
    }
    private static Map<String, String> neteaseHeaders(String token) {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
        headers.put("Referer", "https://music.163.com/");
        String t = (token == null || token.trim().isEmpty()) ? NETEASE_MUSIC_U : token.trim();
        headers.put("Cookie", "MUSIC_U=" + t);
        return headers;
    }

    /** 歌单导入结果。 */
    public static final class PlaylistInfo {
        public final String name;
        public final List<Song> songs;
        /** qq / kugou / netease；空表示未知。 */
        public final String source;
        /** 歌单标注的总曲目数（可能大于实际导入数）。 */
        public final int total;
        /** 是否只导入了部分曲目（酷狗分享页有 10 首上限）。 */
        public final boolean partial;
        /** 给用户看的补充说明（可为空）。 */
        public final String note;

        public PlaylistInfo(String name, List<Song> songs) {
            this(name, songs, "", songs == null ? 0 : songs.size(), false, "");
        }

        public PlaylistInfo(String name, List<Song> songs, String source, int total,
                            boolean partial, String note) {
            this.name = name == null ? "" : name;
            this.songs = songs == null ? new ArrayList<Song>() : songs;
            this.source = source == null ? "" : source;
            this.total = total;
            this.partial = partial;
            this.note = note == null ? "" : note;
        }
    }

    /** 当前登录账号里的一个歌单（只含元数据，导入时再拉取歌曲）。 */
    public static final class AccountPlaylist {
        public final String name;
        /** 与 PlaylistInfo.source 一致：netease / kugou / qq。 */
        public final String source;
        /** 平台歌单 ID：网易云数字 ID、酷狗 global_collection_id、QQ disstid。 */
        public final String id;
        /** 平台标注的曲目数，未知为 0。 */
        public final int total;

        public AccountPlaylist(String name, String source, String id, int total) {
            this.name = name == null ? "" : name;
            this.source = source == null ? "" : source;
            this.id = id == null ? "" : id;
            this.total = Math.max(0, total);
        }
    }

    /**
     * 列出当前登录账号的全部歌单（含「我喜欢」与收藏的歌单）。
     *
     * @param source 登录平台：netease / kugou / qqmusic
     * @param cookie 账号 Cookie（AccountStore 保存的完整 Cookie 串）
     * @param userId 平台用户 ID（网易云 uid / QQ 号）
     */
    public static List<AccountPlaylist> getAccountPlaylists(String source, String cookie,
                                                            String userId) throws Exception {
        String platform = source == null ? "" : source.trim();
        if ("netease".equals(platform)) {
            return getNeteaseAccountPlaylists(cookie, userId);
        }
        if ("kugou".equals(platform)) {
            return getKugouAccountPlaylists();
        }
        if ("qqmusic".equals(platform) || "qq".equals(platform)) {
            return getQQAccountPlaylists(cookie, userId);
        }
        throw new Exception("暂不支持导入该平台的账号歌单");
    }

    /** 按账号歌单元数据拉取完整歌曲。 */
    public static PlaylistInfo getAccountPlaylist(AccountPlaylist playlist, String cookie,
                                                  String userId) throws Exception {
        if (playlist == null || playlist.id.isEmpty()) {
            throw new Exception("歌单信息不完整");
        }
        if ("netease".equals(playlist.source)) {
            String token = neteaseTokenFromCookie(cookie);
            long id;
            try {
                id = Long.parseLong(playlist.id);
            } catch (Exception e) {
                throw new Exception("网易云歌单 ID 无效");
            }
            return getNeteasePlaylist(id, token);
        }
        if ("kugou".equals(playlist.source)) {
            return getKugouCollectionPlaylist(playlist.name, playlist.id, playlist.total);
        }
        if ("qq".equals(playlist.source)) {
            // 私密歌单和「我喜欢」必须带登录 Cookie，否则接口只返回 privacy dir。
            return getQQPlaylist(playlist.id, cookie);
        }
        throw new Exception("暂不支持导入该平台的账号歌单");
    }

    private static List<AccountPlaylist> getNeteaseAccountPlaylists(String cookie, String userId)
            throws Exception {
        String token = neteaseTokenFromCookie(cookie);
        if (token.isEmpty()) {
            throw new Exception("网易云登录状态已失效，请重新登录");
        }
        String uid = userId == null ? "" : userId.trim();
        if (uid.isEmpty()) {
            throw new Exception("网易云账号信息不完整，请重新登录");
        }
        List<AccountPlaylist> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, String> headers = neteaseHeaders(token);
        int offset = 0;
        for (int page = 0; page < 50; page++) {
            String url = "https://music.163.com/api/user/playlist?uid=" + enc(uid)
                    + "&limit=100&offset=" + offset;
            HttpClient.Response resp = HttpClient.request(url, "GET", headers, null, 15000);
            if (resp.statusCode >= 400) {
                throw new Exception("网易云账号歌单接口 HTTP " + resp.statusCode);
            }
            JSONObject root = toJsonObject(HttpClient.parseJson(resp.body));
            JSONArray arr = root == null ? null : root.optJSONArray("playlist");
            if (arr == null || arr.length() == 0) {
                break;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String id = item.optString("id", "");
                if (id.isEmpty() || !seen.add(id)) {
                    continue;
                }
                String name = item.optString("name", "");
                result.add(new AccountPlaylist(name, "netease", id,
                        item.optInt("trackCount", 0)));
            }
            offset += arr.length();
            boolean more = root.optBoolean("more", false);
            if (!more || arr.length() < 100) {
                break;
            }
        }
        Log.i(TAG, "网易云账号歌单共 " + result.size() + " 个");
        return result;
    }

    private static List<AccountPlaylist> getKugouAccountPlaylists() throws Exception {
        if (KugouApi.getUserId().isEmpty() || KugouApi.getToken().isEmpty()) {
            throw new Exception("酷狗登录状态已失效，请重新登录");
        }
        List<AccountPlaylist> result = new ArrayList<>();
        for (JSONObject item : KugouApi.getUserCollections()) {
            String id = item.optString("global_collection_id", "");
            if (id.isEmpty()) {
                continue;
            }
            String name = firstNonEmpty(item.optString("name", ""),
                    item.optString("listname", ""));
            int total = firstPositiveInt(item, "song_count", "songcount", "count",
                    "total", "song_num");
            result.add(new AccountPlaylist(name, "kugou", id, total));
        }
        Log.i(TAG, "酷狗账号歌单共 " + result.size() + " 个");
        return result;
    }

    /** QQ 音乐：创建的歌单（含「我喜欢」）+ 收藏的歌单。 */
    private static List<AccountPlaylist> getQQAccountPlaylists(String cookie, String userId)
            throws Exception {
        // 旧版本把个人主页里的 creator.uin（可能是 0）存成了 userId，
        // 因此优先从 Cookie 里解析真实 QQ 号，再退回传入值。
        String uin = resolveQQAccountUin(cookie, userId);
        if (uin.isEmpty()) {
            throw new Exception("QQ 音乐账号信息不完整，请重新登录");
        }
        List<AccountPlaylist> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
        headers.put("Referer", "https://y.qq.com/portal/profile.html?uin=" + enc(uin));
        if (cookie != null && !cookie.trim().isEmpty()) {
            headers.put("Cookie", cookie.trim());
        }

        // 1) 创建的歌单。fcg_user_created_diss 会返回歌名与曲目数，
        // 且包含「我喜欢」(dirid=201)，比个人主页的 mydiss 完整。
        boolean createdLoaded = false;
        try {
            for (AccountPlaylist playlist : fetchQQCreatedPlaylists(uin, headers)) {
                if (seen.add(playlist.id)) {
                    result.add(playlist);
                }
            }
            createdLoaded = true;
        } catch (Exception e) {
            Log.w(TAG, "QQ 创建歌单获取失败: " + e.getMessage());
        }

        // 2) 创建歌单接口不可用时，退回个人主页 mydiss（只有 ID 和标题）。
        if (!createdLoaded) {
            try {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("_", String.valueOf(System.currentTimeMillis()));
                params.put("cv", "4747474");
                params.put("ct", "24");
                params.put("format", "json");
                params.put("inCharset", "utf-8");
                params.put("outCharset", "utf-8");
                params.put("notice", "0");
                params.put("platform", "yqq.json");
                params.put("needNewCode", "0");
                params.put("uin", uin);
                params.put("g_tk_new_20200303", "0");
                params.put("g_tk", "0");
                params.put("cid", "205360838");
                params.put("userid", uin);
                params.put("reqfrom", "1");
                params.put("reqtype", "0");
                params.put("hostUin", "0");
                params.put("loginUin", uin);
                String url = HttpClient.appendQuery(
                        "https://c6.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg", params);
                HttpClient.Response resp = HttpClient.request(url, "GET", headers, null, 15000);
                if (resp.statusCode < 400) {
                    JSONObject root = toJsonObject(HttpClient.parseJson(resp.body));
                    JSONObject data = root == null ? null : root.optJSONObject("data");
                    if (data != null) {
                        JSONObject mydiss = data.optJSONObject("mydiss");
                        JSONArray arr = mydiss == null ? null : mydiss.optJSONArray("list");
                        if (arr == null) {
                            arr = firstArray(data, "mymusic", "createdDissList", "createdList",
                                    "playlist", "playlists");
                        }
                        collectQQPlaylists(arr, result, seen);
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "QQ 个人主页歌单获取失败: " + e.getMessage());
            }
        }

        // 3) 收藏的歌单。响应字段是 cdlist，旧实现查错了 key，导致收藏歌单永远为空。
        final int pageSize = 30;
        for (int page = 0; page < 50; page++) {
            try {
                int sin = page * pageSize;
                Map<String, String> params = new LinkedHashMap<>();
                params.put("ct", "20");
                params.put("cid", "205360956");
                params.put("userid", uin);
                params.put("reqtype", "3");
                params.put("sin", String.valueOf(sin));
                params.put("ein", String.valueOf(sin + pageSize));
                params.put("format", "json");
                params.put("g_tk", "5381");
                String url = HttpClient.appendQuery(
                        "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg", params);
                HttpClient.Response resp = HttpClient.request(url, "GET", headers, null, 15000);
                if (resp.statusCode >= 400) {
                    break;
                }
                JSONObject root = toJsonObject(HttpClient.parseJson(resp.body));
                if (root == null || root.optInt("code", 0) != 0) {
                    break;
                }
                JSONObject data = root.optJSONObject("data");
                JSONArray arr = data == null ? null
                        : firstArray(data, "cdlist", "orderlist", "songlist", "list", "playlist");
                if (arr == null || arr.length() == 0) {
                    break;
                }
                int before = result.size();
                collectQQPlaylists(arr, result, seen);
                int total = data == null ? 0 : data.optInt("totaldiss", 0);
                if (arr.length() < pageSize || result.size() == before
                        || (total > 0 && sin + arr.length() >= total)) {
                    break;
                }
            } catch (Exception e) {
                Log.w(TAG, "QQ 收藏歌单获取失败（第 " + (page + 1) + " 页）: " + e.getMessage());
                break;
            }
        }
        Log.i(TAG, "QQ 账号歌单共 " + result.size() + " 个（uin=" + uin + "）");
        return result;
    }

    /** 分页拉取账号创建的歌单（含「我喜欢」）。 */
    private static List<AccountPlaylist> fetchQQCreatedPlaylists(String uin,
                                                                 Map<String, String> headers)
            throws Exception {
        List<AccountPlaylist> out = new ArrayList<>();
        final int pageSize = 200;
        for (int page = 0; page < 20; page++) {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("hostUin", "0");
            params.put("hostuin", uin);
            params.put("sin", String.valueOf(page * pageSize));
            params.put("size", String.valueOf(pageSize));
            params.put("g_tk", "5381");
            params.put("loginUin", "0");
            params.put("format", "json");
            params.put("inCharset", "utf8");
            params.put("outCharset", "utf-8");
            params.put("notice", "0");
            params.put("platform", "yqq.json");
            params.put("needNewCode", "0");
            String url = HttpClient.appendQuery(
                    "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss", params);
            HttpClient.Response resp = HttpClient.request(url, "GET", headers, null, 15000);
            if (resp.statusCode >= 400) {
                throw new Exception("QQ 创建歌单接口 HTTP " + resp.statusCode);
            }
            JSONObject root = toJsonObject(HttpClient.parseJson(resp.body));
            if (root == null) {
                throw new Exception("QQ 创建歌单接口解析失败");
            }
            int code = root.optInt("code", -1);
            if (code != 0) {
                if (page == 0) {
                    throw new Exception("QQ 创建歌单接口 code=" + code);
                }
                break;
            }
            JSONObject data = root.optJSONObject("data");
            JSONArray arr = data == null ? null : data.optJSONArray("disslist");
            if (arr == null || arr.length() == 0) {
                break;
            }
            for (int i = 0; i < arr.length(); i++) {
                AccountPlaylist playlist = parseQQCreatedPlaylist(arr.optJSONObject(i));
                if (playlist != null) {
                    out.add(playlist);
                }
            }
            if (arr.length() < pageSize) {
                break;
            }
        }
        return out;
    }

    /** 创建歌单接口的单条记录：tid/dissid + diss_name/song_cnt，dirid=201 是「我喜欢」。 */
    private static AccountPlaylist parseQQCreatedPlaylist(JSONObject item) {
        if (item == null) {
            return null;
        }
        String id = normalizeQQPlaylistId(firstNonEmpty(
                item.optString("tid", ""),
                item.optString("disstid", ""),
                item.optString("dissid", "")));
        String name = firstNonEmpty(item.optString("diss_name", ""),
                item.optString("dissname", ""), item.optString("title", ""),
                item.optString("name", ""));
        if (id.isEmpty() || name.isEmpty()) {
            return null;
        }
        return new AccountPlaylist(name, "qq", id, firstPositiveInt(item,
                "song_cnt", "songnum", "song_num", "song_count", "total_song_num",
                "cur_song_num", "count"));
    }

    private static void collectQQPlaylists(JSONArray arr, List<AccountPlaylist> out,
                                           Set<String> seen) {
        if (arr == null) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String id = normalizeQQPlaylistId(firstNonEmpty(
                    item.optString("tid", ""),
                    item.optString("disstid", ""),
                    item.optString("dissid", "")));
            String name = firstNonEmpty(item.optString("dissname", ""),
                    item.optString("diss_name", ""), item.optString("name", ""),
                    item.optString("title", ""));
            if (id.isEmpty() || name.isEmpty() || !seen.add(id)) {
                continue;
            }
            out.add(new AccountPlaylist(name, "qq", id, firstPositiveInt(item,
                    "songnum", "song_cnt", "song_num", "song_count", "total_song_num",
                    "count")));
        }
    }

    /** 从 Cookie / 登录资料里解析 QQ 号；忽略旧版本误存的 "0"。 */
    private static String resolveQQAccountUin(String cookie, String userId) {
        Map<String, String> cookies = CookieUtil.parse(cookie);
        return firstQQNumeric(
                CookieUtil.get(cookies, "uin"),
                CookieUtil.get(cookies, "musicid"),
                CookieUtil.get(cookies, "wxuin"),
                userId,
                CookieUtil.get(cookies, "p_uin"),
                CookieUtil.get(cookies, "luin"),
                CookieUtil.get(cookies, "ptui_loginuin"));
    }

    private static String firstQQNumeric(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            String text = value == null ? "" : value.trim();
            if (text.length() > 1 && text.charAt(0) == 'o'
                    && text.substring(1).matches("\\d+")) {
                text = text.substring(1);
            }
            if (text.matches("\\d+") && !"0".equals(text)) {
                return text;
            }
        }
        return "";
    }

    private static String normalizeQQPlaylistId(String raw) {
        String id = raw == null ? "" : raw.trim();
        if (id.isEmpty() || "0".equals(id) || "null".equalsIgnoreCase(id)) {
            return "";
        }
        return id;
    }

    private static JSONArray firstArray(JSONObject obj, String... keys) {
        if (obj == null) {
            return null;
        }
        for (String key : keys) {
            JSONArray arr = obj.optJSONArray(key);
            if (arr != null) {
                return arr;
            }
        }
        return null;
    }

    private static int firstPositiveInt(JSONObject obj, String... keys) {
        if (obj == null) {
            return 0;
        }
        for (String key : keys) {
            int value = obj.optInt(key, 0);
            if (value > 0) {
                return value;
            }
        }
        return 0;
    }

    private static String neteaseTokenFromCookie(String cookie) {
        String token = CookieUtil.get(CookieUtil.parse(cookie), "MUSIC_U");
        if (token == null) {
            token = "";
        }
        token = token.trim();
        return token.isEmpty() ? NETEASE_MUSIC_U.trim() : token;
    }

    /** 统一歌单导入入口：自动识别 QQ / 酷狗 / 网易云链接或 ID。 */
    public static PlaylistInfo importPlaylist(String input, String token) throws Exception {
        String s = input == null ? "" : input.trim();
        if (s.isEmpty()) {
            throw new Exception("请填写歌单链接或 ID");
        }
        String lower = s.toLowerCase();

        if (lower.startsWith("qq:")) {
            String disstid = s.substring(3).trim();
            if (disstid.isEmpty()) {
                throw new Exception("QQ 歌单 ID 为空");
            }
            return getQQPlaylist(disstid);
        }

        if (lower.contains("kugou.com/songlist") || lower.startsWith("gcid_")) {
            Matcher m = Pattern.compile("gcid_[a-z0-9]+", Pattern.CASE_INSENSITIVE).matcher(s);
            if (m.find()) {
                return getKugouPlaylist(m.group());
            }
            throw new Exception("酷狗链接里没有找到 gcid");
        }

        if (lower.startsWith("collection_") || lower.startsWith("kugou:collection_")) {
            int index = s.indexOf("collection_");
            String collectionId = index >= 0 ? s.substring(index) : "";
            if (collectionId.isEmpty()) {
                throw new Exception("酷狗歌单 ID 无效");
            }
            return getKugouCollectionPlaylist("", collectionId, 0);
        }

        if (lower.contains("y.qq.com")) {
            Matcher m = Pattern.compile("(?:/playlist/|disstid=)(\\d+)").matcher(s);
            if (m.find()) {
                return getQQPlaylist(m.group(1));
            }
            throw new Exception("QQ 音乐链接里没有找到歌单 ID");
        }

        if (lower.contains("music.163.com")) {
            Matcher m = Pattern.compile("(?:[?&]id=|/playlist/)(\\d+)").matcher(s);
            if (m.find()) {
                return getNeteasePlaylist(Long.parseLong(m.group(1)), token);
            }
            throw new Exception("网易云链接里没有找到歌单 ID");
        }

        if (s.matches("\\d+")) {
            return getNeteasePlaylist(Long.parseLong(s), token);
        }
        throw new Exception("无法识别的歌单链接");
    }

    // ================= QQ 歌单 =================

    private static final String QQ_PLAYLIST_API =
            "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg";

    /** QQ 歌单：disstid → cdlist[0]（含完整 songlist，实测 399 首一次返回）。 */
    public static PlaylistInfo getQQPlaylist(String disstid) throws Exception {
        return getQQPlaylist(disstid, "");
    }

    /**
     * 带账号 Cookie 的 QQ 歌单导入。私密歌单和「我喜欢」必须带 Cookie，
     * 否则接口只会返回 {@code privacy dir} 和空 songlist。
     */
    public static PlaylistInfo getQQPlaylist(String disstid, String cookie) throws Exception {
        String playlistId = normalizeQQPlaylistId(disstid);
        if (playlistId.isEmpty()) {
            throw new Exception("QQ 歌单 ID 无效");
        }
        String uin = resolveQQAccountUin(cookie, "");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", "1");
        params.put("json", "1");
        params.put("utf8", "1");
        params.put("disstid", playlistId);
        params.put("format", "json");
        params.put("g_tk", "5381");
        params.put("loginUin", uin.isEmpty() ? "0" : uin);
        params.put("hostUin", "0");
        params.put("inCharset", "utf8");
        params.put("outCharset", "utf-8");
        params.put("notice", "0");
        params.put("platform", "yqq.json");
        params.put("needNewCode", "0");

        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
        headers.put("Referer", "https://y.qq.com/");
        if (cookie != null && !cookie.trim().isEmpty()) {
            headers.put("Cookie", cookie.trim());
        }
        HttpClient.Response resp = HttpClient.request(
                HttpClient.appendQuery(QQ_PLAYLIST_API, params), "GET", headers, null, 20000);
        if (resp.statusCode >= 400) {
            throw new Exception("QQ 歌单接口 HTTP " + resp.statusCode);
        }
        JSONObject root = toJsonObject(HttpClient.parseJson(resp.body));
        JSONArray cdlist = root == null ? null : root.optJSONArray("cdlist");
        JSONObject cd = cdlist == null || cdlist.length() == 0 ? null : cdlist.optJSONObject(0);
        if (cd == null) {
            throw new Exception("QQ 歌单不存在或已设为私密");
        }
        JSONArray arr = cd.optJSONArray("songlist");
        if ((arr == null || arr.length() == 0)
                && "privacy dir".equalsIgnoreCase(cd.optString("msg", ""))) {
            throw new Exception("QQ 歌单已设为私密，请重新登录账号后再导入");
        }
        String name = cd.optString("dissname", "");
        List<Song> songs = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject raw = arr.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String mid = raw.optString("songmid", "");
                String songName = raw.optString("songname", "");
                if (mid.isEmpty() || songName.isEmpty()) {
                    continue;
                }
                String prefix = "";
                String ext = "";
                int size = 0;
                JSONObject pay = raw.optJSONObject("pay");
                int payDownload = pay == null ? 0 : pay.optInt("paydownload", 0);
                if (payDownload == 0) {
                    int flac = raw.optInt("sizeflac", 0);
                    int ape = raw.optInt("sizeape", 0);
                    int mp3 = raw.optInt("size320", 0);
                    int ogg = raw.optInt("sizeogg", 0);
                    int mp3Low = raw.optInt("size128", 0);
                    if (flac > 0) {
                        prefix = "F000";
                        ext = "flac";
                        size = flac;
                    } else if (ape > 0) {
                        prefix = "A000";
                        ext = "ape";
                        size = ape;
                    } else if (mp3 > 0) {
                        prefix = "M800";
                        ext = "mp3";
                        size = mp3;
                    } else if (ogg > 0) {
                        prefix = "O600";
                        ext = "ogg";
                        size = ogg;
                    } else if (mp3Low > 0) {
                        prefix = "M500";
                        ext = "mp3";
                        size = mp3Low;
                    }
                }
                StringBuilder singer = new StringBuilder();
                JSONArray singers = raw.optJSONArray("singer");
                if (singers != null) {
                    for (int j = 0; j < singers.length(); j++) {
                        JSONObject one = singers.optJSONObject(j);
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
                String albumMid = raw.optString("albummid", "");
                String pic = albumMid.isEmpty() ? ""
                        : "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                Song song = new Song(mid + "#" + prefix, songName, singer.toString(),
                        raw.optString("albumname", ""), raw.optInt("interval", 0), pic, "tx");
                song.ext = ext;
                song.sizeBytes = size;
                songs.add(song);
            }
        }
        int total = cd.optInt("songnum", songs.size());
        boolean partial = songs.size() < total;
        String note = partial ? "QQ 接口只返回了 " + songs.size() + " / " + total + " 首" : "";
        return new PlaylistInfo(name, songs, "qq", total, partial, note);
    }

    // ================= 酷狗歌单 =================

    /** 按酷狗云歌单 ID 导入全量歌曲（账号全部歌单 / 重新导入共用）。 */
    public static PlaylistInfo getKugouCollectionPlaylist(String name, String collectionId,
                                                          int expectedTotal) throws Exception {
        List<Song> songs = fetchKugouCollectionTracks(collectionId, expectedTotal);
        int total = expectedTotal > 0 ? expectedTotal : songs.size();
        boolean partial = total > songs.size();
        String note = partial ? "酷狗仅返回了 " + songs.size() + " / " + total + " 首" : "";
        return new PlaylistInfo(name, songs, "kugou", total, partial, note);
    }

    /** 酷狗分享页（m.kugou.com/songlist/gcid_xxx）只内嵌前 10 首，其余需要登录 App。 */
    public static PlaylistInfo getKugouPlaylist(String gcid) throws Exception {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36");
        headers.put("Accept", "text/html,application/xhtml+xml");
        String kugouCookie = KugouApi.getCookie();
        if (!kugouCookie.isEmpty()) {
            headers.put("Cookie", kugouCookie);
        }
        String url = "https://m.kugou.com/songlist/" + gcid + "/?iszlist=1";
        Log.i(TAG, "酷狗歌单请求 " + url);
        HttpClient.Response resp = HttpClient.request(url, "GET", headers, null, 20000);
        Log.i(TAG, "酷狗歌单响应 HTTP " + resp.statusCode + " len="
                + (resp.body == null ? 0 : resp.body.length()));
        if (resp.statusCode >= 400 || resp.body == null) {
            throw new Exception("酷狗歌单页面 HTTP " + resp.statusCode);
        }
        String html = resp.body;
        int start = html.indexOf("window.$output = ");
        if (start < 0) {
            Log.w(TAG, "酷狗歌单页没有 $output，len=" + html.length()
                    + " head=" + html.substring(0, Math.min(160, html.length())));
            throw new Exception("酷狗歌单页解析失败");
        }
        String json = extractJsonObject(html, start + "window.$output = ".length());
        if (json == null) {
            Log.w(TAG, "酷狗歌单 JSON 截取失败 len=" + html.length());
            throw new Exception("酷狗歌单页解析失败");
        }
        Object parsed = HttpClient.parseJson(json);
        JSONObject output = toJsonObject(parsed);
        if (output == null) {
            Log.w(TAG, "酷狗歌单 JSON 解析失败 len=" + json.length()
                    + " head=" + json.substring(0, Math.min(160, json.length())));
            throw new Exception("酷狗歌单数据解析失败");
        }
        JSONObject info = output.optJSONObject("info");
        JSONObject listinfo = info == null ? null : info.optJSONObject("listinfo");
        if (listinfo == null) {
            throw new Exception("酷狗歌单不存在或已删除");
        }
        String name = listinfo.optString("name", "");
        int total = listinfo.optInt("count", 0);
        long specialId = listinfo.optLong("specialid", 0);
        JSONArray arr = info.optJSONArray("songs");
        List<Song> songs = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject raw = arr.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String hash = raw.optString("hash", "");
                String rawName = raw.optString("name", "");
                if (hash.isEmpty() || rawName.isEmpty()) {
                    continue;
                }
                String artist = "";
                JSONArray singers = raw.optJSONArray("singerinfo");
                if (singers != null) {
                    for (int j = 0; j < singers.length(); j++) {
                        JSONObject one = singers.optJSONObject(j);
                        if (one == null) {
                            continue;
                        }
                        String n = one.optString("name", "");
                        if (n.isEmpty()) {
                            continue;
                        }
                        if (!artist.isEmpty()) {
                            artist += "/";
                        }
                        artist += n;
                    }
                }
                String songName = rawName;
                if (!artist.isEmpty() && rawName.startsWith(artist + " - ")) {
                    songName = rawName.substring(artist.length() + 3);
                } else {
                    int dash = rawName.indexOf(" - ");
                    if (dash > 0) {
                        songName = rawName.substring(dash + 3);
                    }
                }
                JSONObject albumInfo = raw.optJSONObject("albuminfo");
                String album = albumInfo == null ? "" : albumInfo.optString("name", "");
                String ext = raw.optString("extname", "");
                long size = raw.optLong("size", 0);
                String pic = "";
                JSONObject trans = raw.optJSONObject("trans_param");
                if (trans != null) {
                    String cover = trans.optString("union_cover", "");
                    if (!cover.isEmpty()) {
                        pic = cover.replace("{size}", "400").replace("\\/", "/");
                    }
                }

                String bestHash = hash;
                String bestExt = ext;
                long bestSize = size;
                StringBuilder alts = new StringBuilder();
                JSONArray goods = raw.optJSONArray("relate_goods");
                if (goods != null) {
                    for (int j = 0; j < goods.length(); j++) {
                        JSONObject g = goods.optJSONObject(j);
                        if (g == null) {
                            continue;
                        }
                        String gh = g.optString("hash", "");
                        if (gh.isEmpty()) {
                            continue;
                        }
                        int level = g.optInt("level", 0);
                        String key = level == 6 ? "res" : level == 5 ? "sq" : level == 4 ? "320" : "128";
                        if (alts.indexOf(key + ":") < 0) {
                            if (alts.length() > 0) {
                                alts.append(';');
                            }
                            alts.append(key).append(':').append(gh);
                        }
                        long gs = g.optLong("size", 0);
                        if (g.optInt("privilege", 0) == 0 && gs > 0 && gs >= bestSize) {
                            bestHash = gh;
                            bestSize = gs;
                            bestExt = level >= 5 ? "flac" : "mp3";
                        }
                    }
                }
                Song song = new Song(bestHash, songName, artist, album,
                        (int) (raw.optLong("timelen", 0) / 1000L), pic, "kg");
                song.ext = bestExt;
                song.sizeBytes = bestSize;
                song.alts = alts.toString();
                songs.add(song);
            }
        }
        boolean partial = total > songs.size();
        // 分享页只内嵌前 10 首，且「我喜欢」不会带 global_collection_id。
        // 带上当前酷狗账号后：先取账号歌单里的云歌单 ID，再按 ID 拉全量；
        // 旧版分享歌单（specialid）继续走移动端接口。
        String collectionId = output.optString("global_collection_id", "");
        long creatorId = listinfo.optLong("list_create_userid", 0);
        boolean liked = listinfo.optInt("is_def", 0) == 2;
        if (collectionId.isEmpty() && creatorId > 0
                && String.valueOf(creatorId).equals(KugouApi.getUserId())) {
            try {
                collectionId = KugouApi.findUserCollectionId(name, liked);
            } catch (Exception e) {
                Log.w(TAG, "酷狗账号歌单解析失败: " + e.getMessage());
            }
        }
        if (!collectionId.isEmpty()) {
            List<Song> all = fetchKugouCollectionTracks(collectionId, total);
            if (!all.isEmpty()) {
                songs = all;
                partial = total > songs.size();
            } else if (specialId > 0) {
                List<Song> old = fetchKugouPlaylistTracks(specialId, total);
                if (!old.isEmpty()) {
                    songs = old;
                    partial = total > songs.size();
                }
            }
        } else if (specialId > 0) {
            List<Song> all = fetchKugouPlaylistTracks(specialId, total);
            if (!all.isEmpty()) {
                songs = all;
                partial = total > songs.size();
            }
        }
        String note = partial
                ? "酷狗仅返回了 " + songs.size() + " / " + total + " 首"
                : "";
        return new PlaylistInfo(name, songs, "kugou", total, partial, note);
    }

    // ---------------- 酷狗账号云歌单全量歌曲 ----------------

    /**
     * 按云歌单 ID 拉全量。酷狗手机接口每页最多 300 首，用 begin_idx 翻页。
     */
    private static List<Song> fetchKugouCollectionTracks(String collectionId,
                                                         int expectedTotal) {
        List<Song> result = new ArrayList<>();
        if (collectionId == null || collectionId.isEmpty()) {
            return result;
        }
        Set<String> seen = new HashSet<>();
        int begin = 0;
        final int pageSize = 300;
        for (int page = 0; page < 40; page++) {
            try {
                JSONObject data = KugouApi.getCollectionSongsPage(collectionId, begin, pageSize);
                if (data == null) {
                    break;
                }
                JSONArray arr = data.optJSONArray("songs");
                if (arr == null || arr.length() == 0) {
                    break;
                }
                int before = result.size();
                for (int i = 0; i < arr.length(); i++) {
                    Song song = parseKugouPlaylistSong(arr.optJSONObject(i));
                    if (song == null) {
                        continue;
                    }
                    String key = song.id.isEmpty() ? song.name + "|" + song.singer : song.id;
                    if (seen.add(key)) {
                        result.add(song);
                    }
                }
                int count = data.optInt("count", expectedTotal);
                begin += arr.length();
                if (arr.length() < pageSize || (count > 0 && result.size() >= count)
                        || result.size() == before) {
                    break;
                }
            } catch (Exception e) {
                Log.w(TAG, "酷狗云歌单分页失败: " + e.getMessage());
                break;
            }
        }
        Log.i(TAG, "酷狗云歌单 " + collectionId + " 拉取 " + result.size() + " 首");
        return result;
    }

    // ---------------- 酷狗歌单全量歌曲 ----------------

    /**
     * 通过 specialid 接口拉取歌单完整歌曲。匿名可拿公开歌单，带上登录 Cookie 后
     * 可获取账号权限内的曲目（VIP/私密歌单）。
     */
    private static List<Song> fetchKugouPlaylistTracks(long specialId, int expectedTotal) {
        List<Song> result = new ArrayList<>();
        if (specialId <= 0) {
            return result;
        }
        String cookie = KugouApi.getCookie();
        int pageSize = 300;
        for (int page = 1; page <= 20; page++) {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("specialid", String.valueOf(specialId));
            params.put("page", String.valueOf(page));
            params.put("pagesize", String.valueOf(pageSize));
            params.put("version", "9108");
            params.put("area_code", "1");

            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 13_2_3 like Mac OS X) "
                    + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.0.3 "
                    + "Mobile/15E148 Safari/604.1");
            headers.put("Referer", "http://m.kugou.com");
            if (cookie != null && !cookie.isEmpty()) {
                headers.put("Cookie", cookie);
            }

            try {
                String apiUrl = HttpClient.appendQuery(
                        "http://mobilecdn.kugou.com/api/v3/special/song", params);
                HttpClient.Response resp = HttpClient.request(apiUrl, "GET", headers, null, 15000);
                if (resp.statusCode >= 400 || resp.body == null) {
                    Log.w(TAG, "酷狗全量歌单 HTTP " + resp.statusCode);
                    break;
                }
                JSONObject root = toJsonObject(HttpClient.parseJson(resp.body));
                JSONObject data = root == null ? null : root.optJSONObject("data");
                if (data == null) {
                    Log.w(TAG, "酷狗全量歌单无 data");
                    break;
                }
                JSONArray arr = data.optJSONArray("info");
                if (arr == null || arr.length() == 0) {
                    break;
                }
                for (int i = 0; i < arr.length(); i++) {
                    Song song = parseKugouPlaylistSong(arr.optJSONObject(i));
                    if (song != null) {
                        result.add(song);
                    }
                }
                int total = data.optInt("total", expectedTotal);
                if (arr.length() < pageSize || (total > 0 && result.size() >= total)) {
                    break;
                }
            } catch (Exception e) {
                Log.w(TAG, "酷狗全量歌单失败: " + e.getMessage());
                break;
            }
        }
        return result;
    }

    private static Song parseKugouPlaylistSong(JSONObject raw) {
        if (raw == null) {
            return null;
        }
        JSONObject trans = raw.optJSONObject("trans_param");
        String hash = firstNonEmpty(
                raw.optString("hash", ""),
                raw.optString("FileHash", ""),
                raw.optString("SQFileHash", ""),
                raw.optString("HQFileHash", ""),
                raw.optString("ResFileHash", ""),
                trans == null ? "" : trans.optString("ogg_320_hash", ""),
                trans == null ? "" : trans.optString("ogg_128_hash", ""));
        if (hash.isEmpty() || "00000000000000000000000000000000".equals(hash)) {
            return null;
        }
        String name = firstNonEmpty(raw.optString("songname", ""),
                raw.optString("name", ""), raw.optString("filename", ""));
        String artist = firstNonEmpty(raw.optString("singername", ""),
                raw.optString("author_name", ""));
        if (artist.isEmpty()) {
            JSONArray singers = raw.optJSONArray("singerinfo");
            if (singers != null) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < singers.length(); i++) {
                    JSONObject one = singers.optJSONObject(i);
                    String n = one == null ? "" : one.optString("name", "");
                    if (n.isEmpty()) {
                        continue;
                    }
                    if (sb.length() > 0) {
                        sb.append('/');
                    }
                    sb.append(n);
                }
                artist = sb.toString();
            }
        }
        if (name.isEmpty()) {
            return null;
        }
        if (name.startsWith(artist + " - ")) {
            name = name.substring(artist.length() + 3);
        } else {
            int dash = name.indexOf(" - ");
            if (dash > 0) {
                name = name.substring(dash + 3);
            }
        }
        JSONObject albumInfo = raw.optJSONObject("albuminfo");
        String album = firstNonEmpty(raw.optString("album_name", ""),
                raw.optString("albumname", ""),
                albumInfo == null ? "" : albumInfo.optString("name", ""));
        int duration = raw.optInt("duration", 0);
        if (duration <= 0) {
            long timelen = raw.optLong("timelen", raw.optLong("timelength", 0));
            duration = (int) (timelen > 1000 ? timelen / 1000L : timelen);
        }
        long size = raw.optLong("filesize", raw.optLong("size", 0));
        String ext = raw.optString("extname", "");
        String pic = "";
        if (trans != null) {
            String cover = trans.optString("union_cover", "");
            if (!cover.isEmpty()) {
                pic = cover.replace("{size}", "400").replace("\\/", "/");
            }
        }
        if (pic.isEmpty()) {
            String albumId = raw.optString("album_id", "");
            if (!albumId.isEmpty()) {
                pic = "http://imge.kugou.com/std/" + albumId + "_200.jpg";
            }
        }

        String bestHash = hash;
        String bestExt = ext.isEmpty() ? "mp3" : ext;
        long bestSize = size;
        StringBuilder alts = new StringBuilder();
        JSONArray goods = raw.optJSONArray("relate_goods");
        if (goods != null) {
            for (int i = 0; i < goods.length(); i++) {
                JSONObject g = goods.optJSONObject(i);
                if (g == null) {
                    continue;
                }
                String gh = g.optString("hash", "");
                if (gh.isEmpty()) {
                    continue;
                }
                int level = g.optInt("level", 0);
                String key = level == 6 ? "res" : level == 5 ? "sq" : level == 4 ? "320" : "128";
                if (alts.indexOf(key + ":") < 0) {
                    if (alts.length() > 0) {
                        alts.append(';');
                    }
                    alts.append(key).append(':').append(gh);
                }
                long gs = g.optLong("size", 0);
                if (g.optInt("privilege", 0) == 0 && gs > 0 && gs >= bestSize) {
                    bestHash = gh;
                    bestSize = gs;
                    bestExt = level >= 5 ? "flac" : "mp3";
                }
            }
        }
        Song song = new Song(bestHash, name, artist, album, duration, pic, "kg");
        song.ext = bestExt;
        song.sizeBytes = bestSize;
        song.alts = alts.toString();
        return song;
    }

    /** 获取播放链接：先取原音源；失败后自动在其它平台找同一首歌兜底。 */
    public static String getPlayUrl(Song song, String quality) throws Exception {
        return getPlayUrl(song, quality, "");
    }

    /** 获取播放链接，并在自动模式下优先尝试全局音源。 */
    public static String getPlayUrl(Song song, String quality, String globalSource) throws Exception {
        return resolvePlayUrl(song, quality, globalSource).url;
    }

    /**
     * 解析实际播放链接。自动音源模式下，原音源全部失败后会按「歌名 + 歌手 + 时长」
     * 在其它平台搜索同一首歌并取链（顺序 酷狗 → 酷我 → 网易云）；手动指定音源时只尝试该音源，
     * 失败直接抛错，是否继续回退其它音源由播放器层（PlayerManager）决定。
     */
    public static PlayUrlResult resolvePlayUrl(Song song, String quality) throws Exception {
        return resolvePlayUrl(song, quality, "");
    }

    /** 尝试用 LX 自定义音源脚本取链（manualSource 为 lx:<脚本id> 时只试该脚本；自动模式下依次尝试全部启用脚本）。 */
    private static String lxScriptGetUrl(Song song, String quality, String manualSource) throws Exception {
        android.content.Context ctx = LxSourceManager.peekContext();
        if (ctx == null) return null;
        LxSourceManager manager = LxSourceManager.get(ctx);
        if (!manager.hasEnabledScript()) return null;
        String url;
        if (LxSourceManager.isScriptSource(manualSource)) {
            String scriptId = manualSource.substring(3);
            List<JSONObject> scripts = manager.getScripts();
            int index = -1;
            for (int i = 0; i < scripts.size(); i++) {
                if (scriptId.equals(scripts.get(i).optString("id"))) {
                    index = i;
                    break;
                }
            }
            if (index < 0) return null;
            url = manager.resolvePlayUrl(song, quality, index);
        } else {
            url = manager.resolvePlayUrl(song, quality);
        }
        if (url == null || url.isEmpty()) return null;
        return validateUrl(url, "lx");
    }

    /**
     * 解析实际播放链接。全局音源非空时，所有歌曲都只用该音源取链，
     * 取不到链接直接抛错，由播放器切到下一首（不换音源）。
     */
    public static PlayUrlResult resolvePlayUrl(Song song, String quality, String globalSource)
            throws Exception {
        if (song == null) {
            throw new Exception("无效的歌曲信息");
        }
        String q = quality == null ? DEFAULT_QUALITY : quality;
        String source = song.source == null ? "" : song.source;
        String global = globalSource == null ? "" : globalSource.trim();
        if (!PLATFORM_QUALITIES.containsKey(global) && !LxSourceManager.isScriptSource(global)) {
            global = "";
        }
        List<String> errors = new ArrayList<>();

        if (LxSourceManager.isScriptSource(global)) {
            try {
                String url = lxScriptGetUrl(song, q, global);
                if (url == null) {
                    throw new Exception("自定义音源取链失败");
                }
                setPlaySource(song, global);
                return new PlayUrlResult(url, global);
            } catch (Exception e) {
                throw new Exception("全局音源 自定义音源 播放失败: " + e.getMessage());
            }
        }

        if (!global.isEmpty()) {
            try {
                if (global.equals(source)) {
                    String url = getUrlWithFallback(global, song, q);
                    setPlaySource(song, global);
                    return new PlayUrlResult(url, global);
                }
                PlayUrlResult result = getUrlFromManualSource(song, global, q);
                setPlaySource(song, result.source);
                return result;
            } catch (Exception e) {
                // 全局音源失效：直接切下一首，不换音源兜底。
                throw new Exception("全局音源 " + sourceLabel(global) + " 播放失败: " + e.getMessage());
            }
        }

        // 用户手动指定音源时先只尝试该音源；失败后由播放器切换下一个音源。
        String manual = song.manualSource == null ? "" : song.manualSource;
        if (LxSourceManager.isScriptSource(manual)) {
            try {
                String url = lxScriptGetUrl(song, q, manual);
                if (url == null) {
                    throw new Exception("自定义音源取链失败");
                }
                setPlaySource(song, manual);
                return new PlayUrlResult(url, manual);
            } catch (Exception e) {
                throw new Exception("手动音源 自定义音源 播放失败: " + e.getMessage());
            }
        }
        if (!manual.isEmpty() && PLATFORM_QUALITIES.containsKey(manual)) {
            try {
                if (manual.equals(source)) {
                    String url = getUrlWithFallback(manual, song, q);
                    setPlaySource(song, manual);
                    return new PlayUrlResult(url, manual);
                }
                PlayUrlResult manualResult = getUrlFromManualSource(song, manual, q);
                setPlaySource(song, manualResult.source);
                return manualResult;
            } catch (Exception e) {
                throw new Exception("手动音源 " + sourceLabel(manual) + " 播放失败: " + e.getMessage());
            }
        }

        // 自动模式：优先尝试已导入的 LX 自定义音源脚本（用户自行配置的音源优先级最高）
        if (global.isEmpty() && manual.isEmpty()) {
            try {
                String lxUrl = lxScriptGetUrl(song, q, "");
                if (lxUrl != null) {
                    setPlaySource(song, source);
                    return new PlayUrlResult(lxUrl, source);
                }
            } catch (Exception e) {
                Log.w(TAG, "LX 自定义音源失败: " + e.getMessage());
            }
        }

        // 全局音源与原音源相同时已经尝试过，不在失效源上重复请求。
        if (!global.equals(source)) {
            if (!"qsvip".equals(source) && PLATFORM_QUALITIES.containsKey(source)) {
                try {
                    String url = getUrlWithFallback(source, song, q);
                    setPlaySource(song, source);
                    return new PlayUrlResult(url, source);
                } catch (Exception e) {
                    errors.add(sourceLabel(source) + ": " + e.getMessage());
                }
            } else {
                try {
                    String url = qishuiGetUrl(song, q);
                    setPlaySource(song, "qsvip");
                    return new PlayUrlResult(url, "qsvip");
                } catch (Exception e) {
                    errors.add("汽水VIP: " + e.getMessage());
                }
            }
        }

        PlayUrlResult fallback = crossSourceGetUrl(song, q, source, global, errors);
        if (fallback != null) {
            setPlaySource(song, fallback.source);
            return fallback;
        }
        throw new Exception("所有源均失败: " + join(errors, "; "));
    }

    private static void setPlaySource(Song song, String actualSource) {
        if (song == null) {
            return;
        }
        String origin = song.source == null ? "" : song.source;
        String manual = song.manualSource == null ? "" : song.manualSource;
        // 手动选择了音源却回退到其它音源时，也要记录实际来源，避免界面显示成手动选择的那一个
        song.playSource = origin.equals(actualSource) && (manual.isEmpty() || manual.equals(actualSource))
                ? "" : actualSource;
    }

    /** 按用户手动选择的音源匹配同一首歌并取链，最多尝试两首候选；失败直接抛错。 */
    private static PlayUrlResult getUrlFromManualSource(Song song, String platform, String quality)
            throws Exception {
        List<Song> candidates = searchSameSongCandidates(platform, song);
        if (candidates.isEmpty()) {
            throw new Exception("未找到同曲");
        }
        List<String> errors = new ArrayList<>();
        int tried = 0;
        for (Song candidate : candidates) {
            if (tried >= 2) {
                break;
            }
            tried++;
            try {
                String url = getUrlWithFallback(platform, candidate, quality);
                Log.i(TAG, "手动音源切换成功: " + sourceLabel(song.source) + " -> "
                        + sourceLabel(platform) + " / " + candidate.name + " - " + candidate.singer);
                return new PlayUrlResult(url, platform);
            } catch (Exception e) {
                errors.add("第 " + tried + " 个匹配结果: " + e.getMessage());
            }
        }
        throw new Exception("取链失败: " + join(errors, "; "));
    }

    /**
     * 原音源失效时，在其它平台找同一首歌。顺序固定为：酷狗 → 酷我 → 网易云，
     * 自动跳过原音源（QQ 默认源失效时就是 酷狗 → 酷我 → 网易云 → 下一首）。
     * 每个平台最多尝试两首匹配度最高的结果。
     */
    private static PlayUrlResult crossSourceGetUrl(Song song, String quality, String origin,
                                                   String globalSource, List<String> errors) {
        if (song == null || isEmpty(song.name)) {
            return null;
        }
        for (String platform : new String[]{"kg", "kw", "wy"}) {
            if (platform.equals(origin) || platform.equals(globalSource)) {
                continue;
            }
            if (isSourceCoolingDown(platform)) {
                errors.add(sourceLabel(platform) + "刚失败过，暂时跳过");
                continue;
            }
            List<Song> candidates;
            try {
                candidates = searchSameSongCandidates(platform, song);
            } catch (Exception e) {
                errors.add(sourceLabel(platform) + "搜索: " + e.getMessage());
                continue;
            }
            if (candidates.isEmpty()) {
                errors.add(sourceLabel(platform) + "未找到同曲");
                continue;
            }
            int tried = 0;
            for (Song candidate : candidates) {
                if (tried >= 2) {
                    break;
                }
                tried++;
                try {
                    String url = getUrlWithFallback(platform, candidate, quality);
                    Log.i(TAG, "跨源兜底成功: " + sourceLabel(origin) + " -> "
                            + sourceLabel(platform) + " / " + candidate.name
                            + " - " + candidate.singer);
                    return new PlayUrlResult(url, platform);
                } catch (Exception e) {
                    errors.add(sourceLabel(platform) + "取链: " + e.getMessage());
                }
            }
        }
        return null;
    }

    /**
     * 播放阶段失败（链接过期、解码失败等）后，在同一首歌上按 酷狗 → 酷我 → 网易云
     * 依次换源重新取链；跳过 origin 和 skip 里已经试过的音源。全部失败返回 null，
     * 由调用方切到下一首。
     */
    public static PlayUrlResult findAlternativeSource(Song song, String quality, String origin,
                                                      Set<String> skip) {
        if (song == null || isEmpty(song.name)) {
            return null;
        }
        for (String platform : new String[]{"kg", "kw", "wy"}) {
            if (platform.equals(origin)) {
                continue;
            }
            if (skip != null && skip.contains(platform)) {
                continue;
            }
            if (isSourceCoolingDown(platform)) {
                Log.i(TAG, "跳过刚失败过的音源: " + sourceLabel(platform));
                continue;
            }
            List<Song> candidates;
            try {
                candidates = searchSameSongCandidates(platform, song);
            } catch (Exception e) {
                Log.w(TAG, "换源搜索失败(" + sourceLabel(platform) + "): " + e.getMessage());
                continue;
            }
            int tried = 0;
            for (Song candidate : candidates) {
                if (tried >= 2) {
                    break;
                }
                tried++;
                try {
                    String url = getUrlWithFallback(platform, candidate, quality);
                    Log.i(TAG, "播放失败换源成功: " + sourceLabel(origin) + " -> "
                            + sourceLabel(platform) + " / " + candidate.name
                            + " - " + candidate.singer);
                    setPlaySource(song, platform);
                    return new PlayUrlResult(url, platform);
                } catch (Exception e) {
                    Log.w(TAG, "换源取链失败(" + sourceLabel(platform) + "): " + e.getMessage());
                }
            }
        }
        return null;
    }

    /** 在指定平台搜索并筛出与目标歌曲匹配的结果，按匹配度从高到低排序。 */
    private static List<Song> searchSameSongCandidates(String platform, Song want) throws Exception {
        String keyword = buildSameSongKeyword(want);
        List<Song> matched = new ArrayList<>();
        if (keyword.isEmpty()) {
            return matched;
        }
        SearchResult result = search(keyword, 1, 15, platform);
        List<Song> found = result.list;   // ← 关键：取 list 字段
        for (Song candidate : found) {
            if (candidate == null || !platform.equals(candidate.source)) {
                continue;
            }
            if (sameSongScore(want, candidate) > 0) {
                matched.add(candidate);
            }
        }
        Collections.sort(matched, (a, b) -> sameSongScore(want, b) - sameSongScore(want, a));
        return matched;
    }

    private static String buildSameSongKeyword(Song song) {
        if (song == null || isEmpty(song.name)) {
            return "";
        }
        String name = song.name.trim();
        String singer = song.singer == null ? "" : song.singer.trim();
        return singer.isEmpty() ? name : name + " " + singer;
    }

    /** 只有歌名匹配、歌手匹配且时长接近时才认为是同一首歌。 */
    private static int sameSongScore(Song want, Song candidate) {
        if (want == null || candidate == null) {
            return -1;
        }
        String wantTitle = normalizeMatchTitle(want.name);
        String gotTitle = normalizeMatchTitle(candidate.name);
        if (wantTitle.isEmpty() || gotTitle.isEmpty()) {
            return -1;
        }
        int score;
        if (wantTitle.equals(gotTitle)) {
            score = 60;
        } else if (wantTitle.contains(gotTitle) || gotTitle.contains(wantTitle)) {
            int min = Math.min(wantTitle.length(), gotTitle.length());
            int max = Math.max(wantTitle.length(), gotTitle.length());
            // 标题只重合一小部分时，很可能是另一首歌（如「十年」与「十年后的我们」）
            if (min * 10 < max * 7) {
                return -1;
            }
            score = 30;
        } else {
            return -1;
        }
        if (!isEmpty(want.singer) && !isEmpty(candidate.singer)) {
            if (!artistMatches(want.singer, candidate.singer)) {
                return -1;
            }
            score += 25;
        }
        if (want.duration > 0 && candidate.duration > 0) {
            int diff = Math.abs(want.duration - candidate.duration);
            if (diff > 10) {
                return -1;
            }
            score += diff <= 3 ? 15 : (diff <= 6 ? 8 : 3);
        }
        if (!isEmpty(want.album) && !isEmpty(candidate.album)
                && normalizeKeyword(want.album).equals(normalizeKeyword(candidate.album))) {
            score += 5;
        }
        return score;
    }

    /** 匹配歌名时先去掉 (Live) /（伴奏）这类版本后缀，避免同一首歌被误判。 */
    private static String normalizeMatchTitle(String raw) {
        if (raw == null) {
            return "";
        }
        return normalizeKeyword(raw.replaceAll("[（(\\[【].*?[）)\\]】]", ""));
    }

    /** 歌手名允许「周杰伦 / 袁咏琳」与「周杰伦、袁咏琳」这类写法互相匹配。 */
    private static boolean artistMatches(String left, String right) {
        List<String> a = splitArtists(left);
        List<String> b = splitArtists(right);
        for (String one : a) {
            for (String two : b) {
                if (one.contains(two) || two.contains(one)) {
                    return true;
                }
            }
        }
        String na = normalizeKeyword(left);
        String nb = normalizeKeyword(right);
        return !na.isEmpty() && !nb.isEmpty()
                && (na.contains(nb) || nb.contains(na));
    }

    private static List<String> splitArtists(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null) {
            return list;
        }
        String text = raw.replaceAll("(?i)\\s*(?:feat\\.?|ft\\.?|with)\\s*", "/");
        for (String one : text.split("[/,，、&;；+]\u002b")) {
            String name = normalizeKeyword(one);
            if (!name.isEmpty() && !list.contains(name)) {
                list.add(name);
            }
        }
        return list;
    }

    private static String sourceLabel(String source) {
        if (LxSourceManager.isScriptSource(source)) {
            return "自定义音源";
        }
        switch (source == null ? "" : source) {
            case "wy":
                return "网易云";
            case "tx":
                return "QQ音乐";
            case "kw":
                return "酷我";
            case "kg":
                return "酷狗";
            case "mg":
                return "咪咕";
            case "qsvip":
                return "汽水VIP";
            default:
                return source == null ? "" : source;
        }
    }

    public static String getPlayUrl(Song song) throws Exception {
        return getPlayUrl(song, DEFAULT_QUALITY);
    }

    /** 获取歌词（LRC 文本，原词+翻译合并）。按歌曲所属音源取官方歌词，失败再跨源匹配。 */
    public static String getLyric(Song song) throws Exception {
        if (song == null || song.id == null || song.id.isEmpty()) {
            return "";
        }
        if (song.isLocal()) {
            return "";
        }
        // 不同平台的 ID 可能重复（例如纯数字），缓存键必须带上音源
        String cacheKey = (song.source == null ? "" : song.source) + ":" + song.id;
        String cached = LYRIC_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        // 1) 歌曲所在平台的官方歌词
        String lrc = getLyricFromSource(song);
        boolean fromPlatform = !isEmpty(lrc);

        // 2) 跨源兜底：酷狗歌词库按「歌手 - 歌名 + 时长」匹配
        if (isEmpty(lrc) && !"kg".equals(song.source)) {
            try {
                lrc = KugouApi.lyricByKeyword(song.name, song.singer, song.duration);
            } catch (Exception e) {
                Log.w(TAG, "酷狗歌词兜底失败: " + e.getMessage());
            }
        }

        // 3) 最后尝试网易云歌词库（按歌名+歌手找同曲）
        boolean fromNetease = false;
        if (isEmpty(lrc) && !"wy".equals(song.source)) {
            try {
                lrc = getLyricViaNeteaseSearch(song);
                fromNetease = !isEmpty(lrc);
            } catch (Exception e) {
                Log.w(TAG, "网易云歌词兜底失败: " + e.getMessage());
            }
        }

        // 4) 酷狗/酷我/汽水等平台的 LRC 通常只有原词，用网易云同曲翻译补齐。
        //    QQ 的接口本身就带 trans，这里会直接命中已有翻译而跳过。
        //    网易云歌曲只有在官方歌词缺失、走了兜底时才需要再补翻译。
        if (!isEmpty(lrc) && !fromNetease
                && (!"wy".equals(song.source) || !fromPlatform)) {
            lrc = addNeteaseTranslation(song, lrc);
        }

        if (isEmpty(lrc) || !LyricUtil.hasTimedLine(lrc)) {
            Log.w(TAG, "未获取到歌词: " + song.source + " / " + song.name + " - " + song.singer);
            return "";
        }
        LYRIC_CACHE.put(cacheKey, lrc);
        return lrc;
    }

    /** 按音源分派：tx=QQ、kg=酷狗、kw=酷我、wy=网易云、qsvip=汽水。 */
    private static String getLyricFromSource(Song song) {
        String source = song.source == null ? "" : song.source;
        try {
            switch (source) {
                case "tx":
                    return QQMusicApi.lyric(song.id);
                case "kg":
                    return KugouApi.lyric(song.id, song.name, song.singer, song.duration);
                case "kw":
                    return KuwoApi.lyric(song.id);
                case "qsvip":
                    return getLyricViaQishui(song.id);
                case "mg":
                    // 咪咕 ID 与网易云 ID 不通用，直接置空交给按歌名/歌手的跨源兜底
                    return "";
                case "wy":
                default:
                    return getLyricViaNetease163(song);
            }
        } catch (Exception e) {
            Log.w(TAG, "平台歌词获取失败(" + source + "): " + e.getMessage());
            return "";
        }
    }

    /** 汽水 VIP 歌词；返回空串表示没有。 */
    private static String getLyricViaQishui(String id) {
        try {
            Object res = httpGetWithFallback(QISHUI_API_HTTPS, params("act", "song", "id", id), 15000);
            JSONObject data = getFirstData(toJsonObject(res));
            String lyric = data != null ? data.optString("lyric", "") : "";
            lyric = LyricUtil.decodeMaybeBase64(lyric);
            return LyricUtil.hasTimedLine(lyric) ? lyric : "";
        } catch (Exception e) {
            Log.w(TAG, "汽水歌词失败: " + e.getMessage());
            return "";
        }
    }

    /** 平台歌词缺失时，用歌名+歌手在网易云找同曲，再取歌词。 */
    private static String getLyricViaNeteaseSearch(Song song) throws Exception {
        String id = findNeteaseSongId(song);
        if (isEmpty(id)) {
            return "";
        }
        return getLyricViaNetease163(new Song(id, song.name, song.singer,
                song.album, song.duration, song.pic, "wy"));
    }

    /**
     * 用网易云同曲的翻译补齐非网易云歌词。
     *
     * <p>酷狗/酷我/汽水的 LRC 一般只有原词，而网易云的 {@code tlyric} 覆盖较全。
     * 这里把翻译按时间戳贴到平台原词上（允许几百毫秒偏差），匹配不严或翻译
     * 覆盖太少时宁可不加，也不把别的版本的翻译贴过来。</p>
     */
    private static String addNeteaseTranslation(Song song, String lrc) {
        if (isEmpty(lrc) || LyricUtil.hasAnyTranslation(lrc)) {
            return lrc;
        }
        try {
            String id = findNeteaseSongId(song);
            if (isEmpty(id)) {
                return lrc;
            }
            String tlrc = getNeteaseTranslation(id);
            if (isEmpty(tlrc)) {
                return lrc;
            }
            String merged = LyricUtil.mergeAligned(lrc, tlrc, 400L);
            if (merged.equals(lrc) || !LyricUtil.hasAnyTranslation(merged)) {
                return lrc;
            }
            int total = 0;
            int translated = 0;
            for (LyricLine line : LyricParser.parse(merged)) {
                total++;
                if (line.hasTranslation()) {
                    translated++;
                }
            }
            // 少于三成歌词有翻译时，多半是匹配到了另一个版本，直接放弃
            if (translated < 2 || translated * 3 < total) {
                Log.d(TAG, "网易云翻译覆盖不足，忽略: " + song.name + " - " + song.singer);
                return lrc;
            }
            return merged;
        } catch (Exception e) {
            Log.w(TAG, "网易云翻译补齐失败: " + e.getMessage());
            return lrc;
        }
    }

    /** 在网易云搜索同一首歌，返回最可信的歌曲 ID；匹配不严时返回空串。 */
    private static String findNeteaseSongId(Song song) throws Exception {
        String name = song.name == null ? "" : song.name.trim();
        if (name.isEmpty()) {
            return "";
        }
        String singer = song.singer == null ? "" : song.singer.trim();
        String keyword = singer.isEmpty() ? name : singer + " " + name;
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
        headers.put("Referer", "https://music.163.com/");
        HttpClient.Response r = HttpClient.request(
                HttpClient.appendQuery("https://music.163.com/api/search/get",
                        params("s", keyword, "type", "1", "limit", "10", "offset", "0")),
                "GET", headers, null, 10000);
        if (r.statusCode >= 300) {
            return "";
        }
        JSONObject root = toJsonObject(HttpClient.parseJson(r.body));
        JSONObject result = root == null ? null : root.optJSONObject("result");
        JSONArray songs = result == null ? null : result.optJSONArray("songs");
        if (songs == null) {
            return "";
        }
        String wantName = LyricMatch.normalizeTitle(name);
        String bestId = "";
        int bestScore = -1;
        for (int i = 0; i < songs.length(); i++) {
            JSONObject o = songs.optJSONObject(i);
            if (o == null) {
                continue;
            }
            String candName = o.optString("name", "");
            if (!LyricMatch.titleMatches(candName, name)) {
                continue;
            }
            StringBuilder artists = new StringBuilder();
            JSONArray arr = o.optJSONArray("artists");
            if (arr != null) {
                for (int j = 0; j < arr.length(); j++) {
                    JSONObject a = arr.optJSONObject(j);
                    if (a != null) {
                        if (artists.length() > 0) {
                            artists.append('/');
                        }
                        artists.append(a.optString("name", ""));
                    }
                }
            }
            boolean artistOk = !singer.isEmpty() && LyricMatch.artistMatches(singer, artists.toString());
            // 有歌手信息时必须先对得上，避免同名不同曲（例如两首 Bad News）
            if (!singer.isEmpty() && !artistOk) {
                continue;
            }
            long durationMs = o.optLong("duration", 0);
            long gotSec = durationMs > 0 ? Math.round(durationMs / 1000d) : 0;
            boolean durationOk = song.duration <= 0 || gotSec <= 0
                    || Math.abs(gotSec - song.duration) <= 5;
            if (song.duration > 0 && gotSec > 0 && !durationOk) {
                continue;
            }
            // 歌手和时长都没有可比对的信息时，只接受完全同名
            if (singer.isEmpty() && (song.duration <= 0 || gotSec <= 0)
                    && !wantName.equals(LyricMatch.normalizeTitle(candName))) {
                continue;
            }
            int score = wantName.equals(LyricMatch.normalizeTitle(candName)) ? 10 : 6;
            if (artistOk) {
                score += 5;
            }
            if (durationOk && gotSec > 0 && song.duration > 0) {
                score += 3;
                score -= (int) Math.min(4L, Math.abs(gotSec - song.duration) / 2L);
            }
            if (score > bestScore) {
                bestScore = score;
                bestId = o.optString("id", "");
            }
        }
        return bestId;
    }

    /** 多源回退取链（平台歌曲）。 */
    /** 该平台最近是否整条链都失败过（用于跨源兜底时跳过死源）。 */
    private static boolean isSourceCoolingDown(String platform) {
        if (platform == null) {
            return false;
        }
        Long at = DEAD_SOURCES.get(platform);
        if (at == null) {
            return false;
        }
        if (System.currentTimeMillis() - at > DEAD_SOURCE_TTL_MS) {
            DEAD_SOURCES.remove(platform);
            return false;
        }
        return true;
    }

    private static void markSourceDead(String platform) {
        if (platform == null) {
            return;
        }
        Integer prev = SOURCE_FAIL_STREAK.get(platform);
        int streak = (prev == null ? 0 : prev) + 1;
        if (streak < 2) {
            SOURCE_FAIL_STREAK.put(platform, streak);
            return;
        }
        SOURCE_FAIL_STREAK.remove(platform);
        DEAD_SOURCES.put(platform, System.currentTimeMillis());
        Log.w(TAG, sourceLabel(platform) + " 连续取源失败，"
                + (DEAD_SOURCE_TTL_MS / 1000) + " 秒内跨源兜底将跳过该平台");
    }

    private static void markSourceAlive(String platform) {
        if (platform == null) {
            return;
        }
        SOURCE_FAIL_STREAK.remove(platform);
        DEAD_SOURCES.remove(platform);
    }

    public static String getUrlWithFallback(String platform, Song song, String quality) throws Exception {
        if (platform == null || !PLATFORM_QUALITIES.containsKey(platform)) {
            throw new Exception("无效的平台参数");
        }
        if (song == null) {
            throw new Exception("无效的歌曲信息");
        }
        String q = quality == null ? "128k" : quality;
        String selected = selectQuality(q, PLATFORM_QUALITIES.get(platform));
        String songId = getHashOrMid(song);
        boolean isHires = HIRES_QUALITY_SET.contains(q.toLowerCase());
        List<Handler> chain = buildSourceChain(platform, isHires);
        if (chain.isEmpty()) {
            throw new Exception("未找到可用fallback链");
        }
        List<String> errors = new ArrayList<>();
        for (Handler h : chain) {
            try {
                String url = h.call(platform, songId, selected, song);
                String ok = validateUrl(url, h.name());
                markSourceAlive(platform);
                return ok;
            } catch (Exception e) {
                errors.add(h.name() + ": " + e.getMessage());
            }
        }
        markSourceDead(platform);
        throw new Exception("所有源均失败: " + join(errors, "; "));
    }

    // ================= 汽水VIP =================

    private static String qishuiGetUrl(Song song, String quality) throws Exception {
        String songId = song.id;
        if (songId == null || songId.isEmpty()) {
            throw new Exception("汽水VIP缺少歌曲ID");
        }
        Object res = httpGetWithFallback(QISHUI_API_HTTPS, params(
                "act", "song",
                "id", songId,
                "quality", normalizeQuality(quality)), 20000);
        JSONObject data = getFirstData(toJsonObject(res));
        if (data == null) {
            throw new Exception("汽水VIP未返回可用URL");
        }
        String url = optStringOrNull(data, "url");
        if (url == null || url.isEmpty()) {
            throw new Exception("汽水VIP未返回可用URL");
        }
        String ekey = optStringOrNull(data, "ekey");
        if (ekey != null && !ekey.isEmpty()) {
            JSONObject body = new JSONObject();
            body.put("url", url);
            body.put("key", ekey);
            body.put("filename", data.optString("filename", "KMusic"));
            body.put("ext", data.optString("fileExtension", "aac"));
            Object pr = HttpClient.postJson(QISHUI_PROXY_API, body, 60000);
            JSONObject pj = toJsonObject(pr);
            if (pj != null && pj.optInt("code", -1) == 200 && pj.has("url")) {
                return pj.optString("url");
            }
            throw new Exception("汽水VIP代理解密失败");
        }
        return url;
    }

    // ================= 星海 =================

    private static String xinghaiMainGetUrl(String platform, String songId, String quality, Song song)
            throws Exception {
        String source = PLATFORM_TO_XINGHAI.get(platform);
        if (source == null) {
            throw new Exception("星海主API不支持该平台");
        }
        String id = songId != null ? songId : getHashOrMid(song);
        if (id == null || id.isEmpty()) {
            throw new Exception("缺少songId");
        }
        String selected = selectQuality(quality, new String[]{"128k", "192k", "320k", "flac", "flac24bit"});
        String br = QUALITY_TO_BR.get(selected);
        if (br == null) {
            throw new Exception("星海主API音质映射失败");
        }
        String url = XINGHAI_MAIN_API + "&types=url&source=" + source + "&id=" + enc(id) + "&br=" + br;
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "LX-Music-Mobile");
        headers.put("Accept", "application/json");
        HttpClient.Response r = HttpClient.request(url, "GET", headers, null, 10000);
        JSONObject j = toJsonObject(HttpClient.parseJson(r.body));
        if (j == null || !j.has("url")) {
            String msg = j != null ? j.optString("message", "星海主API未返回可用URL") : "星海主API未返回可用URL";
            throw new Exception(msg);
        }
        return j.optString("url");
    }

    /** 星海备API：真正请求并返回 url 字段。 */
    private static String xinghaiBackupGetUrl(String platform, String songId, String quality, Song song)
            throws Exception {
        String source = PLATFORM_TO_XINGHAI_BACKUP.get(platform);
        if (source == null) {
            throw new Exception("星海备API不支持该平台");
        }
        String id = songId != null ? songId : getHashOrMid(song);
        if (id == null || id.isEmpty()) {
            throw new Exception("缺少songId");
        }
        String selected = selectQuality(quality, new String[]{"128k", "192k", "320k", "flac", "flac24bit"});
        Object res = HttpClient.getJson(XINGHAI_BACKUP_API, params(
                "source", source,
                "id", id,
                "type", "url",
                "br", selected), 10000);
        JSONObject j = toJsonObject(res);
        String url = j != null ? j.optString("url", "") : "";
        if (url == null || url.isEmpty()) {
            throw new Exception("星海备API未返回url字段");
        }
        return url;
    }

    // ================= 野花 =================

    /** 野花音源（tx/kg）：GET /url/{platform}/{id}/{quality}，带 tag 签名。 */
    private static String flowerGetUrl(String platform, Song song, String quality) throws Exception {
        String id = song == null ? "" : song.id;
        if (id == null || id.isEmpty()) {
            throw new Exception("野花缺少歌曲ID");
        }
        String path = "/url/" + platform + "/" + id + "/" + quality;
        String url = "http://97.64.37.235" + path;
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "lx-music/1.0.0");
        headers.put("tag", md5(path));
        HttpClient.Response r = HttpClient.request(url, "GET", headers, null, 10000);
        if (r.statusCode >= 400) {
            throw new Exception("野花接口异常 HTTP " + r.statusCode);
        }
        JSONObject j = toJsonObject(HttpClient.parseJson(r.body));
        JSONObject data = j != null ? j.optJSONObject("data") : null;
        String audioUrl = data != null ? data.optString("url", "") : "";
        if (audioUrl == null || audioUrl.isEmpty()) {
            String msg = j != null ? j.optString("msg", "") : "";
            throw new Exception(msg.isEmpty() ? "野花未返回url" : msg);
        }
        return audioUrl;
    }

    private static String md5(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(input.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    // ================= 网易云官方搜索 =================

    private static List<Song> searchViaNetease163(String keyword, int page, int pageSize) throws Exception {
        int offset = (page - 1) * pageSize;
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
        headers.put("Referer", "https://music.163.com/");

        Exception last = null;
        // 1) 新版 cloudsearch：带专辑封面 al.picUrl
        String url1 = "https://music.163.com/api/cloudsearch/pc?type=1&s=" + enc(keyword)
                + "&limit=" + pageSize + "&offset=" + offset;
        try {
            HttpClient.Response r = HttpClient.request(url1, "GET", headers, null, 8000);
            logNeteaseSearch("cloudsearch", r);
            if (r.statusCode < 300) {
                List<Song> songs = parseNeteaseSearchResult(HttpClient.parseJson(r.body));
                if (!songs.isEmpty()) {
                    return songs;
                }
            }
        } catch (Exception e) {
            last = e;
        }
        // 2) 旧版 search/get：无封面，兜底
        String url2 = "https://music.163.com/api/search/get?type=1&s=" + enc(keyword)
                + "&limit=" + pageSize + "&offset=" + offset;
        try {
            HttpClient.Response r = HttpClient.request(url2, "GET", headers, null, 8000);
            logNeteaseSearch("search/get", r);
            if (r.statusCode < 300) {
                List<Song> songs = parseNeteaseSearchResult(HttpClient.parseJson(r.body));
                if (!songs.isEmpty()) {
                    return songs;
                }
            }
        } catch (Exception e) {
            last = e;
        }
        throw last != null ? last : new Exception("网易云搜索无结果");
    }

    private static void logNeteaseSearch(String kind, HttpClient.Response r) {
        String rawBody = r.body == null ? "" : r.body;
        if (rawBody.length() > 500) {
            rawBody = rawBody.substring(0, 500);
        }
        Log.d(TAG, "网易云搜索(" + kind + ") -> " + r.statusCode + " body=" + rawBody);
    }

    private static List<Song> parseNeteaseSearchResult(Object parsed) {
        List<Song> list = new ArrayList<>();
        if (!(parsed instanceof JSONObject)) {
            return list;
        }
        JSONObject result = ((JSONObject) parsed).optJSONObject("result");
        JSONArray songs = result != null ? result.optJSONArray("songs") : null;
        if (songs == null) {
            return list;
        }
        for (int i = 0; i < songs.length(); i++) {
            JSONObject raw = songs.optJSONObject(i);
            if (raw == null) {
                continue;
            }
            Song s = songFromNetease(raw);
            if (s != null) {
                list.add(s);
            }
        }
        return list;
    }

    private static Song songFromNetease(JSONObject raw) {
        long id = raw.optLong("id", 0);
        String name = raw.optString("name", "");
        if (id <= 0 || name.isEmpty()) {
            return null;
        }
        // 歌手：新版 cloudsearch 用 "ar"，旧版用 "artists"
        JSONArray artists = raw.optJSONArray("ar");
        if (artists == null) {
            artists = raw.optJSONArray("artists");
        }
        StringBuilder singer = new StringBuilder();
        if (artists != null) {
            for (int i = 0; i < artists.length(); i++) {
                JSONObject a = artists.optJSONObject(i);
                if (a == null) {
                    continue;
                }
                String an = a.optString("name", "");
                if (an.isEmpty()) {
                    continue;
                }
                if (singer.length() > 0) {
                    singer.append(" / ");
                }
                singer.append(an);
            }
        }
        // 专辑：新版用 "al"，旧版用 "album"
        JSONObject album = raw.optJSONObject("al");
        if (album == null) {
            album = raw.optJSONObject("album");
        }
        String albumName = album != null ? album.optString("name", "") : "";
        String pic = pickCoverUrl(raw, album);
        // 时长：新版用 "dt"，旧版用 "duration"（均为毫秒）
        long durationMs = raw.optLong("dt", 0);
        if (durationMs == 0) {
            durationMs = raw.optLong("duration", 0);
        }
        int durationSec = (int) (durationMs / 1000);
        Song s = new Song();
        s.id = String.valueOf(id);
        s.name = name;
        s.singer = singer.length() > 0 ? singer.toString() : "未知歌手";
        s.album = albumName;
        s.duration = durationSec;
        s.pic = pic;
        s.source = "wy";
        s.vip = isNeteaseVip(raw);
        return s;
    }

    /** 网易云付费标记：fee=1 为 VIP 专享，fee=4 为付费专辑，其余按免费处理。 */
    private static boolean isNeteaseVip(JSONObject raw) {
        if (raw == null) {
            return false;
        }
        int fee = raw.optInt("fee", -1);
        if (fee == 1 || fee == 4) {
            return true;
        }
        JSONObject privilege = raw.optJSONObject("privilege");
        if (privilege != null) {
            int pFee = privilege.optInt("fee", -1);
            if (pFee == 1 || pFee == 4) {
                return true;
            }
            // 已下架 / 无版权时 st 为负，这里不再当作 VIP。
        }
        return raw.optBoolean("vip", false);
    }

    /** 从多个候选字段提取封面 URL，并转 https。 */
    private static String pickCoverUrl(JSONObject song, JSONObject album) {
        String[] keys = {"picUrl", "blurPicUrl", "coverImgUrl", "pic"};
        if (album != null) {
            for (String k : keys) {
                String v = album.optString(k, "");
                if (v.startsWith("http")) {
                    return normalizePicUrl(v);
                }
            }
        }
        for (String k : keys) {
            String v = song.optString(k, "");
            if (v.startsWith("http")) {
                return normalizePicUrl(v);
            }
        }
        return "";
    }

    private static String normalizePicUrl(String url) {
        if (url.startsWith("http://")) {
            return "https://" + url.substring(7);
        }
        return url;
    }

    // ================= 网易云歌词 =================

    private static String getLyricViaNetease163(Song song) throws Exception {
        JSONObject json = fetchNeteaseLyric(song.id);
        if (json == null) {
            return "";
        }
        JSONObject lrcObj = json.optJSONObject("lrc");
        JSONObject tlrcObj = json.optJSONObject("tlyric");
        String lrc = lrcObj != null ? lrcObj.optString("lyric", "") : "";
        String tlrc = tlrcObj != null ? tlrcObj.optString("lyric", "") : "";
        return mergeLyric(lrc, tlrc);
    }

    /** 只取网易云翻译 LRC，取不到返回空串。 */
    private static String getNeteaseTranslation(String id) throws Exception {
        JSONObject json = fetchNeteaseLyric(id);
        if (json == null) {
            return "";
        }
        JSONObject tlrcObj = json.optJSONObject("tlyric");
        String tlrc = tlrcObj != null ? tlrcObj.optString("lyric", "") : "";
        return LyricUtil.hasTimedLine(tlrc) ? tlrc : "";
    }

    private static JSONObject fetchNeteaseLyric(String id) throws Exception {
        String url = "https://music.163.com/api/song/lyric?id=" + enc(id) + "&lv=-1&kv=-1&tv=-1";
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
        headers.put("Referer", "https://music.163.com/");
        HttpClient.Response r = HttpClient.request(url, "GET", headers, null, 8000);
        if (r.statusCode >= 300) {
            throw new IOException("HTTP " + r.statusCode);
        }
        Object parsed = HttpClient.parseJson(r.body);
        if (!(parsed instanceof JSONObject)) {
            return null;
        }
        JSONObject json = (JSONObject) parsed;
        if (json.optInt("code", -1) != 200) {
            return null;
        }
        return json;
    }

    /** 合并原词与翻译：同时间标签下，原词行后紧跟翻译行。 */
    private static String mergeLyric(String lrc, String tlrc) {
        return LyricUtil.merge(lrc, tlrc);
    }

    // ================= 星海(网易云)搜索 =================

    private static List<Song> searchViaXinghai(String keyword, int page, int pageSize) throws Exception {
        Exception last = null;
        // 不同部署的关键词参数名可能不同，逐一尝试
        String[] paramNames = {"name", "keywords"};
        for (String pn : paramNames) {
            try {
                String url = XINGHAI_MAIN_API + "&types=search&source=netease&" + pn + "="
                        + enc(keyword) + "&count=" + pageSize + "&page=" + page;
                HttpClient.Response r = HttpClient.request(url, "GET", null, null, 8000);
                String rawBody = r.body == null ? "" : r.body;
                if (rawBody.length() > 500) {
                    rawBody = rawBody.substring(0, 500);
                }
                Log.d(TAG, "星海搜索(" + pn + ") -> " + r.statusCode + " body=" + rawBody);
                if (r.statusCode >= 300) {
                    throw new IOException("HTTP " + r.statusCode);
                }
                List<Song> songs = parseXinghaiSearchResult(HttpClient.parseJson(r.body));
                if (!songs.isEmpty()) {
                    return songs;
                }
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new Exception("星海搜索无结果");
    }

    private static List<Song> parseXinghaiSearchResult(Object parsed) {
        List<Song> list = new ArrayList<>();
        JSONArray arr = null;
        if (parsed instanceof JSONArray) {
            arr = (JSONArray) parsed;
        } else if (parsed instanceof JSONObject) {
            JSONObject o = (JSONObject) parsed;
            arr = o.optJSONArray("data");
            if (arr == null) arr = o.optJSONArray("list");
            if (arr == null) arr = o.optJSONArray("songs");
            if (arr == null) arr = o.optJSONArray("result");
        }
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject raw = arr.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                Song s = songFromXinghai(raw);
                if (s != null) {
                    list.add(s);
                }
            }
        }
        return list;
    }

    private static Song songFromXinghai(JSONObject raw) {
        String id = pickField(raw, "id", "songid", "songmid", "rid", "mid");
        String name = pickField(raw, "name", "title", "song", "songname");
        if (id == null || id.isEmpty() || name == null || name.isEmpty()) {
            return null;
        }
        String singer = pickField(raw, "artist", "singer", "artists", "singername", "author");
        String album = pickField(raw, "album", "albumname");
        String pic = pickField(raw, "pic", "cover", "img", "albumPic");
        Song s = new Song();
        s.id = id;
        s.name = name;
        s.singer = singer == null ? "" : singer;
        s.album = album == null ? "" : album;
        s.duration = parseDuration(raw);
        s.pic = pic == null ? "" : pic;
        s.source = "wy";
        String fee = pickField(raw, "fee", "payplay", "vip", "isvip");
        s.vip = "1".equals(fee) || "true".equalsIgnoreCase(fee == null ? "" : fee);
        return s;
    }

    private static int parseDuration(JSONObject raw) {
        Object d = raw.opt("duration");
        if (d == null) {
            d = raw.opt("interval");
        }
        if (d == null) {
            return 0;
        }
        try {
            long v = Long.parseLong(String.valueOf(d));
            if (v >= 1000) {
                v = v / 1000;
            }
            return (int) v;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String pickField(JSONObject o, String... keys) {
        if (o == null) {
            return null;
        }
        for (String key : keys) {
            Object v = o.opt(key);
            if (v == null || JSONObject.NULL.equals(v)) {
                continue;
            }
            if (v instanceof JSONArray) {
                JSONArray a = (JSONArray) v;
                if (a.length() == 0) {
                    continue;
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < a.length(); i++) {
                    if (i > 0) {
                        sb.append(" / ");
                    }
                    sb.append(a.optString(i, ""));
                }
                return sb.toString();
            }
            String s = String.valueOf(v).trim();
            if (!s.isEmpty()) {
                return s;
            }
        }
        return null;
    }

    // ================= 溯音 =================

    private static String suyinQQGetUrl(Song song, String quality) throws Exception {
        QQId qqId = getQQSongId(song);
        if (qqId == null) {
            throw new Exception("溯音QQ缺少songmid/id");
        }
        String normalized = qualityToSuyinQQ(quality);
        int startBr = QUALITY_TO_SUYIN_QQ_BR.containsKey(normalized)
                ? QUALITY_TO_SUYIN_QQ_BR.get(normalized) : QUALITY_TO_SUYIN_QQ_BR.get("128k");
        List<Integer> brs = new ArrayList<>();
        for (int b : new int[]{startBr, 4, 5, 7}) {
            if (b >= startBr && !brs.contains(b)) {
                brs.add(b);
            }
        }
        Collections.sort(brs);
        Exception last = null;
        for (int br : brs) {
            try {
                Map<String, String> p = new LinkedHashMap<>();
                p.put("key", SUYIN_QQ_KEY);
                p.put("type", "json");
                p.put("br", String.valueOf(br));
                p.put("n", "1");
                if ("mid".equals(qqId.type)) {
                    p.put("mid", qqId.value);
                } else {
                    p.put("songid", qqId.value);
                }
                Object res = HttpClient.getJson(SUYIN_QQ_API, p, 10000);
                return extractQQUrl(toJsonObject(res));
            } catch (Exception e) {
                last = e;
            }
        }
        throw new Exception("溯音QQ全部音质尝试失败: " + (last != null ? last.getMessage() : "unknown"));
    }

    private static String extractQQUrl(JSONObject data) throws Exception {
        if (data == null) {
            throw new Exception("溯音QQ未找到音频链接");
        }
        String music = optStringOrNull(data, "music");
        if (music != null && !music.isEmpty()) {
            return music;
        }
        String url = optStringOrNull(data, "url");
        if (url != null && !url.isEmpty()) {
            return url;
        }
        String msg = optStringOrNull(data, "message");
        if (msg != null) {
            Matcher m = Pattern.compile("音频链接[：:](.+?)(?:\\n|$)").matcher(msg);
            if (m.find()) {
                return m.group(1).trim();
            }
        }
        throw new Exception("溯音QQ未找到音频链接");
    }

    private static String suyin163GetUrl(Song song) throws Exception {
        String id = song.id;
        if (id == null || id.isEmpty()) {
            throw new Exception("溯音163缺少songmid/id");
        }
        Object res = HttpClient.getJson(SUYIN_163_API, params("id", id), 10000);
        JSONObject j = toJsonObject(res);
        if (j != null && j.optInt("code", -1) == 0 && j.has("data")) {
            Object d = j.opt("data");
            JSONObject item = d instanceof JSONArray ? ((JSONArray) d).optJSONObject(0)
                    : (d instanceof JSONObject ? (JSONObject) d : null);
            if (item != null) {
                String url = optStringOrNull(item, "url");
                if (url != null && !url.isEmpty()) {
                    return url;
                }
            }
        }
        throw new Exception("溯音163获取失败");
    }

    private static String suyinKuwoGetUrl(Song song, String quality) throws Exception {
        if (isEmpty(song.name)) {
            throw new Exception("溯音酷我需要歌曲名");
        }
        String cacheKey = buildCacheKey("kw", song, quality);
        String cached = getCachedUrl(cacheKey);
        if (cached != null) {
            return cached;
        }
        String selected = selectQuality(quality, new String[]{"flac", "320k", "128k"});
        int br = QUALITY_TO_KUWO_BR.containsKey(selected) ? QUALITY_TO_KUWO_BR.get(selected) : 1;
        List<Keyword> keywords = buildSearchKeywords(song);
        Exception last = null;
        for (Keyword kw : keywords) {
            try {
                String url = suyinKuwoSearch(kw.keyword, br, kw.strict ? song : null);
                if (url != null && !url.isEmpty()) {
                    setCachedUrl(cacheKey, url);
                    return url;
                }
            } catch (Exception e) {
                last = e;
            }
        }
        throw new Exception("溯音酷我失败: " + (last != null ? last.getMessage() : "unknown"));
    }

    private static String suyinKuwoSearch(String keyword, int br, Song song) throws Exception {
        Object res = HttpClient.getJson(SUYIN_KUWO_API, params(
                "msg", keyword, "n", "1", "br", String.valueOf(br)), 10000);
        JSONObject j = toJsonObject(res);
        if (j != null) {
            JSONObject data = j.optJSONObject("data");
            if (data != null && data.has("url")) {
                String url = data.optString("url");
                if (song != null && !songInfoMatch(j, song)) {
                    throw new Exception("溯音酷我歌曲信息不匹配");
                }
                return url;
            }
            String msg = optStringOrNull(j, "message");
            if (msg != null) {
                Matcher m = Pattern.compile("音乐链接[：:](\\S+)").matcher(msg);
                if (m.find()) {
                    if (song != null) {
                        JSONObject parsed = parseMessageSongInfo(msg);
                        if (parsed != null && !songInfoMatch(parsed, song)) {
                            throw new Exception("溯音酷我歌曲信息不匹配");
                        }
                    }
                    return m.group(1);
                }
            }
        }
        throw new Exception("溯音酷我未找到链接");
    }

    private static String suyinMiguGetUrl(Song song) throws Exception {
        if (isEmpty(song.name)) {
            throw new Exception("溯音咪咕需要歌曲名");
        }
        String cacheKey = buildCacheKey("mg", song, "");
        String cached = getCachedUrl(cacheKey);
        if (cached != null) {
            return cached;
        }
        List<Keyword> keywords = buildSearchKeywords(song);
        Exception last = null;
        for (Keyword kw : keywords) {
            try {
                Object res = HttpClient.getJson(SUYIN_MIGU_API, params(
                        "gm", kw.keyword, "n", "1", "num", "1", "type", "json"), 10000);
                JSONObject j = toJsonObject(res);
                if (j != null && j.optInt("code", -1) == 200 && j.has("musicInfo")) {
                    if (kw.strict && !songTitleMatch(j, song)) {
                        throw new Exception("溯音咪咕歌曲信息不匹配");
                    }
                    String url = j.optString("musicInfo");
                    setCachedUrl(cacheKey, url);
                    return url;
                }
            } catch (Exception e) {
                last = e;
            }
        }
        throw new Exception("溯音咪咕失败: " + (last != null ? last.getMessage() : "unknown"));
    }

    // ================= 长青 / 念心 SVIP =================

    private static String changqingGetUrl(String platform, String songId, String quality, Song song)
            throws Exception {
        // 1. 获取正确的歌曲 ID（QQ 可能是 mid，也可能是 songid）
        String id = getPlatformSongId(platform, song);
        if (id == null || id.isEmpty()) {
            throw new Exception("长青SVIP缺少songId");
        }

        // 2. 音质限制与降级 (脚本里规定 tx 只支持 128k, 320k, flac)
        String safeQuality = quality;
        if ("tx".equals(platform)) {
            if (!"128k".equals(safeQuality) && !"320k".equals(safeQuality) && !"flac".equals(safeQuality)) {
                // 如果请求的是 24bit，降级为 flac
                safeQuality = "flac";
            }
        } else {
            // 其他平台交给接口自己判断，原样传过去即可
            safeQuality = quality == null ? "320k" : quality;
        }

        // 3. 构建 JSON 请求体
        JSONObject body = new JSONObject();
        body.put("source", platform); // "tx", "wy", "kg", "kw"
        body.put("musicId", id);
        body.put("quality", safeQuality);

        // 4. 发起 POST 请求
        Object res = HttpClient.postJson(CHANGQING_API_V2, body, 10000);
        JSONObject j = toJsonObject(res);

        // 5. 解析返回结果
        if (j != null && j.optInt("code", -1) == 200) {
            // 接口通常返回 { code: 200, data: { url: "..." } }
            JSONObject data = j.optJSONObject("data");
            if (data != null) {
                String url = data.optString("url", "");
                if (!url.isEmpty()) {
                    return url;
                }
            }
        }

        // 提取错误信息
        String msg = j != null ? j.optString("msg", "") : "";
        throw new Exception("长青SVIP获取失败: " + (msg.isEmpty() ? "未返回有效URL" : msg));
    }

    /**
     * 长青SVIP v1.2.0（LX 混淆源还原）。取链细节在 {@link QQMusicApi#changqingVipUrl}
     * 与 {@link KugouApi#changqingVipUrl} 里：QQ 需要把 {@code songmid#音质前缀}
     * 拆成纯 songmid，酷狗需要从 {@code alts} 里按音质挑 hash。
     */
    private static String changqingVipGetUrl(String platform, String songId, String quality, Song song)
            throws Exception {
        String id = (song != null && !isEmpty(song.id)) ? song.id : songId;
        if ("tx".equals(platform)) {
            return QQMusicApi.changqingVipUrl(id, quality);
        }
        if ("kg".equals(platform)) {
            return KugouApi.changqingVipUrl(id, song == null ? "" : song.alts, quality);
        }
        throw new Exception("长青 v1.2 仅支持QQ/酷狗");
    }

    private static String nianxinGetUrl(String platform, String songId, String quality, Song song)
            throws Exception {
        return buildTemplateUrl(platform, quality, song, NIANXIN_URL_TEMPLATES, "念心SVIP");
    }

    private static String buildTemplateUrl(String platform, String quality, Song song,
                                           Map<String, String> templates, String sourceName) throws Exception {
        String template = templates.get(platform);
        if (template == null) {
            throw new Exception(sourceName + "不支持该平台");
        }
        String songId = getPlatformSongId(platform, song);
        if (songId == null || songId.isEmpty()) {
            throw new Exception(sourceName + "缺少songId");
        }
        String level = qualityToNetease(quality);
        return template.replace("{id}", enc(songId)).replace("{level}", enc(level));
    }

    // ================= 回退链构建 =================

    private static final Handler H_XINGHAI = new Handler() {
        public String name() {
            return "星海主";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return xinghaiMainGetUrl(p, id, q, s);
        }
    };

    private static final Handler H_SUYIN163 = new Handler() {
        public String name() {
            return "溯音163";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return suyin163GetUrl(s);
        }
    };

    private static final Handler H_SUYINQQ = new Handler() {
        public String name() {
            return "溯音QQ";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return suyinQQGetUrl(s, q);
        }
    };

    private static final Handler H_SUYINKW = new Handler() {
        public String name() {
            return "溯音搜索";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return suyinKuwoGetUrl(s, q);
        }
    };

    private static final Handler H_SUYINMIGU = new Handler() {
        public String name() {
            return "溯音咪咕";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return suyinMiguGetUrl(s);
        }
    };

    private static final Handler H_CHANGQING = new Handler() {
        public String name() {
            return "长青SVIP";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return changqingGetUrl(p, id, q, s);
        }
    };

    private static final Handler H_CHANGQING_VIP = new Handler() {
        public String name() {
            return "长青v1.2";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return changqingVipGetUrl(p, id, q, s);
        }
    };

    private static final Handler H_NIANXIN = new Handler() {
        public String name() {
            return "念心SVIP";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return nianxinGetUrl(p, id, q, s);
        }
    };

    private static final Handler H_XINGHAI_BACKUP = new Handler() {
        public String name() {
            return "星海备";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return xinghaiBackupGetUrl(p, id, q, s);
        }
    };

    private static final Handler H_FLOWER = new Handler() {
        public String name() {
            return "野花";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return flowerGetUrl(p, s, q);
        }
    };

    private static final Handler H_QQ_OFFICIAL = new Handler() {
        public String name() {
            return "QQ官方";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return QQMusicApi.directUrl(s == null ? id : s.id, q);
        }
    };

    private static final Handler H_KUGOU_OFFICIAL = new Handler() {
        public String name() {
            return "酷狗官方";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            String hash = s == null ? id : s.id;
            String alts = s == null ? "" : s.alts;
            String url = KugouApi.directUrl(hash, alts, q);
            if (url == null || url.isEmpty()) {
                url = KugouApi.metingUrl(KugouApi.pickHash(hash, alts, q), q);
            }
            return url;
        }
    };

    private static final Handler H_KUWO_OFFICIAL = new Handler() {
        public String name() {
            return "酷我官方";
        }

        public String call(String p, String id, String q, Song s) throws Exception {
            return KuwoApi.directUrl(s == null ? id : s.id, q);
        }
    };

    private static List<Handler> buildSourceChain(String platform, boolean isHires) {
        List<Handler> chain = new ArrayList<>();
        // 官方接口优先（参照 LenoMusic：酷狗/酷我免登录可用，QQ 免登录通常只能到 320k）
        // 长青 v1.2 对 QQ/酷狗的 320k/FLAC 实测稳定，紧跟官方接口
        if ("tx".equals(platform)) {
            chain.add(H_QQ_OFFICIAL);
            chain.add(H_CHANGQING_VIP);
        }
        if ("kg".equals(platform)) {
            chain.add(H_KUGOU_OFFICIAL);
            chain.add(H_CHANGQING_VIP);
        }
        if ("kw".equals(platform)) {
            chain.add(H_KUWO_OFFICIAL);
        }
        chain.add(H_XINGHAI);
        // Huibq / 聆川 常量缺失，跳过
        if ("wy".equals(platform)) {
            chain.add(H_SUYIN163);
        }
        if ("tx".equals(platform)) {
            chain.add(H_SUYINQQ);
        }
        if ("kw".equals(platform)) {
            chain.add(H_SUYINKW);
        }
        if ("mg".equals(platform)) {
            chain.add(H_SUYINMIGU);
        }
        chain.add(H_CHANGQING);
        chain.add(H_NIANXIN);
        chain.add(H_XINGHAI_BACKUP);
        // 野花放最后：实测常年 502，放前面只会拖慢官方取链
        if ("tx".equals(platform) || "kg".equals(platform)) {
            chain.add(H_FLOWER);
        }
        return chain;
    }

    // ================= 工具方法 =================

    private static Song normalizeSongInfo(JSONObject raw) {
        String id = optStringOrNull(raw, "id");
        if (id == null || id.isEmpty()) {
            id = optStringOrNull(raw, "vid");
        }
        String name = optStringOrNull(raw, "name");
        String singer = strValue(raw, "artists");
        String album = optStringOrNull(raw, "album");
        int duration = (int) (raw.optDouble("duration", 0) / 1000);
        String pic = optStringOrNull(raw, "cover");
        if (pic == null || pic.isEmpty()) {
            pic = optStringOrNull(raw, "pic");
        }
        Song s = new Song();
        s.id = id == null ? "" : id;
        s.name = name == null ? "未知歌曲" : name;
        s.singer = singer == null ? "未知歌手" : singer;
        s.album = album == null ? "" : album;
        s.duration = duration;
        s.pic = pic == null ? "" : pic;
        s.source = "qsvip";
        return s;
    }

    private static JSONObject getFirstData(JSONObject response) {
        if (response == null) {
            return null;
        }
        Object data = response.opt("data");
        if (data instanceof JSONArray) {
            return ((JSONArray) data).optJSONObject(0);
        }
        if (data instanceof JSONObject) {
            return ((JSONObject) data).optJSONObject("0");
        }
        return null;
    }

    private static String selectQuality(String requested, String[] supported) {
        if ("24bit".equals(requested)) {
            return "24bit";
        }
        String[] qualityList = supported != null ? supported : new String[]{"128k"};
        String normalized = requested == null ? "128k" : requested.toLowerCase();
        List<String> list = Arrays.asList(qualityList);
        if (list.contains(normalized)) {
            return normalized;
        }
        int idx = Arrays.asList(QUALITY_ORDER).indexOf(normalized);
        if (idx < 0) {
            idx = QUALITY_ORDER.length - 1;
        }
        for (int i = idx; i < QUALITY_ORDER.length; i++) {
            if (list.contains(QUALITY_ORDER[i])) {
                return QUALITY_ORDER[i];
            }
        }
        for (int i = QUALITY_ORDER.length - 1; i >= 0; i--) {
            if (list.contains(QUALITY_ORDER[i])) {
                return QUALITY_ORDER[i];
            }
        }
        return qualityList[0];
    }

    private static String normalizeQuality(String quality) {
        String q = quality == null ? "" : quality.toLowerCase();
        switch (q) {
            case "128k":
                return "low";
            case "320k":
                return "standard";
            case "flac":
                return "lossless";
            case "flac24bit":
                return "flac24bit";
            default:
                return "128k";
        }
    }

    private static String normalizeKeyword(String keyword) {
        if (keyword == null) {
            return "";
        }
        return keyword
                .replaceAll("(?i)\\(\\s*Live\\s*\\)", "")
                .replaceAll("\\([^)]*\\)", "")
                .replaceAll("\\s+", "")
                .replaceAll("[^\\w\\u4e00-\\u9fa5]", "")
                .trim()
                .toLowerCase();
    }

    private static List<Keyword> buildSearchKeywords(Song song) {
        List<Keyword> list = new ArrayList<>();
        String name = song.name;
        String album = song.album;
        String singer = song.singer;
        if (!isEmpty(name) && !isEmpty(album)) {
            String kw = normalizeKeyword(name + album);
            if (!kw.isEmpty()) {
                list.add(new Keyword(kw, true));
            }
        }
        if (!isEmpty(name) && !isEmpty(singer)) {
            String kw = normalizeKeyword(name + singer);
            if (!kw.isEmpty()) {
                list.add(new Keyword(kw, true));
            }
        }
        if (!isEmpty(name)) {
            String kw = normalizeKeyword(name);
            if (!kw.isEmpty()) {
                list.add(new Keyword(kw, false));
            }
        }
        return list;
    }

    private static boolean titleMatch(String a, String b) {
        String na = normalizeKeyword(a);
        String nb = normalizeKeyword(b);
        if (na.isEmpty() || nb.isEmpty()) {
            return true;
        }
        return na.contains(nb) || nb.contains(na);
    }

    private static String nestedStr(JSONObject o, String key) {
        if (o == null) {
            return "";
        }
        String v = o.optString(key, "");
        if (!v.isEmpty()) {
            return v;
        }
        JSONObject d = o.optJSONObject("data");
        return d != null ? d.optString(key, "") : "";
    }

    private static boolean songInfoMatch(JSONObject data, Song song) {
        String songName = nestedStr(data, "song");
        String singer = nestedStr(data, "singer");
        String album = nestedStr(data, "album");
        if (!titleMatch(songName, song.name)) {
            return false;
        }
        if (!isEmpty(song.singer) && !isEmpty(singer) && !titleMatch(singer, song.singer)) {
            return false;
        }
        String songAlbum = song.album;
        if (!isEmpty(songAlbum) && !isEmpty(album) && !titleMatch(album, songAlbum)) {
            return false;
        }
        return true;
    }

    private static boolean songTitleMatch(JSONObject data, Song song) {
        if (!titleMatch(data.optString("title", ""), song.name)) {
            return false;
        }
        if (!isEmpty(song.singer) && !isEmpty(data.optString("artist", ""))
                && !titleMatch(data.optString("artist", ""), song.singer)) {
            return false;
        }
        String album = song.album;
        if (!isEmpty(album) && !isEmpty(data.optString("album", ""))
                && !titleMatch(data.optString("album", ""), album)) {
            return false;
        }
        return true;
    }

    private static JSONObject parseMessageSongInfo(String message) {
        if (message == null) {
            return null;
        }
        JSONObject r = new JSONObject();
        boolean hasSong = false;
        for (String line : message.split("\n")) {
            try {
                if (line.startsWith("歌名：")) {
                    r.put("song", line.substring(3).trim());
                    hasSong = true;
                } else if (line.startsWith("歌手：")) {
                    r.put("singer", line.substring(3).trim());
                } else if (line.startsWith("专辑：")) {
                    r.put("album", line.substring(3).trim());
                }
            } catch (Exception ignored) {
            }
        }
        return hasSong ? r : null;
    }

    private static String getHashOrMid(Song song) {
        return firstNonEmpty(song.id);
    }

    private static QQId getQQSongId(Song song) {
        String id = song == null ? "" : song.id;
        if (id == null || id.isEmpty()) {
            return null;
        }
        // 原脚本还读取 meta.qq.mid / meta.qq.songid；汽水搜索结果不携带 meta，故此处仅按 id 区分。
        if (id.matches("\\d+")) {
            return new QQId("songid", id);
        }
        return new QQId("mid", id);
    }

    private static String qualityToSuyinQQ(String quality) {
        String q = quality == null ? "128k" : quality.toLowerCase();
        if ("flac24bit".equals(q)) {
            return "hires";
        }
        if ("192k".equals(q)) {
            return "320k";
        }
        if (QUALITY_TO_SUYIN_QQ_BR.containsKey(q)) {
            return q;
        }
        return "128k";
    }

    private static String qualityToNetease(String quality) {
        String q = quality == null ? "128k" : quality.toLowerCase();
        if ("flac".equals(q) || "flac24bit".equals(q) || "hires".equals(q)
                || "master".equals(q) || "atmos".equals(q)) {
            return "lossless";
        }
        if ("320k".equals(q) || "192k".equals(q)) {
            return "exhigh";
        }
        return "standard";
    }

    private static String getPlatformSongId(String platform, Song song) {
        if ("kg".equals(platform)) {
            return firstNonEmpty(song.id);
        }
        if ("tx".equals(platform)) {
            QQId qq = getQQSongId(song);
            if (qq != null) {
                return qq.value;
            }
        }
        return firstNonEmpty(song.id);
    }

    private static String validateUrl(String url, String sourceName) throws Exception {
        if (url == null || url.isEmpty()) {
            throw new Exception(sourceName + "返回空URL");
        }
        if (!HTTP_URL_REGEX.matcher(url.trim()).find()) {
            throw new Exception(sourceName + "非法URL格式");
        }

        // 新增：检查链接是否真的有效（防止返回 404 的假链接）
        try {
            java.net.URL u = new java.net.URL(url.trim());
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) u.openConnection();
            conn.setRequestMethod("GET"); // 很多服务器不支持 HEAD，所以用 GET
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(3000);
            // 只请求 1 个字节，避免完整下载
            conn.setRequestProperty("Range", "bytes=0-0");
            conn.connect();

            int code = conn.getResponseCode();
            conn.disconnect();

            // 200 是成功，206 是部分内容（Range 请求成功），3xx 是重定向（这里简单处理，如果 HttpClient 能自动处理最好）
            if (code >= 400) {
                throw new Exception(sourceName + "链接失效 HTTP " + code);
            }
        } catch (Exception e) {
            // 如果是网络超时、DNS 错误等，也视为失败，继续回退
            throw new Exception(sourceName + "链接不可用: " + e.getMessage());
        }

        return url;
    }

    private static String buildCacheKey(String prefix, Song song, String quality) {
        return prefix + "_" + song.name + "_" + song.singer + "_" + song.album + "_" + quality;
    }

    private static String getCachedUrl(String key) {
        synchronized (URL_CACHE) {
            CacheEntry e = URL_CACHE.get(key);
            if (e == null) {
                return null;
            }
            if (System.currentTimeMillis() - e.ts >= CACHE_TTL_MS) {
                URL_CACHE.remove(key);
                return null;
            }
            return e.url;
        }
    }

    private static void setCachedUrl(String key, String url) {
        synchronized (URL_CACHE) {
            URL_CACHE.remove(key);
            URL_CACHE.put(key, new CacheEntry(url));
            if (URL_CACHE.size() > CACHE_MAX_SIZE) {
                Iterator<String> it = URL_CACHE.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
        }
    }

    private static Object httpGetWithFallback(String url, Map<String, String> params, int timeout)
            throws Exception {
        List<String> urls = new ArrayList<>();
        if (QISHUI_API_HTTPS.equals(url)) {
            urls.add(QISHUI_API_HTTPS);
            urls.add(QISHUI_API_HTTP);
        } else {
            urls.add(url);
        }
        Exception last = null;
        for (String u : urls) {
            try {
                String full = HttpClient.appendQuery(u, params);
                HttpClient.Response r = HttpClient.request(full, "GET", null, null, timeout);
                String rawBody = r.body == null ? "" : r.body;
                if (rawBody.length() > 500) {
                    rawBody = rawBody.substring(0, 500);
                }
                Log.d(TAG, "GET " + full + " -> " + r.statusCode + " body=" + rawBody);
                if (r.statusCode >= 300) {
                    String bodySnippet = r.body == null ? "" : r.body;
                    if (bodySnippet.length() > 200) {
                        bodySnippet = bodySnippet.substring(0, 200);
                    }
                    throw new IOException("HTTP " + r.statusCode + " " + bodySnippet);
                }
                return HttpClient.parseJson(r.body);
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new Exception("汽水VIP请求失败");
    }

    // ---- 小工具 ----
    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    /** 从 HTML 里截出从 from 之后第一个 `{` 开始的完整 JSON 对象（按括号配对，忽略字符串内的括号）。 */
    private static String extractJsonObject(String html, int from) {
        if (html == null) {
            return null;
        }
        int start = html.indexOf('{', Math.max(0, from));
        if (start < 0) {
            return null;
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < html.length(); i++) {
            char c = html.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return html.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    private static JSONObject toJsonObject(Object o) {
        if (o instanceof JSONObject) {
            return (JSONObject) o;
        }
        if (o instanceof JSONArray) {
            return ((JSONArray) o).optJSONObject(0);
        }
        return null;
    }

    private static String optStringOrNull(JSONObject o, String key) {
        if (o == null || !o.has(key) || o.isNull(key)) {
            return null;
        }
        return o.optString(key, null);
    }

    private static String strValue(JSONObject o, String key) {
        Object v = o == null ? null : o.opt(key);
        if (v == null) {
            return null;
        }
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length(); i++) {
                if (i > 0) {
                    sb.append(" / ");
                }
                sb.append(a.optString(i, ""));
            }
            return sb.toString();
        }
        return String.valueOf(v);
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) {
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return "";
    }

    private static boolean isEmpty(String s) {
        return s == null || s.isEmpty();
    }

    private static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}