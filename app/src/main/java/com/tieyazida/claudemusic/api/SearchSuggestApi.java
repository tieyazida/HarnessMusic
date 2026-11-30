package com.tieyazida.claudemusic.api;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 搜索联想：按当前平台拉取「输入中」的候选歌名 / 歌手 / 关键词。
 *
 * <p>各平台都使用轻量的联想接口（而不是完整搜索），失败时返回空列表，
 * 由界面回退到「直接搜索」一项，保证输入时永远有反馈。</p>
 */
public final class SearchSuggestApi {

    private static final String TAG = "SearchSuggestApi";

    /** 一条联想项：显示用标题/副标题，以及点击后真正用于搜索的关键词。 */
    public static final class Item {
        public final String title;
        public final String subtitle;
        public final String query;

        public Item(String title, String subtitle, String query) {
            this.title = title == null ? "" : title;
            this.subtitle = subtitle == null ? "" : subtitle;
            String q = query == null ? "" : query.trim();
            this.query = q.isEmpty() ? this.title : q;
        }
    }

    private SearchSuggestApi() {
    }

    /**
     * 拉取联想列表。网络异常不会抛出，返回空列表。
     *
     * @param keyword 用户已输入的关键词
     * @param source  wy=网易云 / tx=QQ音乐 / kg=酷狗 / kw=酷我
     * @param limit   最多返回多少条
     */
    public static List<Item> suggest(String keyword, String source, int limit) {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty() || limit <= 0) {
            return new ArrayList<>();
        }
        List<Item> items = new ArrayList<>();
        try {
            if ("tx".equals(source)) {
                items.addAll(suggestQQ(kw, limit));
            } else if ("kg".equals(source)) {
                items.addAll(suggestKugou(kw, limit));
            } else if ("kw".equals(source)) {
                items.addAll(suggestKuwo(kw, limit));
            } else {
                items.addAll(suggestNetease(kw, limit));
            }
        } catch (Exception e) {
            Log.w(TAG, "联想失败(" + source + "): " + e.getMessage());
        }
        return dedupe(items, limit);
    }

    // ---------------- 各平台联想 ----------------

    private static List<Item> suggestNetease(String kw, int limit) throws Exception {
        Object res = HttpClient.getJson("https://music.163.com/api/search/suggest/web",
                params("s", kw, "limit", String.valueOf(expand(limit))), 5000);
        JSONObject root = obj(res);
        JSONObject result = root == null ? null : root.optJSONObject("result");
        List<Item> items = new ArrayList<>();
        if (result == null) {
            return items;
        }
        JSONArray songs = result.optJSONArray("songs");
        if (songs != null) {
            for (int i = 0; i < songs.length(); i++) {
                JSONObject raw = songs.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String name = clean(raw.optString("name"));
                if (name.isEmpty()) {
                    continue;
                }
                String singer = joinNames(raw.optJSONArray("artists"), "/");
                items.add(new Item(name, singer, query(name, singer)));
            }
        }
        JSONArray artists = result.optJSONArray("artists");
        if (artists != null) {
            for (int i = 0; i < artists.length(); i++) {
                JSONObject raw = artists.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String name = clean(raw.optString("name"));
                if (!name.isEmpty()) {
                    items.add(new Item(name, "歌手", name));
                }
            }
        }
        return items;
    }

    private static List<Item> suggestQQ(String kw, int limit) throws Exception {
        Object res = HttpClient.getJson("https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg",
                params("key", kw, "format", "json"), 5000);
        JSONObject root = obj(res);
        JSONObject data = root == null ? null : root.optJSONObject("data");
        List<Item> items = new ArrayList<>();
        if (data == null) {
            return items;
        }
        JSONObject song = data.optJSONObject("song");
        JSONArray songs = song == null ? null : song.optJSONArray("itemlist");
        if (songs != null) {
            for (int i = 0; i < songs.length(); i++) {
                JSONObject raw = songs.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String name = clean(raw.optString("name"));
                if (name.isEmpty()) {
                    continue;
                }
                String singer = clean(raw.optString("singer"));
                items.add(new Item(name, singer, query(name, singer)));
            }
        }
        JSONObject singerObj = data.optJSONObject("singer");
        JSONArray singers = singerObj == null ? null : singerObj.optJSONArray("itemlist");
        if (singers != null) {
            for (int i = 0; i < singers.length(); i++) {
                JSONObject raw = singers.optJSONObject(i);
                if (raw == null) {
                    continue;
                }
                String name = clean(raw.optString("name"));
                if (!name.isEmpty()) {
                    items.add(new Item(name, "歌手", name));
                }
            }
        }
        return items;
    }

    private static List<Item> suggestKugou(String kw, int limit) throws Exception {
        Object res = HttpClient.getJson("https://searchtip.kugou.com/getSearchTip",
                params("keyword", kw,
                        "MeidaType", "1",
                        "AlbumId", "0",
                        "IsQueryCorrect", "true"), 5000);
        JSONArray groups;
        if (res instanceof JSONArray) {
            groups = (JSONArray) res;
        } else {
            JSONObject root = obj(res);
            groups = root == null ? null : root.optJSONArray("data");
        }
        List<Item> items = new ArrayList<>();
        if (groups == null || groups.length() == 0) {
            return items;
        }
        JSONObject first = groups.optJSONObject(0);
        JSONArray records = first == null ? null : first.optJSONArray("RecordDatas");
        if (records == null) {
            return items;
        }
        for (int i = 0; i < records.length(); i++) {
            JSONObject raw = records.optJSONObject(i);
            if (raw == null) {
                continue;
            }
            String hint = clean(raw.optString("HintInfo"));
            // 与输入完全相同的关键词没必要再占一行（顶部已经有「搜索 xxx」）。
            if (!hint.isEmpty() && !hint.equalsIgnoreCase(kw)) {
                items.add(new Item(hint, "", hint));
            }
        }
        return items;
    }

    private static List<Item> suggestKuwo(String kw, int limit) throws Exception {
        // mobi=1 时 r.s 返回标准 JSON；不带时是单引号的伪 JSON，无法直接解析。
        Object res = HttpClient.getJson("http://search.kuwo.cn/r.s",
                params("all", kw,
                        "ft", "music",
                        "itemset", "web_2013",
                        "client", "kt",
                        "pn", "0",
                        "rn", String.valueOf(expand(limit)),
                        "rformat", "json",
                        "encoding", "utf8",
                        "mobi", "1"), 6000);
        JSONObject root = obj(res);
        JSONArray list = root == null ? null : root.optJSONArray("abslist");
        List<Item> items = new ArrayList<>();
        if (list == null) {
            return items;
        }
        for (int i = 0; i < list.length(); i++) {
            JSONObject raw = list.optJSONObject(i);
            if (raw == null) {
                continue;
            }
            String name = clean(raw.optString("NAME", raw.optString("SONGNAME")));
            if (name.isEmpty()) {
                continue;
            }
            String singer = clean(raw.optString("ARTIST"));
            items.add(new Item(name, singer, query(name, singer)));
        }
        return items;
    }

    // ---------------- 工具方法 ----------------

    private static int expand(int limit) {
        return Math.min(Math.max(limit * 2, 10), 30);
    }

    private static String query(String name, String singer) {
        if (singer == null || singer.isEmpty()) {
            return name;
        }
        int split = singer.indexOf('/');
        String first = split > 0 ? singer.substring(0, split) : singer;
        first = first.trim();
        return first.isEmpty() ? name : name + " " + first;
    }

    private static String joinNames(JSONArray array, String sep) {
        if (array == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o == null) {
                continue;
            }
            String name = clean(o.optString("name"));
            if (name.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(sep);
            }
            sb.append(name);
        }
        return sb.toString();
    }

    /** 去掉接口里偶尔混进来的高亮标签和 HTML 实体。 */
    private static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace("<em>", "").replace("</em>", "")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">");
        return s.trim();
    }

    private static List<Item> dedupe(List<Item> items, int limit) {
        List<Item> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Item item : items) {
            if (item == null || item.title.isEmpty()) {
                continue;
            }
            String key = (item.title + "|" + item.subtitle).toLowerCase(Locale.ROOT);
            if (!seen.add(key)) {
                continue;
            }
            out.add(item);
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }

    private static JSONObject obj(Object o) {
        return o instanceof JSONObject ? (JSONObject) o : null;
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(kv[i], kv[i + 1]);
        }
        return map;
    }
}
