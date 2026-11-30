package com.tieyazida.claudemusic.player;

import android.content.Context;
import android.content.SharedPreferences;

import com.tieyazida.claudemusic.model.Song;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 收藏 / 播放历史 的本地持久化（SharedPreferences + JSON）。
 */
public final class LibraryStore {
    private static final String PREFS = "claude_music_library";
    private static final String KEY_FAV = "favorites";
    private static final String KEY_HISTORY = "history";
    private static final String KEY_SEARCH_HISTORY = "search_history";
    private static final String KEY_SESSION_PLAYLIST = "session_playlist";
    private static final String KEY_SESSION_INDEX = "session_index";
    private static final String KEY_SESSION_POSITION = "session_position";
    private static final String KEY_SESSION_MODE = "session_mode";
    private static final String KEY_PLAYLISTS = "playlists";
    private static final String KEY_PLAYLIST_SOURCES = "playlist_sources";
    private static final String KEY_QUALITY = "quality";
    private static final String KEY_DOWNLOADS = "downloads";
    private static final String KEY_PLAYLIST_COVERS = "playlist_covers";
    private static final int MAX_HISTORY = 100;
    private static final int MAX_SEARCH_HISTORY = 10;

    private final SharedPreferences prefs;
    private final Context context;
    private final List<DownloadsListener> downloadListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile LibraryStore instance;
    /** 解析后的歌单缓存，避免每次刷新都重新解析整份 JSON。 */
    private Map<String, List<Song>> playlistsCache;
    /** 收藏/下载的歌曲键集合，列表滚动时逐行判断不用再解析 JSON。 */
    private final Map<String, Set<String>> keySetCache = new java.util.concurrent.ConcurrentHashMap<>();

    private LibraryStore(Context c) {
        context = c.getApplicationContext();
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static LibraryStore get(Context c) {
        if (instance == null) {
            synchronized (LibraryStore.class) {
                if (instance == null) {
                    instance = new LibraryStore(c);
                }
            }
        }
        return instance;
    }

    /**
     * 预加载本地数据（在后台线程调用）。
     *
     * <p>SharedPreferences 首次读取要整份解析 XML，数据量大时会耗时数秒；
     * 在启动页阶段把它放到后台完成，主线程后续读取就不会被卡住。</p>
     */
    public void preload() {
        prefs.getString(KEY_QUALITY, "320k");
    }

    // ---------------- 收藏 ----------------

    public List<Song> getFavorites() {
        return readList(KEY_FAV);
    }

    public boolean isFavorite(Song song) {
        if (song == null) {
            return false;
        }
        return songKeys(KEY_FAV).contains(songKey(song));
    }

    public void toggleFavorite(Song song) {
        if (song == null) {
            return;
        }
        List<Song> list = readList(KEY_FAV);
        Song existing = null;
        for (Song s : list) {
            if (sameSong(s, song)) {
                existing = s;
                break;
            }
        }
        if (existing != null) {
            list.remove(existing);
        } else {
            list.add(0, song);
        }
        writeList(KEY_FAV, list);
    }

    // ---------------- 历史 ----------------

    public List<Song> getHistory() {
        return readList(KEY_HISTORY);
    }

    public void addHistory(Song song) {
        if (song == null || song.name == null || song.name.isEmpty()) {
            return;
        }
        List<Song> list = readList(KEY_HISTORY);
        Song existing = null;
        for (Song s : list) {
            if (sameSong(s, song)) {
                existing = s;
                break;
            }
        }
        if (existing != null) {
            list.remove(existing);
        }
        list.add(0, song);
        if (list.size() > MAX_HISTORY) {
            list = new ArrayList<>(list.subList(0, MAX_HISTORY));
        }
        writeList(KEY_HISTORY, list);
    }

    public void clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply();
    }

    // ---------------- 搜索历史 ----------------

    public List<String> getSearchHistory() {
        List<String> list = new ArrayList<>();
        String json = prefs.getString(KEY_SEARCH_HISTORY, null);
        if (json == null) {
            return list;
        }
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) {
                    list.add(s);
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public void addSearchHistory(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return;
        }
        String kw = keyword.trim();
        List<String> list = getSearchHistory();
        list.remove(kw);
        list.add(0, kw);
        if (list.size() > MAX_SEARCH_HISTORY) {
            list = new ArrayList<>(list.subList(0, MAX_SEARCH_HISTORY));
        }
        JSONArray arr = new JSONArray();
        for (String s : list) {
            arr.put(s);
        }
        prefs.edit().putString(KEY_SEARCH_HISTORY, arr.toString()).apply();
    }

    public void clearSearchHistory() {
        prefs.edit().remove(KEY_SEARCH_HISTORY).apply();
    }

    // ---------------- 下载 ----------------

    /** 下载列表变化监听（用于「下载音乐」页面即时刷新）。 */
    public interface DownloadsListener {
        void onDownloadsChanged();
    }

    public void addDownloadsListener(DownloadsListener listener) {
        if (listener != null && !downloadListeners.contains(listener)) {
            downloadListeners.add(listener);
        }
    }

    public void removeDownloadsListener(DownloadsListener listener) {
        downloadListeners.remove(listener);
    }

    private void notifyDownloadsChanged() {
        for (DownloadsListener l : downloadListeners) {
            l.onDownloadsChanged();
        }
    }

    public List<Song> getDownloads() {
        return readList(KEY_DOWNLOADS);
    }

    public boolean isDownloaded(Song song) {
        if (song == null) {
            return false;
        }
        return songKeys(KEY_DOWNLOADS).contains(songKey(song));
    }

    public void addDownload(Song song) {
        if (song == null) {
            return;
        }
        List<Song> list = readList(KEY_DOWNLOADS);
        Song existing = null;
        for (Song s : list) {
            if (sameSong(s, song)) {
                existing = s;
                break;
            }
        }
        if (existing != null) {
            // 覆盖同一条记录（重新下载会得到新的 content:// URI）
            list.remove(existing);
        }
        list.add(0, song);
        writeList(KEY_DOWNLOADS, list);
        notifyDownloadsChanged();
    }

    /** 查找已下载记录（用于播放时优先读本地文件）。 */
    public Song findDownload(Song song) {
        if (song == null) {
            return null;
        }
        for (Song s : readList(KEY_DOWNLOADS)) {
            if (sameSong(s, song) && s.localUri != null && !s.localUri.isEmpty()) {
                return s;
            }
        }
        return null;
    }

    public void removeDownload(Song song) {
        if (song == null) {
            return;
        }
        List<Song> list = readList(KEY_DOWNLOADS);
        Song existing = null;
        for (Song s : list) {
            if (sameSong(s, song)) {
                existing = s;
                break;
            }
        }
        if (existing != null) {
            list.remove(existing);
            writeList(KEY_DOWNLOADS, list);
            com.tieyazida.claudemusic.util.MusicDownloader.delete(context, existing);
            notifyDownloadsChanged();
        }
    }

    // ---------------- 音质 ----------------

    public String getQuality() {
        return prefs.getString(KEY_QUALITY, "320k");
    }

    public void saveQuality(String q) {
        if (q == null || q.isEmpty()) {
            return;
        }
        prefs.edit().putString(KEY_QUALITY, q).apply();
    }

    // ---------------- 播放会话 ----------------

    public static class Session {
        public List<Song> playlist;
        public int index;
        public int positionMs;
        public int playMode;
    }

    public void saveSession(List<Song> playlist, int index, int positionMs, int playMode) {
        if (playlist == null || playlist.isEmpty()) {
            return;
        }
        JSONArray arr = new JSONArray();
        for (Song s : playlist) {
            arr.put(s.toJson());
        }
        prefs.edit()
                .putString(KEY_SESSION_PLAYLIST, arr.toString())
                .putInt(KEY_SESSION_INDEX, index)
                .putInt(KEY_SESSION_POSITION, positionMs)
                .putInt(KEY_SESSION_MODE, playMode)
                .apply();
    }

    public Session restoreSession() {
        String json = prefs.getString(KEY_SESSION_PLAYLIST, null);
        if (json == null) {
            return null;
        }
        try {
            JSONArray arr = new JSONArray(json);
            List<Song> list = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                Song s = Song.fromJson(arr.optJSONObject(i));
                if (s.name != null && !s.name.isEmpty()) {
                    list.add(s);
                }
            }
            if (list.isEmpty()) {
                return null;
            }
            Session s = new Session();
            s.playlist = list;
            s.index = prefs.getInt(KEY_SESSION_INDEX, 0);
            s.positionMs = prefs.getInt(KEY_SESSION_POSITION, 0);
            s.playMode = prefs.getInt(KEY_SESSION_MODE, 0);
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- 歌单 ----------------

    public List<String> getPlaylists() {
        synchronized (this) {
            return new ArrayList<>(readPlaylists().keySet());
        }
    }

    /**
     * 返回当前所有歌单的快照（歌单名 -> 歌曲列表）。
     *
     * <p>只解析一次大 JSON，再复制列表结构，调用方可在后台线程安全使用；
     * 避免旧实现中每取一个歌单就重新解析整份数据。</p>
     */
    public synchronized Map<String, List<Song>> getPlaylistsSnapshot() {
        Map<String, List<Song>> source = readPlaylists();
        Map<String, List<Song>> snapshot = new LinkedHashMap<>();
        for (Map.Entry<String, List<Song>> e : source.entrySet()) {
            snapshot.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        return snapshot;
    }

    public void createPlaylist(String name) {
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        Map<String, List<Song>> map = readPlaylists();
        if (!map.containsKey(name)) {
            map.put(name, new ArrayList<Song>());
            writePlaylists(map);
        }
    }

    /**
     * 批量创建歌单并写入一批歌曲，只落盘一次。
     *
     * <p>账号「全部导入」可能一次写入上千首歌，逐首调用
     * {@link #addSongToPlaylist} 会反复序列化整份歌单，这里改为一次性写入。</p>
     *
     * @return 实际新增的歌曲数（已存在的歌曲会跳过）
     */
    public synchronized int createPlaylistWithSongs(String name, List<Song> songs) {
        if (name == null || name.trim().isEmpty()) {
            return 0;
        }
        Map<String, List<Song>> map = readPlaylists();
        List<Song> list = map.get(name);
        if (list == null) {
            list = new ArrayList<>();
            map.put(name, list);
        }
        Set<String> keys = new HashSet<>();
        for (Song s : list) {
            keys.add(songKey(s));
        }
        int added = 0;
        if (songs != null) {
            for (Song s : songs) {
                if (s == null || s.name == null || s.name.isEmpty()) {
                    continue;
                }
                if (keys.add(songKey(s))) {
                    list.add(s);
                    added++;
                }
            }
        }
        writePlaylists(map);
        return added;
    }

    // ---------------- 歌单封面 ----------------

    public String getPlaylistCover(String name) {
        return readStringMap(KEY_PLAYLIST_COVERS).get(name);
    }

    public void savePlaylistCover(String name, String cover) {
        if (name == null || name.isEmpty()) {
            return;
        }
        Map<String, String> map = readStringMap(KEY_PLAYLIST_COVERS);
        if (cover == null || cover.isEmpty()) {
            map.remove(name);
        } else {
            map.put(name, cover);
        }
        writeStringMap(KEY_PLAYLIST_COVERS, map);
    }

    private Map<String, String> readStringMap(String key) {
        Map<String, String> map = new LinkedHashMap<>();
        String json = prefs.getString(key, null);
        if (json == null) {
            return map;
        }
        try {
            JSONObject obj = new JSONObject(json);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                map.put(k, obj.optString(k, ""));
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    private void writeStringMap(String key, Map<String, String> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, String> e : map.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(key, obj.toString()).apply();
    }

    public List<Song> getPlaylistSongs(String name) {
        List<Song> list = readPlaylists().get(name);
        return list == null ? new ArrayList<Song>() : new ArrayList<>(list);
    }

    /** 整体覆盖歌单内的歌曲顺序（拖动排序后一次性落盘）。 */
    public synchronized void setPlaylistSongs(String name, List<Song> songs) {
        if (name == null || name.trim().isEmpty() || songs == null) {
            return;
        }
        Map<String, List<Song>> map = readPlaylists();
        map.put(name, new ArrayList<>(songs));
        writePlaylists(map);
    }

    public void addSongToPlaylist(String name, Song song) {
        if (name == null || song == null) {
            return;
        }
        Map<String, List<Song>> map = readPlaylists();
        List<Song> list = map.get(name);
        if (list == null) {
            list = new ArrayList<>();
            map.put(name, list);
        }
        for (Song s : list) {
            if (sameSong(s, song)) {
                return;
            }
        }
        // 新收藏的歌放在歌单最前面，打开歌单就能直接看到，不用滑到底部。
        list.add(0, song);
        writePlaylists(map);
    }

    public void removeSongFromPlaylist(String name, Song song) {
        if (name == null || song == null) {
            return;
        }
        Map<String, List<Song>> map = readPlaylists();
        List<Song> list = map.get(name);
        if (list == null) {
            return;
        }
        Song toRemove = null;
        for (Song s : list) {
            if (sameSong(s, song)) {
                toRemove = s;
                break;
            }
        }
        if (toRemove != null) {
            list.remove(toRemove);
            writePlaylists(map);
        }
    }

    /** 删除整个歌单。 */
    public void deletePlaylist(String name) {
        if (name == null || name.isEmpty()) {
            return;
        }
        Map<String, List<Song>> map = readPlaylists();
        if (map.containsKey(name)) {
            map.remove(name);
            writePlaylists(map);
        }
        removePlaylistSource(name);
    }

    /** 重命名歌单，同步迁移封面与导入源信息。重名或歌单不存在时返回 false。 */
    public boolean renamePlaylist(String oldName, String newName) {
        if (oldName == null || newName == null) {
            return false;
        }
        String target = newName.trim();
        if (target.isEmpty() || target.equals(oldName)) {
            return false;
        }
        Map<String, List<Song>> map = readPlaylists();
        if (!map.containsKey(oldName) || map.containsKey(target)) {
            return false;
        }
        Map<String, List<Song>> renamed = new LinkedHashMap<>();
        for (Map.Entry<String, List<Song>> e : map.entrySet()) {
            renamed.put(e.getKey().equals(oldName) ? target : e.getKey(), e.getValue());
        }
        writePlaylists(renamed);

        Map<String, String> covers = readStringMap(KEY_PLAYLIST_COVERS);
        if (covers.containsKey(oldName)) {
            String cover = covers.remove(oldName);
            covers.put(target, cover);
            writeStringMap(KEY_PLAYLIST_COVERS, covers);
        }

        Map<String, PlaylistSource> sources = readPlaylistSources();
        PlaylistSource source = sources.remove(oldName);
        if (source != null) {
            sources.put(target, source);
            writePlaylistSources(sources);
        }
        return true;
    }

    /** 导入歌单的源信息。 */
    public static class PlaylistSource {
        public long id;
        public String token = "";
        /** qq / kugou / netease。 */
        public String type = "";
        /** 原始链接或 ID，用于「重新导入」。 */
        public String raw = "";
    }

    public void savePlaylistSource(String name, long id, String token) {
        savePlaylistSource(name, "netease", id > 0 ? String.valueOf(id) : "", id, token);
    }

    public void savePlaylistSource(String name, String type, String raw, long id, String token) {
        if (name == null || name.isEmpty()) {
            return;
        }
        Map<String, PlaylistSource> map = readPlaylistSources();
        PlaylistSource s = new PlaylistSource();
        s.id = id;
        s.token = token == null ? "" : token;
        s.type = type == null ? "" : type;
        s.raw = raw == null ? "" : raw;
        map.put(name, s);
        writePlaylistSources(map);
    }

    public PlaylistSource getPlaylistSource(String name) {
        if (name == null) {
            return null;
        }
        return readPlaylistSources().get(name);
    }

    private void removePlaylistSource(String name) {
        if (name == null || name.isEmpty()) {
            return;
        }
        Map<String, PlaylistSource> map = readPlaylistSources();
        if (map.remove(name) != null) {
            writePlaylistSources(map);
        }
    }

    private Map<String, PlaylistSource> readPlaylistSources() {
        Map<String, PlaylistSource> map = new LinkedHashMap<>();
        String json = prefs.getString(KEY_PLAYLIST_SOURCES, null);
        if (json == null) {
            return map;
        }
        try {
            JSONObject obj = new JSONObject(json);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String name = keys.next();
                JSONObject o = obj.optJSONObject(name);
                if (o != null) {
                    PlaylistSource s = new PlaylistSource();
                    s.id = o.optLong("id", 0);
                    s.token = o.optString("token", "");
                    s.type = o.optString("type", "netease");
                    s.raw = o.optString("raw", "");
                    map.put(name, s);
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    private void writePlaylistSources(Map<String, PlaylistSource> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, PlaylistSource> e : map.entrySet()) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", e.getValue().id);
                o.put("token", e.getValue().token);
                o.put("type", e.getValue().type);
                o.put("raw", e.getValue().raw);
                obj.put(e.getKey(), o);
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY_PLAYLIST_SOURCES, obj.toString()).apply();
    }

    private synchronized Map<String, List<Song>> readPlaylists() {
        if (playlistsCache != null) {
            return playlistsCache;
        }
        Map<String, List<Song>> map = new LinkedHashMap<>();
        String json = prefs.getString(KEY_PLAYLISTS, null);
        if (json == null) {
            return map;
        }
        try {
            JSONObject obj = new JSONObject(json);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String name = keys.next();
                JSONArray arr = obj.optJSONArray(name);
                List<Song> list = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        Song s = Song.fromJson(arr.optJSONObject(i));
                        if (s.name != null && !s.name.isEmpty()) {
                            list.add(s);
                        }
                    }
                }
                map.put(name, list);
            }
        } catch (Exception ignored) {
        }
        playlistsCache = map;
        return map;
    }

    private void writePlaylists(Map<String, List<Song>> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, List<Song>> e : map.entrySet()) {
            JSONArray arr = new JSONArray();
            for (Song s : e.getValue()) {
                arr.put(s.toJson());
            }
            try {
                obj.put(e.getKey(), arr);
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY_PLAYLISTS, obj.toString()).apply();
        synchronized (this) {
            playlistsCache = map;
        }
    }

    // ---------------- 工具 ----------------

    private boolean sameSong(Song a, Song b) {
        if (!a.id.isEmpty() && !b.id.isEmpty()) {
            return a.id.equals(b.id);
        }
        return a.name.equals(b.name) && a.singer.equals(b.singer);
    }

    private static String songKey(Song s) {
        if (s == null) {
            return "";
        }
        if (s.id != null && !s.id.isEmpty()) {
            return "id:" + s.id;
        }
        return "name:" + (s.name == null ? "" : s.name)
                + "\u0000" + (s.singer == null ? "" : s.singer);
    }

    /** 收藏/下载的键集合，首次使用时解析一次，写入时由 {@link #writeList} 失效。 */
    private Set<String> songKeys(String key) {
        Set<String> keys = keySetCache.get(key);
        if (keys == null) {
            keys = new HashSet<>();
            for (Song s : readList(key)) {
                keys.add(songKey(s));
            }
            keySetCache.put(key, keys);
        }
        return keys;
    }

    private List<Song> readList(String key) {
        List<Song> list = new ArrayList<>();
        String json = prefs.getString(key, null);
        if (json == null) {
            return list;
        }
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                Song s = Song.fromJson(arr.optJSONObject(i));
                if (s.name != null && !s.name.isEmpty()) {
                    list.add(s);
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private void writeList(String key, List<Song> list) {
        JSONArray arr = new JSONArray();
        for (Song s : list) {
            arr.put(s.toJson());
        }
        prefs.edit().putString(key, arr.toString()).apply();
        keySetCache.remove(key);
    }
}
