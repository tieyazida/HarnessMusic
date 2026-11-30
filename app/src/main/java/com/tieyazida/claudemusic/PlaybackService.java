package com.tieyazida.claudemusic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.IBinder;

import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.ImageLoader;
import com.tieyazida.claudemusic.util.TaskRunner;

/**
 * 前台播放服务：提供 MediaSession（锁屏/蓝牙控制）与媒体通知栏。
 */
public class PlaybackService extends Service implements PlayerManager.Listener {

    public static final String ACTION_START = "com.tieyazida.claudemusic.action.START";
    public static final String ACTION_PLAY_PAUSE = "com.tieyazida.claudemusic.action.PLAY_PAUSE";
    public static final String ACTION_NEXT = "com.tieyazida.claudemusic.action.NEXT";
    public static final String ACTION_PREV = "com.tieyazida.claudemusic.action.PREV";
    public static final String ACTION_STOP = "com.tieyazida.claudemusic.action.STOP";
    public static final String ACTION_TOGGLE_DESKTOP_LYRIC =
            "com.tieyazida.claudemusic.action.TOGGLE_DESKTOP_LYRIC";
    public static final String ACTION_TOGGLE_FAVORITE =
            "com.tieyazida.claudemusic.action.TOGGLE_FAVORITE";

    private static final String CHANNEL_ID = "playback";
    private static final int NOTIFICATION_ID = 1001;
    private static final String PREFS = "playback";
    private static final String KEY_DESKTOP_LYRIC = "desktop_lyric_enabled";

    private MediaSession mediaSession;
    private NotificationManager notificationManager;
    /** 通知栏「词」按钮的开关状态，重启后保留。 */
    private boolean desktopLyricEnabled;

    /** 通知栏大图标：只保存已经裁剪/缩放到安全尺寸的那一张，避免重复下载和解码。 */
    private String artworkPic = "";
    private Bitmap artworkBitmap;
    /** 正在加载的封面 URL，避免换歌/暂停时对同一张图重复发起请求。 */
    private String artworkLoadingPic = "";
    /** 每次换歌/刷新通知递增，旧图片加载完成后直接丢弃。 */
    private volatile int artworkSeq = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        ImageLoader.init(getApplicationContext());
        notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        desktopLyricEnabled = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_DESKTOP_LYRIC, false);
        createChannel();

        mediaSession = new MediaSession(this, "ClaudeMusic");
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                PlayerManager.get().play();
            }

            @Override
            public void onPause() {
                PlayerManager.get().pause();
            }

            @Override
            public void onSkipToNext() {
                PlayerManager.get().next();
            }

            @Override
            public void onSkipToPrevious() {
                PlayerManager.get().prev();
            }

            @Override
            public void onSeekTo(long pos) {
                PlayerManager.get().seekTo((int) pos);
            }

            @Override
            public void onStop() {
                stopPlayback();
            }
        });
        mediaSession.setActive(true);
        PlayerManager.get().addListener(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_PLAY_PAUSE.equals(action)) {
            PlayerManager.get().toggle();
        } else if (ACTION_NEXT.equals(action)) {
            PlayerManager.get().next();
        } else if (ACTION_PREV.equals(action)) {
            PlayerManager.get().prev();
        } else if (ACTION_TOGGLE_DESKTOP_LYRIC.equals(action)) {
            desktopLyricEnabled = !desktopLyricEnabled;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(KEY_DESKTOP_LYRIC, desktopLyricEnabled).apply();
        } else if (ACTION_TOGGLE_FAVORITE.equals(action)) {
            Song song = PlayerManager.get().getCurrent();
            if (song != null) {
                LibraryStore.get(this).toggleFavorite(song);
            }
        } else if (ACTION_STOP.equals(action)) {
            stopPlayback();
            return START_NOT_STICKY;
        }
        updateNotificationAndSession();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        artworkSeq++;
        PlayerManager.get().removeListener(this);
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
            mediaSession = null;
        }
        super.onDestroy();
    }

    private void stopPlayback() {
        PlayerManager.get().pause();
        stopForeground(true);
        stopSelf();
    }

    private void createChannel() {
        NotificationChannel channel =
                new NotificationChannel(CHANNEL_ID, "播放控制", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        notificationManager.createNotificationChannel(channel);
    }

    // ---------------- PlayerManager 回调 ----------------

    @Override
    public void onSongChanged(Song song) {
        updateNotificationAndSession();
    }

    @Override
    public void onPlayStateChanged(boolean playing) {
        updateNotificationAndSession();
    }

    @Override
    public void onProgress(int positionMs, int durationMs) {
        updatePlaybackState();
    }

    @Override
    public void onError(String message) {
    }

    private void updateNotificationAndSession() {
        Song song = PlayerManager.get().getCurrent();
        if (song == null) {
            stopForeground(true);
            stopSelf();
            return;
        }
        Bitmap cachedArtwork = song.pic != null && song.pic.equals(artworkPic)
                ? artworkBitmap : null;
        updatePlaybackState(song);
        updateMetadata(song, cachedArtwork);
        startForeground(NOTIFICATION_ID, buildNotification(song, cachedArtwork));
        requestArtwork(song);
    }

    /**
     * 加载通知栏大图标。通知栏对 Bitmap 大小有限制，直接把原图（例如 1400×1400）
     * 塞进去会被系统丢掉或压糊，所以这里统一裁成正方形并缩放到 576px、RGB_565。
     */
    private void requestArtwork(Song song) {
        final String pic = song.pic == null ? "" : song.pic;
        if (pic.isEmpty()) {
            artworkPic = "";
            artworkBitmap = null;
            return;
        }
        if (pic.equals(artworkPic) && artworkBitmap != null) {
            return;
        }
        if (pic.equals(artworkLoadingPic)) {
            return;
        }
        artworkLoadingPic = pic;
        final int seq = ++artworkSeq;
        loadArtwork(pic, seq, 0);
    }

    private void loadArtwork(final String pic, final int seq, final int attempt) {
        TaskRunner.run(() -> {
            if (attempt > 0) {
                try {
                    Thread.sleep(1200L * attempt);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            if (seq != artworkSeq) {
                return;
            }
            Bitmap source = null;
            String highRes = highResCoverUrl(pic);
            if (!highRes.equals(pic)) {
                source = ImageLoader.loadBitmap(highRes, 576);
            }
            if (source == null) {
                source = ImageLoader.loadBitmap(pic, 576);
            }
            final Bitmap icon = source == null ? null : toNotificationArtwork(source);
            TaskRunner.runOnMain(() -> {
                if (seq != artworkSeq || mediaSession == null) {
                    return;
                }
                Song current = PlayerManager.get().getCurrent();
                if (current == null || !pic.equals(current.pic)) {
                    return;
                }
                if (icon == null) {
                    // 偶发网络失败时重试两次，避免通知栏一直空着。
                    if (attempt < 2) {
                        loadArtwork(pic, seq, attempt + 1);
                    } else {
                        artworkLoadingPic = "";
                    }
                    return;
                }
                artworkLoadingPic = "";
                artworkPic = pic;
                artworkBitmap = icon;
                updateMetadata(current, icon);
                notificationManager.notify(NOTIFICATION_ID, buildNotification(current, icon));
            });
        });
    }

    /** 尽量向平台要一张更大的封面；失败时上层会退回原 URL。 */
    private static String highResCoverUrl(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        String result = url;
        if (result.startsWith("http://")) {
            result = "https://" + result.substring(7);
        }
        // QQ 音乐：T002R300x300M000 -> T002R800x800M000
        result = result.replace("T002R300x300M000", "T002R800x800M000");
        result = result.replace("T002R500x500M000", "T002R800x800M000");
        // 酷狗：union_cover 的 {size} 占位
        result = result.replace("{size}", "800");
        // 酷我歌单导入里可能只存了相对封面路径；再把它升级到 800。
        if (!result.contains("://")) {
            while (result.startsWith("/")) {
                result = result.substring(1);
            }
            result = "https://img1.kuwo.cn/star/albumcover/" + result;
        }
        result = result.replaceFirst(
                "(img\\d*\\.kuwo\\.cn/star/albumcover)/\\d{2,4}/", "$1/800/");
        return result;
    }

    /** 通知栏大图标：居中裁剪成正方形，再缩放到 576×576 的软件位图。 */
    private static Bitmap toNotificationArtwork(Bitmap source) {
        if (source == null) {
            return null;
        }
        try {
            int width = source.getWidth();
            int height = source.getHeight();
            if (width <= 0 || height <= 0) {
                return null;
            }
            int side = Math.min(width, height);
            Bitmap square = source;
            if (width != height) {
                square = Bitmap.createBitmap(source, (width - side) / 2,
                        (height - side) / 2, side, side);
            }
            final int size = 576;
            Bitmap scaled = Bitmap.createScaledBitmap(square, size, size, true);
            Bitmap result = scaled.copy(Bitmap.Config.RGB_565, false);
            return result != null ? result : scaled;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void updatePlaybackState() {
        Song song = PlayerManager.get().getCurrent();
        if (song != null) {
            updatePlaybackState(song);
        }
    }

    private void updatePlaybackState(Song song) {
        if (mediaSession == null) {
            return;
        }
        long position = PlayerManager.get().getPosition();
        int state = PlayerManager.get().isPlaying()
                ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        PlaybackState.Builder b = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO
                        | PlaybackState.ACTION_STOP)
                .setState(state, position, 1.0f);
        mediaSession.setPlaybackState(b.build());
    }

    private void updateMetadata(Song song, Bitmap artwork) {
        if (mediaSession == null) {
            return;
        }
        MediaMetadata.Builder b = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, song.name)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, song.singer)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, song.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, song.duration * 1000L);
        if (artwork != null) {
            // 部分系统（Android 13+ 的媒体控制中心/锁屏）优先取 MediaSession 封面。
            // 只放一份，避免 Binder 传输超过 1MB。
            b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork);
        }
        mediaSession.setMetadata(b.build());
    }

    private Notification buildNotification(Song song, Bitmap artwork) {
        Intent contentIntent = new Intent(this, MainActivity.class);
        contentIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPI = PendingIntent.getActivity(this, 0, contentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent favoritePI = actionPI(ACTION_TOGGLE_FAVORITE);
        PendingIntent prevPI = actionPI(ACTION_PREV);
        PendingIntent playPausePI = actionPI(ACTION_PLAY_PAUSE);
        PendingIntent nextPI = actionPI(ACTION_NEXT);
        PendingIntent desktopLyricPI = actionPI(ACTION_TOGGLE_DESKTOP_LYRIC);
        PendingIntent stopPI = actionPI(ACTION_STOP);

        boolean playing = PlayerManager.get().isPlaying();
        int playIcon = playing ? R.drawable.ic_pause : R.drawable.ic_play;
        boolean favorite = LibraryStore.get(this).isFavorite(song);
        int favoriteIcon = favorite ? R.drawable.ic_heart : R.drawable.ic_heart_outline;

        Notification.MediaStyle style = new Notification.MediaStyle()
                .setMediaSession(mediaSession.getSessionToken())
                // 爱心固定在展开通知最左边，紧凑视图仍保留上一首/播放/下一首。
                .setShowActionsInCompactView(1, 2, 3);

        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_music_note)
                .setContentTitle(song.name)
                .setContentText(song.singer)
                .setContentIntent(contentPI)
                .setStyle(style)
                .setOngoing(true)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setDeleteIntent(stopPI)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, favoriteIcon),
                        favorite ? "取消喜欢" : "喜欢", favoritePI).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_skip_previous), "上一首", prevPI).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, playIcon), playing ? "暂停" : "播放", playPausePI).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_skip_next), "下一首", nextPI).build())
                .addAction(new Notification.Action.Builder(
                        desktopLyricIcon(desktopLyricEnabled),
                        desktopLyricEnabled ? "关闭桌面歌词" : "桌面歌词",
                        desktopLyricPI).build());

        if (artwork != null) {
            builder.setLargeIcon(artwork);
        }
        return builder.build();
    }

    /**
     * 通知栏「桌面歌词」按钮图标：白字「词」；开启后右下角加一个对勾徽标，
     * 再按一次恢复成纯「词」。
     */
    private Icon desktopLyricIcon(boolean checked) {
        final int size = 96;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);

        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(0xFFFFFFFF);
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(checked ? 50f : 62f);
        float cx = checked ? size * 0.375f : size / 2f;
        float cy = checked ? size * 0.35f : size / 2f;
        Paint.FontMetrics fm = text.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText("词", cx, baseline, text);

        if (checked) {
            float bx = size * 0.83f;
            float by = size * 0.83f;
            float r = size * 0.165f;

            // 清掉徽标区域，避免和「词」字右下角笔画糊在一起。
            Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            canvas.drawCircle(bx, by, r + 3f, clear);

            // 实心圆 + 透明对勾；通知栏按 alpha 着色时对勾依然能看出来。
            Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
            badge.setColor(0xFFFFFFFF);
            canvas.drawCircle(bx, by, r, badge);

            Paint check = new Paint(Paint.ANTI_ALIAS_FLAG);
            check.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            check.setStyle(Paint.Style.STROKE);
            check.setStrokeWidth(size * 0.07f);
            check.setStrokeCap(Paint.Cap.ROUND);
            check.setStrokeJoin(Paint.Join.ROUND);
            Path path = new Path();
            path.moveTo(bx - r * 0.55f, by);
            path.lineTo(bx - r * 0.12f, by + r * 0.42f);
            path.lineTo(bx + r * 0.58f, by - r * 0.42f);
            canvas.drawPath(path, check);
        }

        return Icon.createWithBitmap(bmp);
    }

    private PendingIntent actionPI(String action) {
        Intent i = new Intent(this, PlaybackService.class).setAction(action);
        return PendingIntent.getService(this, action.hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
