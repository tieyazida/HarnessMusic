package com.tieyazida.claudemusic.model;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 统一歌曲模型。搜索/播放共用。
 */
public class Song {
    public String id = "";
    public String name = "";
    public String singer = "";
    public String album = "";
    public int duration = 0; // 秒
    public String pic = "";
    public String source = "qsvip"; // 音源标识：qsvip / wy / tx / kw / kg / mg / local
    /** 原音源失败后，实际借用的音源（如 kg 失败后改用 kw）；空串表示与 source 相同。 */
    public String playSource = "";
    /** 用户在播放页手动选择的音源（wy/tx/kg/kw）；空串表示自动选择（原音源失效时会自动切换），
     *  非空时只尝试该音源，失败不再跨源兜底。 */
    public String manualSource = "";
    public String localUri = "";    // 本地音乐 / 已下载文件的 content:// URI
    /** 官方音源给出的文件格式（flac / mp3 / ...），仅用于下载命名兜底。 */
    public String ext = "";
    /** 官方音源的各档 ID，形如 "128:hash;320:hash;sq:hash;res:hash"（酷狗）。 */
    public String alts = "";
    /** 官方音源自报的文件体积（字节），0 表示未知。 */
    public long sizeBytes = 0;
    /** 平台标记的付费/VIP 曲目（网易云 fee=1、QQ payplay=1 等），仅用于列表角标。 */
    public boolean vip;

    public Song() {
    }

    public Song(String id, String name, String singer, String album, int duration, String pic, String source) {
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.singer = singer == null ? "" : singer;
        this.album = album == null ? "" : album;
        this.duration = duration;
        this.pic = pic == null ? "" : pic;
        this.source = source == null ? "qsvip" : source;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("name", name);
            o.put("singer", singer);
            o.put("album", album);
            o.put("duration", duration);
            o.put("pic", pic);
            o.put("source", source);
            o.put("playSource", playSource);
            o.put("manualSource", manualSource);
            o.put("localUri", localUri);
            o.put("ext", ext);
            o.put("alts", alts);
            o.put("sizeBytes", sizeBytes);
            o.put("vip", vip);
        } catch (JSONException ignored) {
        }
        return o;
    }

    public boolean isLocal() {
        return "local".equals(source);
    }

    /** 实际播放来源：优先跨源兜底后的实际音源，其次是用户手动选择的音源，最后是原音源。 */
    public String playbackSource() {
        if (playSource != null && !playSource.isEmpty()) {
            return playSource;
        }
        if (manualSource != null && !manualSource.isEmpty()) {
            return manualSource;
        }
        return source;
    }

    public static Song fromJson(JSONObject o) {
        Song s = new Song();
        if (o == null) return s;
        s.id = o.optString("id", "");
        s.name = o.optString("name", "");
        s.singer = o.optString("singer", "");
        s.album = o.optString("album", "");
        s.duration = o.optInt("duration", 0);
        s.pic = o.optString("pic", "");
        s.source = o.optString("source", "qsvip");
        s.playSource = o.optString("playSource", "");
        s.manualSource = o.optString("manualSource", "");
        s.localUri = o.optString("localUri", "");
        s.ext = o.optString("ext", "");
        s.alts = o.optString("alts", "");
        s.sizeBytes = o.optLong("sizeBytes", 0);
        s.vip = o.optBoolean("vip", false);
        return s;
    }
}
