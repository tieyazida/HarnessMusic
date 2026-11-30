package com.tieyazida.claudemusic.util;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 音频文件缓存：已缓存的歌曲下次直接播本地文件，避免重复下载。
 */
public final class AudioCache {
    private AudioCache() {
    }

    public static File getCacheFile(Context context, String songId) {
        if (context == null || songId == null || songId.isEmpty()) {
            return null;
        }
        File dir = new File(context.getCacheDir(), "audio");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new File(dir, songId + ".mp3");
    }

    public static boolean exists(Context context, String songId) {
        File f = getCacheFile(context, songId);
        return f != null && f.exists() && f.length() > 0;
    }

    /** 后台下载音频到缓存文件（失败静默忽略）。 */
    public static void downloadToFile(String url, File target) {
        if (url == null || target == null) {
            return;
        }
        String current = url;
        for (int i = 0; i < 3; i++) {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
                conn.setRequestProperty("Referer", "https://music.163.com/");
                conn.connect();
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (loc == null || loc.isEmpty()) {
                        return;
                    }
                    current = new URL(new URL(current), loc).toString();
                    continue;
                }
                if (code >= 400) {
                    conn.disconnect();
                    return;
                }
                InputStream is = conn.getInputStream();
                File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
                FileOutputStream fos = new FileOutputStream(tmp);
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                }
                fos.flush();
                fos.close();
                is.close();
                conn.disconnect();
                if (tmp.length() > 0) {
                    tmp.renameTo(target);
                }
                return;
            } catch (Exception e) {
                return;
            }
        }
    }
}
