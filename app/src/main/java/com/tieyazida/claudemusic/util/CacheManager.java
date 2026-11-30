package com.tieyazida.claudemusic.util;

import android.content.Context;

import java.io.File;
import java.util.Locale;

/**
 * 临时缓存统计与清理：通知栏/列表封面图片、在线音频缓存、其它临时缓存。
 * 已下载到「音乐/ClaudeMusic」的文件不在这里，清理时不会动。
 */
public final class CacheManager {
    private CacheManager() {
    }

    /** 一个缓存分类的大小和文件数。 */
    public static final class Stats {
        public final long size;
        public final int files;

        Stats(long size, int files) {
            this.size = size;
            this.files = files;
        }
    }

    public static Stats imageStats(Context context) {
        return stats(imageDir(context));
    }

    public static Stats audioStats(Context context) {
        return stats(audioDir(context));
    }

    /** 除图片、音频之外的临时缓存（WebView、临时文件等）。 */
    public static Stats otherStats(Context context) {
        File root = cacheRoot(context);
        if (root == null || !root.exists()) {
            return new Stats(0, 0);
        }
        long size = 0;
        int files = 0;
        File[] list = root.listFiles();
        if (list != null) {
            for (File f : list) {
                if (f == null || isManagedDir(f)) {
                    continue;
                }
                Stats s = stats(f);
                size += s.size;
                files += s.files;
            }
        }
        return new Stats(size, files);
    }

    public static Stats totalStats(Context context) {
        Stats image = imageStats(context);
        Stats audio = audioStats(context);
        Stats other = otherStats(context);
        return new Stats(image.size + audio.size + other.size,
                image.files + audio.files + other.files);
    }

    public static long imageCacheSize(Context context) {
        return imageStats(context).size;
    }

    public static long audioCacheSize(Context context) {
        return audioStats(context).size;
    }

    public static long otherCacheSize(Context context) {
        return otherStats(context).size;
    }

    public static long totalCacheSize(Context context) {
        return totalStats(context).size;
    }

    public static void clearImageCache(Context context) {
        ImageLoader.clearMemoryCache();
        deleteContents(imageDir(context));
    }

    public static void clearAudioCache(Context context) {
        deleteContents(audioDir(context));
    }

    public static void clearOtherCache(Context context) {
        File root = cacheRoot(context);
        if (root == null || !root.exists()) {
            return;
        }
        File[] list = root.listFiles();
        if (list == null) {
            return;
        }
        for (File f : list) {
            if (f == null || isManagedDir(f)) {
                continue;
            }
            deleteRecursively(f);
        }
    }

    public static void clearAllCache(Context context) {
        clearImageCache(context);
        clearAudioCache(context);
        clearOtherCache(context);
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    private static File cacheRoot(Context context) {
        return context == null ? null : context.getCacheDir();
    }

    private static File imageDir(Context context) {
        File root = cacheRoot(context);
        return root == null ? null : new File(root, "images");
    }

    private static File audioDir(Context context) {
        File root = cacheRoot(context);
        return root == null ? null : new File(root, "audio");
    }

    private static boolean isManagedDir(File file) {
        String name = file.getName();
        return "images".equals(name) || "audio".equals(name);
    }

    private static Stats stats(File file) {
        if (file == null || !file.exists()) {
            return new Stats(0, 0);
        }
        if (!file.isDirectory()) {
            return new Stats(file.length(), 1);
        }
        long size = 0;
        int files = 0;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child == null) {
                    continue;
                }
                Stats s = stats(child);
                size += s.size;
                files += s.files;
            }
        }
        return new Stats(size, files);
    }

    /** 只删除目录里的内容，保留目录本身，避免 ImageLoader/AudioCache 之后写文件失败。 */
    private static void deleteContents(File dir) {
        if (dir == null || !dir.exists()) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f == null) {
                continue;
            }
            if (f.isDirectory()) {
                deleteContents(f);
            }
            f.delete();
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        file.delete();
    }
}
