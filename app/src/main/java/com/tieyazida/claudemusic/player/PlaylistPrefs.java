package com.tieyazida.claudemusic.player;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 歌单页的本地偏好：WiFi 自动下载、展示专辑封面、歌单壁纸、收藏标记。
 *
 * <p>这些开关只影响歌单页的展示与后台行为，和播放设置互不影响，因此单独放一份
 * SharedPreferences，避免污染 {@link LibraryStore} 的大 JSON。</p>
 */
public final class PlaylistPrefs {

    private static final String PREFS = "playlist_settings";
    private static final String KEY_AUTO_DOWNLOAD_WIFI = "auto_download_wifi";
    private static final String KEY_SHOW_ALBUM_COVER = "show_album_cover";
    private static final String KEY_WALLPAPERS = "playlist_wallpapers";
    private static final String KEY_FAVORITES = "playlist_favorites";

    private PlaylistPrefs() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isAutoDownloadWifi(Context context) {
        return prefs(context).getBoolean(KEY_AUTO_DOWNLOAD_WIFI, false);
    }

    public static void setAutoDownloadWifi(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_AUTO_DOWNLOAD_WIFI, enabled).apply();
    }

    public static boolean isShowAlbumCover(Context context) {
        return prefs(context).getBoolean(KEY_SHOW_ALBUM_COVER, true);
    }

    public static void setShowAlbumCover(Context context, boolean show) {
        prefs(context).edit().putBoolean(KEY_SHOW_ALBUM_COVER, show).apply();
    }

    public static String getWallpaper(Context context, String playlist) {
        if (playlist == null || playlist.isEmpty()) {
            return "";
        }
        return readMap(context, KEY_WALLPAPERS).get(playlist);
    }

    public static void setWallpaper(Context context, String playlist, String uri) {
        if (playlist == null || playlist.isEmpty()) {
            return;
        }
        Map<String, String> map = readMap(context, KEY_WALLPAPERS);
        if (uri == null || uri.isEmpty()) {
            map.remove(playlist);
        } else {
            map.put(playlist, uri);
        }
        writeMap(context, KEY_WALLPAPERS, map);
    }

    public static boolean isFavorite(Context context, String playlist) {
        if (playlist == null || playlist.isEmpty()) {
            return false;
        }
        return readSet(context, KEY_FAVORITES).contains(playlist);
    }

    /** 返回切换后的状态。 */
    public static boolean toggleFavorite(Context context, String playlist) {
        if (playlist == null || playlist.isEmpty()) {
            return false;
        }
        Set<String> set = readSet(context, KEY_FAVORITES);
        boolean now;
        if (set.contains(playlist)) {
            set.remove(playlist);
            now = false;
        } else {
            set.add(playlist);
            now = true;
        }
        JSONObject obj = new JSONObject();
        for (String s : set) {
            try {
                obj.put(s, true);
            } catch (Exception ignored) {
            }
        }
        prefs(context).edit().putString(KEY_FAVORITES, obj.toString()).apply();
        return now;
    }

    private static Map<String, String> readMap(Context context, String key) {
        Map<String, String> map = new LinkedHashMap<>();
        String json = prefs(context).getString(key, null);
        if (json == null || json.isEmpty()) {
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

    private static void writeMap(Context context, String key, Map<String, String> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, String> e : map.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (Exception ignored) {
            }
        }
        prefs(context).edit().putString(key, obj.toString()).apply();
    }

    private static Set<String> readSet(Context context, String key) {
        Set<String> set = new LinkedHashSet<>();
        String json = prefs(context).getString(key, null);
        if (json == null || json.isEmpty()) {
            return set;
        }
        try {
            JSONObject obj = new JSONObject(json);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                set.add(keys.next());
            }
        } catch (Exception ignored) {
        }
        return set;
    }
}
