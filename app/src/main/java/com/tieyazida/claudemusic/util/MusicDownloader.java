package com.tieyazida.claudemusic.util;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.model.Song;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * 真正的“下载音乐”：把音频落到系统音乐库 {@code Music/ClaudeMusic}，
 * 并在歌曲记录上保存 {@code content://} URI —— 之后播放会直接读本地文件，
 * 不再依赖任何在线接口。
 */
public final class MusicDownloader {

    private static final String TAG = "MusicDownloader";
    private static final String ALBUM_DIR = Environment.DIRECTORY_MUSIC + "/ClaudeMusic";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";
    private static final String FILE_SAFE_CHARS = "\\/:*?\"<>|";

    private MusicDownloader() {
    }

    public static final class Result {
        public final boolean ok;
        public final String message;
        public final Uri uri;
        public final File file;

        Result(boolean ok, String message, Uri uri, File file) {
            this.ok = ok;
            this.message = message;
            this.uri = uri;
            this.file = file;
        }
    }

    /**
     * 解析直链并下载到本地。成功后会把 {@code song.localUri} / {@code song.ext} 填好。
     * 必须在后台线程调用。
     */
    public static Result download(Context context, Song song, String quality) {
        if (context == null || song == null) {
            return new Result(false, "无效的歌曲", null, null);
        }
        String url;
        try {
            url = MusicSourceEngine.getPlayUrl(song, quality);
        } catch (Exception e) {
            String msg = e.getMessage();
            Log.w(TAG, "获取下载链接失败: " + song.name + " / " + quality + " -> " + msg);
            return new Result(false, msg == null || msg.isEmpty() ? "获取下载链接失败" : msg, null, null);
        }
        if (url == null || url.isEmpty()) {
            Log.w(TAG, "下载链接为空: " + song.name + " / " + quality);
            return new Result(false, "获取下载链接失败", null, null);
        }
        Log.i(TAG, "开始下载 " + song.name + " / " + quality + " url=" + url);
        String ext = extFromUrl(url);
        if (ext.isEmpty()) {
            ext = song.ext == null ? "" : song.ext;
        }
        if (ext.isEmpty()) {
            ext = quality != null && quality.contains("flac") ? "flac" : "mp3";
        }
        String base = sanitize(song.name + " - " + singerOf(song));
        if (base.isEmpty()) {
            base = "未命名歌曲";
        }
        String displayName = base + "." + ext;

        Uri uri = null;
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Audio.Media.DISPLAY_NAME, displayName);
            values.put(MediaStore.Audio.Media.MIME_TYPE, mimeFor(ext));
            values.put(MediaStore.Audio.Media.RELATIVE_PATH, ALBUM_DIR);
            values.put(MediaStore.Audio.Media.IS_MUSIC, 1);
            values.put(MediaStore.Audio.Media.IS_PENDING, 1);
            uri = context.getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
        } catch (Exception e) {
            Log.w(TAG, "MediaStore 插入失败: " + e.getMessage());
        }

        if (uri == null) {
            // 兜底：写入应用外部目录（仍可在文件管理器里看到）
            File dir = new File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "ClaudeMusic");
            if (!dir.exists() && !dir.mkdirs()) {
                return new Result(false, "无法创建下载目录", null, null);
            }
            File target = new File(dir, displayName);
            boolean ok = copyToFile(url, target);
            if (!ok) {
                return new Result(false, "下载失败", null, null);
            }
            song.localUri = Uri.fromFile(target).toString();
            song.ext = ext;
            Log.i(TAG, "下载完成(应用目录): " + target.getAbsolutePath());
            return new Result(true, "已下载到 " + target.getParentFile().getName(), Uri.fromFile(target), target);
        }

        try {
            copyToStream(context, url, uri);
            ContentValues done = new ContentValues();
            done.put(MediaStore.Audio.Media.IS_PENDING, 0);
            context.getContentResolver().update(uri, done, null, null);
            song.localUri = uri.toString();
            song.ext = ext;
            Log.i(TAG, "下载完成: " + displayName + " -> " + uri);
            return new Result(true, "已下载到 音乐/ClaudeMusic", uri, null);
        } catch (Exception e) {
            try {
                context.getContentResolver().delete(uri, null, null);
            } catch (Exception ignored) {
            }
            Log.w(TAG, "下载失败: " + e.getMessage());
            String msg = e.getMessage();
            return new Result(false, msg == null || msg.isEmpty() ? "下载失败" : "下载失败: " + msg, null, null);
        }
    }

    private static void copyToStream(Context context, String url, Uri target) throws Exception {
        InputStream in = open(url);
        try {
            OutputStream out = context.getContentResolver().openOutputStream(target);
            if (out == null) {
                throw new Exception("无法写入目标文件");
            }
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                long total = 0;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    total += n;
                }
                out.flush();
                if (total <= 0) {
                    throw new Exception("下载内容为空");
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    private static boolean copyToFile(String url, File target) {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        InputStream in = null;
        try {
            in = open(url);
            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
            out.close();
            if (tmp.length() <= 0) {
                tmp.delete();
                return false;
            }
            if (target.exists()) {
                target.delete();
            }
            return tmp.renameTo(target);
        } catch (Exception e) {
            tmp.delete();
            Log.w(TAG, "落盘失败: " + e.getMessage());
            return false;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 手动跟随重定向，避免 HttpURLConnection 在 http→https 跳转上失败。 */
    private static InputStream open(String url) throws Exception {
        String current = url;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "*/*");
            conn.connect();
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new Exception("重定向地址为空");
                }
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code >= 400) {
                conn.disconnect();
                throw new Exception("HTTP " + code);
            }
            String type = conn.getContentType();
            if (type != null && type.toLowerCase(Locale.US).contains("text/html")) {
                conn.disconnect();
                throw new Exception("返回的不是音频文件");
            }
            return conn.getInputStream();
        }
        throw new Exception("重定向次数过多");
    }

    /** 删除已下载的文件（content:// 走 MediaStore，file:// 直接删）。 */
    public static void delete(Context context, Song song) {
        if (context == null || song == null) {
            return;
        }
        String uriString = song.localUri;
        if (uriString == null || uriString.isEmpty()) {
            return;
        }
        try {
            Uri uri = Uri.parse(uriString);
            ContentResolver resolver = context.getContentResolver();
            if ("content".equals(uri.getScheme())) {
                resolver.delete(uri, null, null);
            } else if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                File f = new File(uri.getPath());
                if (f.exists()) {
                    f.delete();
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "删除下载失败: " + e.getMessage());
        }
        song.localUri = "";
    }

    // ---------------- 工具 ----------------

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

    public static String mimeFor(String ext) {
        if (ext == null) {
            return "audio/mpeg";
        }
        switch (ext.toLowerCase(Locale.US)) {
            case "flac":
                return "audio/flac";
            case "m4a":
                return "audio/mp4";
            case "ogg":
                return "audio/ogg";
            case "wav":
                return "audio/wav";
            case "ape":
                return "audio/x-ape";
            case "aac":
                return "audio/aac";
            default:
                return "audio/mpeg";
        }
    }

    public static String sanitize(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 32) {
                continue;
            }
            sb.append(FILE_SAFE_CHARS.indexOf(c) >= 0 ? '_' : c);
        }
        String out = sb.toString().trim();
        if (out.length() > 100) {
            out = out.substring(0, 100).trim();
        }
        return out;
    }

    private static String singerOf(Song song) {
        String singer = song.singer == null ? "" : song.singer.trim();
        if (singer.isEmpty()) {
            return "未知歌手";
        }
        // 多歌手用 " / " 隔开时，文件名里只保留前半，避免过长
        return singer.replace("/", "、");
    }
}
