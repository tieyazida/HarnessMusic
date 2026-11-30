package com.tieyazida.claudemusic.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 轻量图片加载器（内存 + 磁盘缓存），支持 http(s) 与 content:// 两种来源，避免引入 Glide。
 *
 * <p>界面线程只负责内存命中判断和 {@code setImageBitmap}：磁盘读取、解码、下载全部
 * 放到后台线程，并按控件尺寸降采样。同一个 URL 的并发请求会合并成一次；
 * 快速滑动时后台队列后进先出，停手后优先补齐屏幕上最新的封面。</p>
 */
public final class ImageLoader {
    /** 控件还没测量出尺寸时的兜底解码边长（像素）。 */
    private static final int DEFAULT_TARGET_PX = 512;
    private static final int MAX_TARGET_PX = 2048;
    /** 单张图片文件的大小上限，避免异常文件把内存撑爆。 */
    private static final int MAX_FILE_BYTES = 12 * 1024 * 1024;
    private static final int THREADS = 3;

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 1024 / 8)) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    int bytes = value.getByteCount();
                    if (bytes <= 0) {
                        // 硬件位图可能不返回字节数，按 4 字节/像素估算。
                        bytes = value.getWidth() * value.getHeight() * 4;
                    }
                    return Math.max(1, bytes / 1024);
                }
            };

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** 正在后台加载的图片：缓存键 -> 等待该图片的控件。只在主线程读写。 */
    private static final Map<String, List<Request>> PENDING = new HashMap<>();

    private static final ThreadPoolExecutor EXECUTOR = createExecutor();

    private static Context appContext;
    private static File cacheDir;

    private ImageLoader() {
    }

    private static ThreadPoolExecutor createExecutor() {
        // 后进先出：快速滑动时，最后入队的（当前屏幕上的）封面先解码。
        LinkedBlockingDeque<Runnable> queue = new LinkedBlockingDeque<Runnable>() {
            @Override
            public boolean offer(Runnable runnable) {
                return offerFirst(runnable);
            }
        };
        ThreadPoolExecutor executor = new ThreadPoolExecutor(THREADS, THREADS,
                30L, TimeUnit.SECONDS, queue, runnable -> {
                    Thread thread = new Thread(runnable, "image-loader");
                    thread.setPriority(Thread.NORM_PRIORITY - 1);
                    return thread;
                });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    public static void init(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
            cacheDir = new File(appContext.getCacheDir(), "images");
            if (!cacheDir.exists()) {
                cacheDir.mkdirs();
            }
        }
    }

    /** 只清内存缓存；磁盘图片由 CacheManager 一起清理。 */
    public static void clearMemoryCache() {
        CACHE.evictAll();
    }

    /** 同步加载 Bitmap（供后台线程使用，如通知栏封面）。 */
    public static Bitmap loadBitmap(String url) {
        return loadBitmap(url, 0);
    }

    /**
     * 同步加载 Bitmap，并按 targetPx 做 2 的幂降采样。
     * targetPx=0 表示保持原尺寸；通知栏大图标传 576 即可，避免解出整张原图占内存。
     */
    public static Bitmap loadBitmap(String url, int targetPx) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        final int target = Math.max(0, Math.min(targetPx, MAX_TARGET_PX));
        final String key = key(url, target);
        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        try {
            final File file = diskFile(url);
            byte[] data = readBytes(file);
            final boolean fromDisk = data != null;
            if (data == null) {
                data = download(url);
                if (data != null) {
                    writeDisk(url, data);
                }
            }
            Bitmap bitmap = decode(data, target);
            if (bitmap == null && fromDisk && file != null) {
                // 磁盘缓存损坏时删掉重下一份，避免这张封面以后一直加载失败。
                file.delete();
                data = download(url);
                if (data != null) {
                    writeDisk(url, data);
                    bitmap = decode(data, target);
                }
            }
            if (bitmap != null) {
                CACHE.put(key, bitmap);
            }
            return bitmap;
        } catch (Exception e) {
            return null;
        }
    }

    /** 图片加载完成回调，回调始终在主线程执行。 */
    public interface OnBitmapLoaded {
        void onLoaded(Bitmap bitmap);
    }

    public static void load(final ImageView iv, final String url, final int placeholderRes) {
        load(iv, url, placeholderRes, null);
    }

    public static void load(final ImageView iv, final String url, final int placeholderRes,
                            final OnBitmapLoaded listener) {
        if (iv == null) {
            if (listener != null) {
                listener.onLoaded(null);
            }
            return;
        }
        if (url == null || url.isEmpty()) {
            iv.setTag(null);
            showPlaceholder(iv, placeholderRes);
            return;
        }
        final int target = targetPx(iv);
        final String key = key(url, target);
        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            iv.setTag(url);
            if (!sameBitmap(iv, cached)) {
                iv.setImageBitmap(cached);
            }
            if (listener != null) {
                listener.onLoaded(cached);
            }
            return;
        }

        // 同一个条目重复绑定同一张图时不要先清空再填，避免闪烁和多余的重绘。
        boolean sameUrl = url.equals(iv.getTag());
        iv.setTag(url);
        if (!sameUrl) {
            showPlaceholder(iv, placeholderRes);
        }

        Request request = new Request(new WeakReference<>(iv), url, listener);
        boolean first;
        synchronized (PENDING) {
            List<Request> requests = PENDING.get(key);
            first = requests == null;
            if (first) {
                requests = new ArrayList<>();
                PENDING.put(key, requests);
            }
            requests.add(request);
        }
        if (first) {
            final String requestedUrl = url;
            final int requestedTarget = target;
            EXECUTOR.execute(() -> runLoad(key, requestedUrl, requestedTarget));
        }
    }

    /**
     * 预加载：只把图片解码进内存缓存，不绑定控件。
     * 用于滑动停止后提前准备下一屏封面，下次滑动时直接命中内存。
     */
    public static void preload(String url, int targetPx) {
        if (url == null || url.isEmpty()) {
            return;
        }
        final int target = targetPx <= 0
                ? DEFAULT_TARGET_PX : Math.min(targetPx, MAX_TARGET_PX);
        final String key = key(url, target);
        if (CACHE.get(key) != null) {
            return;
        }
        synchronized (PENDING) {
            if (PENDING.containsKey(key)) {
                return;
            }
            // 空列表表示"已有后台任务在加载"，后续 load() 会把控件挂到这个任务上。
            PENDING.put(key, new ArrayList<>());
        }
        EXECUTOR.execute(() -> runLoad(key, url, target));
    }

    private static void runLoad(String key, String url, int target) {
        Bitmap bitmap = null;
        try {
            byte[] data = readBytes(diskFile(url));
            if (data == null) {
                data = download(url);
                if (data != null) {
                    writeDisk(url, data);
                }
            }
            bitmap = decode(data, target);
        } catch (Throwable ignored) {
        }
        final Bitmap result = bitmap;
        MAIN.post(() -> deliver(key, url, result));
    }

    private static void deliver(String key, String url, Bitmap bitmap) {
        if (bitmap != null) {
            CACHE.put(key, bitmap);
        }
        List<Request> requests;
        synchronized (PENDING) {
            requests = PENDING.remove(key);
        }
        if (requests == null) {
            return;
        }
        for (Request request : requests) {
            ImageView view = request.view.get();
            if (view != null && bitmap != null && url.equals(view.getTag())
                    && !sameBitmap(view, bitmap)) {
                view.setImageBitmap(bitmap);
            }
            if (request.listener != null) {
                request.listener.onLoaded(bitmap);
            }
        }
    }

    /** 条目重复绑定同一张图时直接跳过，省掉一次 Drawable 重建和重绘。 */
    private static boolean sameBitmap(ImageView iv, Bitmap bitmap) {
        Drawable drawable = iv.getDrawable();
        return drawable instanceof BitmapDrawable
                && ((BitmapDrawable) drawable).getBitmap() == bitmap;
    }

    private static void showPlaceholder(ImageView iv, int placeholderRes) {
        if (placeholderRes != 0) {
            iv.setImageResource(placeholderRes);
        } else {
            iv.setImageDrawable(null);
        }
    }

    private static String key(String url, int targetPx) {
        return url + "@" + targetPx;
    }

    /**
     * 估算控件需要的解码边长。优先用布局里写死的宽高，这样条目还没测量时也能降采样。
     */
    private static int targetPx(ImageView iv) {
        int width = 0;
        int height = 0;
        ViewGroup.LayoutParams lp = iv.getLayoutParams();
        if (lp != null) {
            if (lp.width > 0) {
                width = lp.width;
            }
            if (lp.height > 0) {
                height = lp.height;
            }
        }
        if (width <= 0) {
            width = iv.getWidth();
        }
        if (height <= 0) {
            height = iv.getHeight();
        }
        int side = Math.max(width, height);
        if (side <= 0) {
            side = DEFAULT_TARGET_PX;
        }
        return Math.min(side, MAX_TARGET_PX);
    }

    private static File diskFile(String url) {
        if (cacheDir == null) {
            return null;
        }
        return new File(cacheDir, Integer.toHexString(url.hashCode()));
    }

    private static byte[] readBytes(File file) {
        if (file == null || !file.exists()) {
            return null;
        }
        long length = file.length();
        if (length <= 0 || length > MAX_FILE_BYTES) {
            return null;
        }
        byte[] data = new byte[(int) length];
        try (FileInputStream in = new FileInputStream(file)) {
            int offset = 0;
            while (offset < data.length) {
                int count = in.read(data, offset, data.length - offset);
                if (count < 0) {
                    break;
                }
                offset += count;
            }
            return offset == data.length ? data : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 直接落盘原始字节，省掉一次 JPEG 重新编码，也避免画质损失。 */
    private static void writeDisk(String url, byte[] data) {
        File file = diskFile(url);
        if (file == null || data == null || data.length == 0) {
            return;
        }
        File temp = new File(file.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(data);
            out.flush();
        } catch (Exception e) {
            temp.delete();
            return;
        }
        if (!temp.renameTo(file)) {
            file.delete();
            if (!temp.renameTo(file)) {
                temp.delete();
            }
        }
    }

    private static Bitmap decode(byte[] data, int targetPx) {
        if (data == null || data.length == 0) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, targetPx);
            // 小尺寸封面直接解码成 GPU 纹理（HARDWARE）：上传发生在后台线程，
            // 滑动时就不用再在渲染线程上传，能明显减少掉帧。
            // 尺寸稍大的图（头像等）用 RGB_565，避免影响需要读像素的地方。
            boolean thumbnail = targetPx > 0 && targetPx <= 256;
            if (thumbnail && bounds.outMimeType != null
                    && bounds.outMimeType.contains("jpeg")) {
                if (targetPx <= 160) {
                    options.inPreferredConfig = Bitmap.Config.HARDWARE;
                    return BitmapFactory.decodeByteArray(data, 0, data.length, options);
                }
                options.inPreferredConfig = Bitmap.Config.RGB_565;
            }
            Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (bitmap == null || !thumbnail) {
                return bitmap;
            }
            return scaleToTarget(bitmap, targetPx);
        } catch (OutOfMemoryError | Exception e) {
            return null;
        }
    }

    /** 采样率只能是 2 的幂，再精确缩放到控件边长，进一步缩小纹理。 */
    private static Bitmap scaleToTarget(Bitmap bitmap, int targetPx) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int longest = Math.max(width, height);
        if (longest <= targetPx * 3 / 2) {
            return bitmap;
        }
        float ratio = targetPx / (float) longest;
        int targetWidth = Math.max(1, Math.round(width * ratio));
        int targetHeight = Math.max(1, Math.round(height * ratio));
        try {
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true);
            if (scaled != bitmap) {
                bitmap.recycle();
            }
            return scaled;
        } catch (OutOfMemoryError e) {
            return bitmap;
        }
    }

    /** 选择 2 的幂采样率，保证解码后的短边不小于控件需要的边长。 */
    private static int sampleSize(int width, int height, int targetPx) {
        if (targetPx <= 0) {
            return 1;
        }
        int sample = 1;
        int shortSide = Math.min(width, height);
        while (shortSide / (sample * 2) >= targetPx) {
            sample *= 2;
        }
        return sample;
    }

    private static byte[] download(String urlStr) throws Exception {
        if (urlStr.startsWith("content://")) {
            if (appContext == null) {
                return null;
            }
            try (InputStream in = appContext.getContentResolver()
                    .openInputStream(Uri.parse(urlStr))) {
                return in == null ? null : readAll(in);
            }
        }
        String current = urlStr;
        for (int i = 0; i < 3; i++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            connection.setRequestProperty("Referer", "https://music.163.com/");
            connection.connect();
            int code = connection.getResponseCode();
            if (code >= 300 && code < 400) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.isEmpty()) {
                    return null;
                }
                current = new URL(new URL(current), location).toString();
                continue;
            }
            if (code >= 400) {
                connection.disconnect();
                return null;
            }
            InputStream in = connection.getInputStream();
            byte[] data = in == null ? null : readAll(in);
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
            connection.disconnect();
            return data;
        }
        return null;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        byte[] buffer = new byte[32 * 1024];
        int total = 0;
        int count;
        while ((count = in.read(buffer)) > 0) {
            total += count;
            if (total > MAX_FILE_BYTES) {
                return null;
            }
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }

    private static final class Request {
        final WeakReference<ImageView> view;
        final String url;
        final OnBitmapLoaded listener;

        Request(WeakReference<ImageView> view, String url, OnBitmapLoaded listener) {
            this.view = view;
            this.url = url;
            this.listener = listener;
        }
    }
}
