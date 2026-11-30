package com.tieyazida.claudemusic.api;

import android.util.Log;

import com.tieyazida.claudemusic.model.Song;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 酷我音乐官方接口（移植自 LenoMusic 的 kuwo_core.leno / kuwo_des.leno）。
 *
 * <ul>
 *   <li>搜索：{@code search.kuwo.cn/r.s}，带 {@code mobi=1} 时返回标准双引号 JSON
 *       （不带该参数是单引号伪 JSON，org.json 无法解析）；</li>
 *   <li>取直链：{@code mobi.kuwo.cn/mobi.s}，q 参数为 DES 变体加密的查询串，文本响应里
 *       取 {@code url=} 一行，截到第一个 {@code $} 为止；</li>
 *   <li>官方接口按 UA 风控：必须用 {@code okhttp/3.10.0}，桌面 Chrome UA 会拿到空响应；</li>
 *   <li>官方失败时再走第三方（nxinxz → haitangw）兜底。</li>
 * </ul>
 */
public final class KuwoApi {

    private static final String TAG = "KuwoApi";
    private static final String SEARCH_API = "http://search.kuwo.cn/r.s";
    private static final String MOBI_API = "http://mobi.kuwo.cn/mobi.s";
    private static final String OFFICIAL_UA = "okhttp/3.10.0";
    private static final String FILE_SAFE_CHARS = "\\/:*?\"<>|";

    private KuwoApi() {
    }

    /** 搜索酷我；网络或解析失败抛异常，单条脏数据只跳过该条。 */
    public static List<Song> search(String keyword, int page, int pageSize) throws Exception {
        List<Song> list = new ArrayList<>();
        if (keyword == null || keyword.trim().isEmpty()) {
            return list;
        }
        Map<String, String> params = new HashMap<>();
        params.put("vipver", "1");
        params.put("client", "kt");
        params.put("ft", "music");
        params.put("cluster", "0");
        params.put("strategy", "2012");
        params.put("encoding", "utf8");
        params.put("rformat", "json");
        params.put("mobi", "1");
        params.put("issubtitle", "1");
        params.put("show_copyright_off", "1");
        params.put("pn", String.valueOf(Math.max(0, page - 1)));
        params.put("rn", String.valueOf(Math.max(1, pageSize)));
        params.put("all", keyword);

        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", HttpClient.MOBILE_UA);
        HttpClient.Response resp = HttpClient.request(
                HttpClient.appendQuery(SEARCH_API, params), "GET", headers, null, 12000);
        if (resp.statusCode >= 400) {
            throw new Exception("酷我搜索 HTTP " + resp.statusCode);
        }
        JSONObject root = asObject(HttpClient.parseJson(resp.body));
        JSONArray items = root == null ? null : root.optJSONArray("abslist");
        if (items == null) {
            return list;
        }
        for (int i = 0; i < items.length(); i++) {
            try {
                JSONObject raw = items.optJSONObject(i);
                Song song = parseSong(raw);
                if (song != null) {
                    list.add(song);
                }
            } catch (Exception e) {
                // 单条脏数据（例如 "zpMb" 这种非数字体积）只丢这一条
                Log.w(TAG, "酷我单曲解析失败: " + e.getMessage());
            }
        }
        return list;
    }

    private static Song parseSong(JSONObject d) {
        if (d == null) {
            return null;
        }
        String rid = d.optString("MUSICRID", "");
        if (rid.startsWith("MUSIC_")) {
            rid = rid.substring(6);
        }
        String name = d.optString("SONGNAME", "");
        if (rid.isEmpty() || name.isEmpty()) {
            return null;
        }
        String minfo = d.optString("MINFO", "");
        String ext = bestField(minfo, "format").toLowerCase(Locale.US);
        long size = bestSizeBytes(minfo);

        Song song = new Song(rid, name, d.optString("ARTIST", ""), d.optString("ALBUM", ""),
                d.optInt("DURATION", 0), cover(d), "kw");
        song.ext = ext;
        song.sizeBytes = size;
        return song;
    }

    private static String cover(JSONObject d) {
        String pic = d.optString("web_albumpic_short", "");
        if (pic.isEmpty()) {
            return "";
        }
        if (pic.startsWith("http")) {
            return pic;
        }
        return "https://img1.kuwo.cn/star/albumcover/" + pic;
    }

    // ---------------- MINFO 解析 ----------------

    /** 从一段 "level:ff,bitrate:2000,format:flac,size:52.83Mb" 里取 key 的值。 */
    private static String fieldOf(String text, String key) {
        if (text == null) {
            return "";
        }
        String needle = key + ":";
        int pos = text.indexOf(needle);
        if (pos < 0) {
            return "";
        }
        int start = pos + needle.length();
        int end = text.length();
        int comma = text.indexOf(',', start);
        int semicolon = text.indexOf(';', start);
        if (comma >= 0 && comma < end) {
            end = comma;
        }
        if (semicolon >= 0 && semicolon < end) {
            end = semicolon;
        }
        return text.substring(start, end).trim();
    }

    /** 体积可以容忍 "43.64Mb" / "999.06Kb" / "zpMb"（认不出返回 -1）。 */
    private static long parseCellSize(String raw) {
        if (raw == null) {
            return -1;
        }
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.isEmpty()) {
            return -1;
        }
        double factor;
        if (s.endsWith("kb")) {
            factor = 1024d;
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("mb")) {
            factor = 1048576d;
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("gb")) {
            factor = 1073741824d;
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("b")) {
            factor = 1d;
            s = s.substring(0, s.length() - 1);
        } else {
            return -1;
        }
        s = s.trim();
        if (!s.matches("\\d+(\\.\\d+)?")) {
            return -1;
        }
        return (long) (Double.parseDouble(s) * factor);
    }

    /** 取 MINFO 中体积最大、且格式可下载的那一档的字段值。 */
    private static String bestField(String minfo, String key) {
        if (minfo == null || minfo.isEmpty()) {
            return "";
        }
        long best = -1;
        String bestValue = "";
        for (String level : minfo.split(";")) {
            String format = fieldOf(level, "format").toLowerCase(Locale.US);
            if (!isPlayable(format)) {
                continue;
            }
            long size = parseCellSize(fieldOf(level, "size"));
            if (size > best) {
                best = size;
                bestValue = fieldOf(level, key);
            }
        }
        return bestValue;
    }

    private static long bestSizeBytes(String minfo) {
        if (minfo == null || minfo.isEmpty()) {
            return 0;
        }
        long best = -1;
        for (String level : minfo.split(";")) {
            String format = fieldOf(level, "format").toLowerCase(Locale.US);
            if (!isPlayable(format)) {
                continue;
            }
            long size = parseCellSize(fieldOf(level, "size"));
            if (size > best) {
                best = size;
            }
        }
        return Math.max(0, best);
    }

    private static boolean isPlayable(String format) {
        return "flac".equals(format) || "mp3".equals(format) || "m4a".equals(format)
                || "aac".equals(format) || "wav".equals(format) || "ape".equals(format);
    }

    // ---------------- 歌词 ----------------

    private static final String LYRIC_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";

    /**
     * 取酷我歌词：{@code m.kuwo.cn/newh5/singles/songinfoandlrc} 返回 JSON
     * （{@code data.lrclist}），这里拼回标准 LRC。
     */
    public static String lyric(String rid) {
        if (rid == null || rid.isEmpty()) {
            return "";
        }
        try {
            String url = "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId="
                    + rid + "&httpsStatus=1";
            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", LYRIC_UA);
            headers.put("Referer", "https://m.kuwo.cn/");
            HttpClient.Response resp = HttpClient.request(url, "GET", headers, null, 10000);
            if (resp.statusCode >= 400) {
                return "";
            }
            JSONObject root = asObject(HttpClient.parseJson(resp.body));
            JSONObject data = root == null ? null : root.optJSONObject("data");
            JSONArray lines = data == null ? null : data.optJSONArray("lrclist");
            if (lines == null || lines.length() == 0) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.length(); i++) {
                JSONObject line = lines.optJSONObject(i);
                if (line == null) {
                    continue;
                }
                String text = line.optString("lineLyric", "");
                if (text == null) {
                    continue;
                }
                text = text.trim();
                if (text.isEmpty()) {
                    continue;
                }
                double seconds = line.optDouble("time", 0);
                long ms = Math.round(seconds * 1000d);
                sb.append(LyricUtil.formatTag(ms)).append(text).append('\n');
            }
            String lrc = sb.toString();
            return LyricUtil.hasTimedLine(lrc) ? lrc : "";
        } catch (Exception e) {
            Log.w(TAG, "酷我歌词获取失败: " + e.getMessage());
            return "";
        }
    }

    // ---------------- 取直链 ----------------

    /** 官方 mobi 优先（flac → mp3），失败再走第三方兜底。返回空串表示拿不到。 */
    public static String directUrl(String rid, String quality) {
        if (rid == null || rid.isEmpty()) {
            return "";
        }
        boolean lossless = quality != null
                && (quality.contains("flac") || quality.contains("24") || quality.contains("hires"));
        String link = officialUrl(rid, lossless ? "flac" : "mp3");
        if (!link.isEmpty()) {
            return link;
        }
        if (!lossless) {
            link = officialUrl(rid, "flac");
            if (!link.isEmpty()) {
                return link;
            }
        } else {
            link = officialUrl(rid, "mp3");
            if (!link.isEmpty()) {
                return link;
            }
        }
        return thirdPartyUrl(rid);
    }

    /** mobi.s 官方直链；失败返回空串。 */
    public static String officialUrl(String rid, String format) {
        String query = "user=0&corp=kuwo&source=kwplayer_ar_5.1.0.0_B_jiakong_vh.apk"
                + "&p2p=1&type=convert_url2&sig=0&format=" + format + "&rid=" + rid;
        try {
            String q = URLEncoder.encode(KuwoDes.encryptQuery(query), "UTF-8");
            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", OFFICIAL_UA);
            HttpClient.Response resp = HttpClient.request(
                    MOBI_API + "?f=kuwo&q=" + q, "GET", headers, null, 15000);
            if (resp.statusCode >= 400 || resp.body == null) {
                return "";
            }
            return extractUrl(resp.body);
        } catch (Exception e) {
            Log.w(TAG, "酷我官方取链失败(" + format + "): " + e.getMessage());
            return "";
        }
    }

    /** 纯文本响应 → 直链；参数之间用 '$' 分隔，取到第一个 '$' 为止。 */
    static String extractUrl(String body) {
        if (body == null) {
            return "";
        }
        for (String raw : body.split("\n")) {
            String line = raw.trim();
            if (!line.startsWith("url=")) {
                continue;
            }
            String link = line.substring(4).trim();
            int cut = link.length();
            int dollar = link.indexOf('$');
            if (dollar >= 0 && dollar < cut) {
                cut = dollar;
            }
            int space = link.indexOf(' ');
            if (space >= 0 && space < cut) {
                cut = space;
            }
            String candidate = link.substring(0, cut).trim();
            if (candidate.startsWith("http")) {
                return candidate;
            }
        }
        return "";
    }

    /** 第三方兜底：nxinxz → haitangw。 */
    private static String thirdPartyUrl(String rid) {
        String[] apis = {
                "http://music.nxinxz.com/kw.php?id=" + rid + "&level=lossless&type=json",
                "https://musicapi.haitangw.net/music/kw.php?id=" + rid + "&level=lossless&type=json"
        };
        for (String api : apis) {
            try {
                HttpClient.Response resp = HttpClient.request(api, "GET", null, null, 10000);
                if (resp.statusCode >= 400) {
                    continue;
                }
                JSONObject payload = asObject(HttpClient.parseJson(resp.body));
                JSONObject data = payload == null ? null : payload.optJSONObject("data");
                String link = data == null ? "" : data.optString("url", "");
                if (link.startsWith("http")) {
                    return link;
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    /** 从直链后缀推断真实扩展名（比 MINFO 里宣传的档位更可信）。 */
    public static String extFromUrl(String link) {
        if (link == null) {
            return "";
        }
        String low = link.toLowerCase(Locale.US);
        int query = low.indexOf('?');
        if (query >= 0) {
            low = low.substring(0, query);
        }
        for (String ext : new String[]{"flac", "mp3", "m4a", "ogg", "wav", "ape", "aac"}) {
            if (low.endsWith("." + ext)) {
                return ext;
            }
        }
        return "";
    }

    private static JSONObject asObject(Object o) {
        return o instanceof JSONObject ? (JSONObject) o : null;
    }

    /** 落盘文件名：去掉文件系统非法字符。 */
    public static String sanitizeFileName(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            sb.append(FILE_SAFE_CHARS.indexOf(c) >= 0 ? '_' : c);
        }
        return sb.toString().trim();
    }
}
