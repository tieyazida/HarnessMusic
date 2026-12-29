package com.tieyazida.claudemusic.player;

import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.tieyazida.claudemusic.PlaybackService;
import com.tieyazida.claudemusic.PlayerActivity;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.util.AudioCache;
import com.tieyazida.claudemusic.util.TaskRunner;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 播放器单例：封装 MediaPlayer，负责播放队列、进度、播放模式与回调。
 */
public final class PlayerManager {
    public static final int MODE_LIST_LOOP = 0;
    public static final int MODE_SINGLE_LOOP = 1;
    public static final int MODE_SHUFFLE = 2;

    public interface Listener {

        void onSongChanged(Song song);

        void onPlayStateChanged(boolean playing);

        void onProgress(int positionMs, int durationMs);

        void onError(String message);

        /** 歌单内容或播放顺序发生变化（当前歌曲未切换）。 */
        default void onPlaylistChanged() {
        }

    }

    private static volatile PlayerManager instance;
    private static Context appContext;

    private final MediaPlayer player = new MediaPlayer();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();

    private List<Song> playlist = new ArrayList<>();
    private int currentIndex = -1;
    private int playMode = MODE_LIST_LOOP;
    /** 随机播放的隐藏循环队列：元素为 playlist 的下标。 */
    private final List<Integer> shuffleQueue = new ArrayList<>();
    /** 当前歌曲在随机队列中的位置。 */
    private int shufflePos = -1;
    /** 当前播放顺序（随机模式下就是隐藏队列顺序），供光碟列表展示。 */
    private final List<Song> playOrder = new ArrayList<>();
    /** 播放顺序版本号：歌单或随机队列变化时递增。 */
    private int orderVersion = 0;
    private String quality = "320k";
    private boolean prepared = false;
    /** 加载序号：每次 loadAndPlay 递增，用作 loadToken，避免同一毫秒内 token 撞车。 */
    private long loadSeq = 0;
    private String loadToken = "";
    /** 本次加载已经处理过失败（换源/切歌）的 token：同一次加载只处理一次，防止旧回调二次触发。 */
    private String handledFailureToken = "";
    /** 已排队一次「错误回调延迟复核」的 token，避免连续错误回调重复排队。 */
    private String pendingErrorToken = "";
    private int pendingSeekMs = -1;
    /** 加载完成后是否继续播放（音源切换时保留原播放状态）。 */
    private boolean resumePlayAfterPrepare = false;
    private int tickCount = 0;
    /** 连续「取链失败/播放出错」次数；尝试完整个队列后停止，避免无限循环。 */
    private int failStreak = 0;
    /** 已排队一次自动跳歌，避免同一时刻多个错误重复跳。 */
    private boolean autoSkipScheduled = false;
    /** 手动指定单曲音源时的逐个回退顺序（与播放页音源列表一致）。 */
    private static final String[] SOURCE_ORDER = {"wy", "tx", "kg", "kw"};
    /** 当前歌曲已经失败的音源，避免在同曲回退中重复尝试。 */
    private final Set<String> failedSources = new HashSet<>();
    /** 同曲回退时不再重复尝试全局音源。 */
    private boolean ignoreGlobalSource = false;
    /** 是否已经进入最后一次自动默认音源尝试。 */
    private boolean finalAutomaticAttempt = false;
    /** 播放失败后同曲换源时，已经试过的音源，避免重复搜索。 */
    private final Set<String> triedAlternativeSources = new HashSet<>();
    /** 换源成功后待播放的直链，只对下一次 loadAndPlay 生效。 */
    private String pendingUrl;
    private String pendingUrlSource = "";
    /** 正在后台搜同曲换源，避免连续报错时重复发起。 */
    private boolean alternativeInFlight = false;

    private PlayerManager() {
        try {
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build());
        } catch (Exception ignored) {
        }

        player.setOnPreparedListener(mp -> {
            prepared = true;
            // 成功出声说明这一首的取链/解码链路可用，重置连续失败计数
            failStreak = 0;
            autoSkipScheduled = false;
            if (pendingSeekMs >= 0) {
                int seek = pendingSeekMs;
                pendingSeekMs = -1;
                mp.seekTo(seek);
                boolean resume = resumePlayAfterPrepare;
                resumePlayAfterPrepare = false;
                if (resume) {
                    mp.start();
                    notifyPlayState(true);
                    startPlaybackService();
                } else {
                    notifyPlayState(false);
                }
                notifySongChanged();
                notifyProgress(seek, mp.getDuration());
            } else {
                resumePlayAfterPrepare = false;
                mp.start();
                notifyPlayState(true);
                notifySongChanged();
                notifyProgress();
                startPlaybackService();
            }
            saveSession();
        });

        player.setOnCompletionListener(mp -> {
            if (playMode == MODE_SINGLE_LOOP) {
                try {
                    mp.seekTo(0);
                    mp.start();
                } catch (Exception ignored) {
                }
            } else {
                step(1);
            }
        });

        player.setOnErrorListener((mp, what, extra) -> {
            resumePlayAfterPrepare = false;
            // 正在为上一段失败找替换源时，这个错误多半来自被放弃的那条旧链接，忽略即可，
            // 否则会在换源成功后又触发一轮回退，最终把好好的歌切成下一首。
            if (alternativeInFlight) {
                android.util.Log.i("PlayerManager", "忽略换源期间的旧错误回调 what=" + what + " extra=" + extra);
                return true;
            }
            // reset()/setDataSource() 会立刻抛出上一条链接遗留的错误回调（实测换源成功时必然出现），
            // 所以不要马上回退：等新的音源加载/出声（实测 0.4 秒，留 1.5 秒余量）再判断。
            final String tokenAtError = loadToken;
            if (tokenAtError.equals(pendingErrorToken)) {
                return true;
            }
            pendingErrorToken = tokenAtError;
            handler.postDelayed(() -> {
                pendingErrorToken = "";
                if (!tokenAtError.equals(loadToken) || alternativeInFlight) {
                    return;
                }
                boolean alive;
                try {
                    alive = prepared && player.isPlaying();
                } catch (Exception e) {
                    alive = false;
                }
                if (alive) {
                    android.util.Log.i("PlayerManager",
                            "忽略迟到的播放错误回调 what=" + what + " extra=" + extra + "（新音源已正常播放）");
                    return;
                }
                // 链接过期/解码失败时：自动/全局模式直接切下一首；手动单曲音源按顺序回退。
                retrySourceAfterFailure("播放出错", tokenAtError);
            }, 1500);
            return true;
        });

        handler.postDelayed(progressTick, 500);
    }

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            try {
                if (player.isPlaying()) {
                    notifyProgress();
                    tickCount++;
                    if (tickCount >= 10) {
                        tickCount = 0;
                        saveSession();
                    }
                }
            } catch (Exception ignored) {
            }
            handler.postDelayed(this, 500);
        }
    };

    public static PlayerManager get() {
        if (instance == null) {
            synchronized (PlayerManager.class) {
                if (instance == null) {
                    instance = new PlayerManager();
                }
            }
        }
        return instance;
    }

    /** 传入 Application Context，供本地音乐（content URI）播放使用。 */
    public static void init(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
    }

    // ---------------- 播放控制 ----------------

    public void playList(List<Song> list, int index) {
        if (list == null || list.isEmpty()) {
            return;
        }
        playlist = new ArrayList<>(list);
        currentIndex = Math.max(0, Math.min(index, list.size() - 1));
        failStreak = 0;
        autoSkipScheduled = false;
        rebuildPlayOrderForMode();
        loadAndPlay(playlist.get(currentIndex));
        openPlayer();
    }

    /** 开始播放时自动进入全屏播放器。 */
    private void openPlayer() {
        if (appContext == null) {
            return;
        }
        try {
            Intent i = new Intent(appContext, PlayerActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            appContext.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    public void play(Song song) {
        List<Song> single = new ArrayList<>();
        single.add(song);
        playList(single, 0);
    }

    public void toggle() {
        if (!prepared) {
            Song s = getCurrent();
            if (s != null) {
                loadAndPlay(s);
            }
            return;
        }
        try {
            if (player.isPlaying()) {
                player.pause();
                notifyPlayState(false);
            } else {
                player.start();
                notifyPlayState(true);
            }
        } catch (Exception ignored) {
        }
    }

    public void play() {
        if (!prepared) {
            Song s = getCurrent();
            if (s != null) {
                loadAndPlay(s);
            }
            return;
        }
        try {
            if (!player.isPlaying()) {
                player.start();
                notifyPlayState(true);
            }
        } catch (Exception ignored) {
        }
    }

    public void pause() {
        try {
            if (player.isPlaying()) {
                player.pause();
                notifyPlayState(false);
                saveSession();
            }
        } catch (Exception ignored) {
        }
    }

    public void next() {
        failStreak = 0;
        autoSkipScheduled = false;
        step(1);
    }

    public void prev() {
        failStreak = 0;
        autoSkipScheduled = false;
        step(-1);
    }

    /** 跳转到队列指定位置播放（直接点选，不改变随机队列的既有顺序）。 */
    public void playAt(int index) {
        if (playlist.isEmpty() || index < 0 || index >= playlist.size() || index == currentIndex) {
            return;
        }
        currentIndex = index;
        failStreak = 0;
        autoSkipScheduled = false;
        if (playMode == MODE_SHUFFLE) {
            int pos = shuffleQueue.indexOf(index);
            if (pos >= 0) {
                shufflePos = pos;
            } else {
                resetShuffleQueue();
            }
            rebuildPlayOrder();
        }
        loadAndPlay(playlist.get(currentIndex));
    }

    /** 按播放顺序前进/后退若干首（供光碟拖动使用），只加载最终的一首。 */
    public void skip(int steps) {
        if (playlist.isEmpty() || steps == 0) {
            return;
        }
        failStreak = 0;
        autoSkipScheduled = false;
        int direction = steps > 0 ? 1 : -1;
        for (int i = 0; i < Math.abs(steps); i++) {
            moveCursor(direction);
        }
        loadAndPlay(playlist.get(currentIndex));
    }

    /** 手动切换当前歌曲的播放音源，保留进度与播放状态。
     *  手动指定音源时只尝试该音源，失败后不再自动跨源兜底；传空串则回到自动模式。
     *
     * @param source wy/tx/kg/kw；传空串表示自动选择（原音源失效时自动切换）。
     */
    public void switchSource(String source) {
        Song song = getCurrent();
        if (song == null) {
            return;
        }
        String target = source == null ? "" : source.trim();
        int pos = getPosition();
        boolean resumeAfterPrepare = !isPrepared() || isPlaying();
        song.manualSource = target;
        song.playSource = "";
        failStreak = 0;
        autoSkipScheduled = false;
        resetSourceFallback();
        loadAndPlay(song, pos, resumeAfterPrepare);
    }

    /** 设置所有歌曲的全局首选音源；空串恢复按歌曲原音源自动选择。 */
    public void setGlobalSource(String source) {
        if (appContext == null) {
            return;
        }
        String trimmed = source == null ? "" : source.trim();
        String target = (PlaybackSettings.isSupportedSource(trimmed) || com.tieyazida.claudemusic.api.LxSourceManager.isScriptSource(trimmed)) ? trimmed : "";
        new PlaybackSettings(appContext).setGlobalSource(target);
        // 全局设置优先于歌曲此前保存的手动选择，确保队列里的每一首都从该源开始。
        for (Song song : playlist) {
            song.manualSource = "";
            song.playSource = "";
        }
        Song current = getCurrent();
        if (current != null) {
            int pos = getPosition();
            boolean resumeAfterPrepare = !isPrepared() || isPlaying();
            failStreak = 0;
            autoSkipScheduled = false;
            resetSourceFallback();
            loadAndPlay(current, pos, resumeAfterPrepare);
        }
    }

    public String getGlobalSource() {
        return appContext == null ? "" : new PlaybackSettings(appContext).getGlobalSource();
    }

    public void seekTo(int ms) {
        try {
            if (prepared) {
                player.seekTo(ms);
                notifyProgress();
                saveSession();
            }
        } catch (Exception ignored) {
        }
    }

    private void step(int direction) {
        if (playlist.isEmpty()) {
            return;
        }
        moveCursor(direction);
        loadAndPlay(playlist.get(currentIndex));
    }

    /** 只移动播放游标，不触发加载。随机模式下沿隐藏循环队列移动。 */
    private void moveCursor(int direction) {
        if (playlist.isEmpty()) {
            return;
        }
        if (playMode == MODE_SHUFFLE && playlist.size() > 1) {
            if (shuffleQueue.isEmpty()) {
                resetShuffleQueue();
            }
            if (shuffleQueue.isEmpty()) {
                return;
            }
            if (shufflePos < 0) {
                shufflePos = 0;
            }
            int size = shuffleQueue.size();
            shufflePos = direction > 0
                    ? (shufflePos + 1) % size
                    : (shufflePos - 1 + size) % size;
            currentIndex = shuffleQueue.get(shufflePos);
        } else {
            currentIndex = (currentIndex + direction + playlist.size()) % playlist.size();
        }
    }

    private void loadAndPlay(Song song) {
        resetSourceFallback();
        loadAndPlay(song, -1, false);
    }

    private void resetSourceFallback() {
        failedSources.clear();
        triedAlternativeSources.clear();
        pendingUrl = null;
        pendingUrlSource = "";
        alternativeInFlight = false;
        ignoreGlobalSource = false;
        finalAutomaticAttempt = false;
    }

    /** 加载并播放；seekMs >= 0 时加载完成后跳到该进度。 */
    private void loadAndPlay(Song song, int seekMs, boolean resumeAfterPrepare) {
        if (seekMs >= 0) {
            pendingSeekMs = seekMs;
        }
        resumePlayAfterPrepare = resumeAfterPrepare;
        prepared = false;
        // 记录最近播放
        if (appContext != null && song != null) {
            LibraryStore.get(appContext).addHistory(song);
        }
        final String token = String.valueOf(++loadSeq);
        loadToken = token;
        notifySongChanged();
        notifyPlayState(false);
        notifyProgress(0, song.duration * 1000);
        // 先把前台服务拉起来：若等 prepare 完成后再启动，用户可能已经退出应用，
        // Android 12+ 会拒绝后台启动前台服务，导致有声音但通知栏没有媒体通知。
        startPlaybackService();
        try {
            player.reset();
        } catch (Exception ignored) {
        }

        final String globalSource = ignoreGlobalSource ? "" : getGlobalSource();
        // 手动或全局选择音源时强制在线取链，避免原歌曲 ID 下的旧缓存绕过首选音源。
        boolean forceOnline = (song.manualSource != null && !song.manualSource.isEmpty())
                || !globalSource.isEmpty();
        // 播放失败后同曲换源成功时，直接用换源拿到的直链，不再重新取链
        final String pending = pendingUrl;
        final String pendingSource = pendingUrlSource == null ? "" : pendingUrlSource;
        pendingUrl = null;
        pendingUrlSource = "";
        final boolean usePending = pending != null && !pending.isEmpty();
        if (usePending) {
            forceOnline = true;
            if (!pendingSource.isEmpty()) {
                // 同步记录换源结果（后台线程再改会让失败处理读到旧的 active 音源）
                song.playSource = pendingSource;
            }
        }

        // 本地音乐：直接播放 content URI
        if (song.isLocal() && !forceOnline) {
            try {
                if (appContext == null || song.localUri == null || song.localUri.isEmpty()) {
                    advanceAfterFailure("本地音乐不可用", token);
                    return;
                }
                player.setDataSource(appContext, Uri.parse(song.localUri));
                player.prepareAsync();
            } catch (Exception e) {
                advanceAfterFailure("本地音乐播放失败", token);
            }
            return;
        }

        // 已下载到音乐库：优先直接播本地文件（离线可用）
        if (!forceOnline) {
            Song downloaded = song;
            if (downloaded.localUri == null || downloaded.localUri.isEmpty()) {
                downloaded = appContext == null ? null : LibraryStore.get(appContext).findDownload(song);
            }
            if (downloaded != null && downloaded.localUri != null && !downloaded.localUri.isEmpty()) {
                if (playLocalUri(downloaded.localUri)) {
                    return;
                }
            }
        }

        // 音频缓存：已缓存的歌曲直接播本地文件（手动切换音源时不使用旧缓存）
        File cacheFile = forceOnline ? null : AudioCache.getCacheFile(appContext, song.id);
        if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 0) {
            try {
                player.setDataSource(cacheFile.getAbsolutePath());
                player.prepareAsync();
            } catch (Exception e) {
                // 缓存文件损坏：删掉后改走在线取链，别因为一个坏缓存跳过整首
                if (cacheFile.delete()) {
                    loadAndPlay(song, seekMs, resumeAfterPrepare);
                } else {
                    advanceAfterFailure("播放缓存失败", token);
                }
            }
            return;
        }

        TaskRunner.run(() -> {
            final String sourceBefore = song.playbackSource();
            final String url;
            try {
                if (usePending) {
                    // 换源拿到的直链：直接播放，不再重新取链
                    url = pending;
                } else {
                    url = MusicSourceEngine.getPlayUrl(song, quality, globalSource);
                }
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "获取播放链接失败" : e.getMessage();
                final boolean autoMode = song.manualSource == null || song.manualSource.isEmpty();
                TaskRunner.runOnMain(() -> {
                    if (token.equals(loadToken)) {
                        if (autoMode) {
                            // 引擎取链时已按 原音源 → 酷狗 → 酷我 → 网易云 兜底过，直接切下一首
                            advanceAfterFailure(msg, token);
                        } else {
                            // 手动单曲音源：按播放页顺序逐个回退
                            retrySourceAfterFailure(msg, token, globalSource);
                        }
                    }
                });
                return;
            }
            // 跨源兜底成功后，通知界面把底部的「音源」改成实际来源（如酷我）
            final boolean sourceChanged = !sourceBefore.equals(song.playbackSource());
            if (sourceChanged) {
                TaskRunner.runOnMain(() -> {
                    if (token.equals(loadToken)) {
                        notifySongChanged();
                        saveSession();
                    }
                });
            }
            // 后台缓存音频，不阻塞播放；跨源兜底的音频和手动切源都不写回原歌曲缓存，
            // 避免下次按原歌曲 ID 播放到其它音源的缓存
            if (cacheFile != null && !sourceChanged) {
                TaskRunner.run(() -> AudioCache.downloadToFile(url, cacheFile));
            }
            TaskRunner.runOnMain(() -> {
                if (!token.equals(loadToken)) {
                    return;
                }
                try {
                    player.setDataSource(url);
                    player.prepareAsync();
                } catch (Exception e) {
                    retrySourceAfterFailure("播放器初始化失败", token);
                }
            });
        });
    }

    /** 播放阶段失败时：全局音源直接切歌；自动模式先同曲换源（酷狗→酷我→网易云）再切歌；手动音源按 SOURCE_ORDER 回退。 */
    private void retrySourceAfterFailure(String reason, String token) {
        retrySourceAfterFailure(reason, token, "");
    }

    private void retrySourceAfterFailure(String reason, String token, String globalSource) {
        if (token == null || !token.equals(loadToken)) {
            return;
        }
        // 同一次加载只处理一次失败：setDataSource 抛异常和 onError 回调可能对同一条链接都触发，
        // 若都往下走会「换源成功→又换一次→把能播的歌切成下一首」。
        if (token.equals(handledFailureToken)) {
            return;
        }
        handledFailureToken = token;
        Song song = getCurrent();
        if (song == null) {
            return;
        }
        String manual = song.manualSource == null ? "" : song.manualSource;
        // 全局音源只在还没被忽略时生效（手动回退流程里 ignoreGlobalSource=true）。
        String global = globalSource == null ? "" : globalSource;
        if (global.isEmpty() && !ignoreGlobalSource) {
            global = getGlobalSource();
        }
        // 全局音源：所有歌曲只用这一个音源，失效就切下一首，不换源。
        if (!global.isEmpty()) {
            advanceAfterFailure(reason, token);
            return;
        }

        String active = !manual.isEmpty() ? manual : song.playbackSource();
        if (PlaybackSettings.isSupportedSource(active)) {
            failedSources.add(active);
        }
        // 自动模式：先在同一首歌上换音源（酷狗 → 酷我 → 网易云），都失败再切下一首。
        if (manual.isEmpty() && !finalAutomaticAttempt) {
            if (!active.isEmpty()) {
                triedAlternativeSources.add(active);
            }
            tryAlternativeSource(reason, token, active);
            return;
        }
        if (finalAutomaticAttempt) {
            advanceAfterFailure(reason, token);
            return;
        }
        int activeIndex = -1;
        for (int i = 0; i < SOURCE_ORDER.length; i++) {
            if (SOURCE_ORDER[i].equals(active)) {
                activeIndex = i;
                break;
            }
        }
        // 从当前源的下一个开始，按播放页顺序循环寻找尚未失败的源。
        for (int offset = 1; offset <= SOURCE_ORDER.length; offset++) {
            int index = activeIndex < 0 ? offset - 1 : (activeIndex + offset) % SOURCE_ORDER.length;
            String candidate = SOURCE_ORDER[index];
            if (failedSources.contains(candidate)) {
                continue;
            }
            failedSources.add(candidate);
            song.manualSource = candidate;
            song.playSource = "";
            ignoreGlobalSource = true;
            notifyError(shortFailureReason(reason) + "，切换" + sourceName(candidate));
            loadAndPlay(song, Math.max(0, getPosition()), true);
            return;
        }

        // 所有候选源都失败后，清掉手动/全局选择，只尝试一次歌曲的自动默认音源。
        song.manualSource = "";
        song.playSource = "";
        ignoreGlobalSource = true;
        finalAutomaticAttempt = true;
        notifyError("候选音源均失效，尝试自动默认音源");
        loadAndPlay(song, Math.max(0, getPosition()), true);
    }

    /**
     * 自动模式下同曲换源：按 酷狗 → 酷我 → 网易云 在后台找同曲取链，
     * 成功后用拿到的直链重载当前歌曲；全部失败才切下一首。
     */
    private void tryAlternativeSource(String reason, String token, String origin) {
        final Song song = getCurrent();
        if (song == null || alternativeInFlight) {
            return;
        }
        final String fromSource = origin == null ? "" : origin;
        // 主线程快照，避免后台线程读 Set 时与主线程写入并发
        final Set<String> tried = new HashSet<>(triedAlternativeSources);
        alternativeInFlight = true;
        TaskRunner.run(() -> {
            MusicSourceEngine.PlayUrlResult alt = null;
            try {
                alt = MusicSourceEngine.findAlternativeSource(song, quality, fromSource, tried);
            } catch (Exception ignored) {
            }
            final MusicSourceEngine.PlayUrlResult result = alt;
            TaskRunner.runOnMain(() -> {
                alternativeInFlight = false;
                if (token == null || !token.equals(loadToken)) {
                    return;
                }
                if (result == null || result.url == null || result.url.isEmpty()) {
                    advanceAfterFailure(reason, token);
                    return;
                }
                triedAlternativeSources.add(result.source);
                pendingUrl = result.url;
                pendingUrlSource = result.source;
                notifyError(shortFailureReason(reason) + "，切换" + sourceName(result.source));
                loadAndPlay(song, Math.max(0, getPosition()), true);
            });
        });
    }

    private static String shortFailureReason(String reason) {
        return reason != null && reason.length() <= 24 ? reason : "当前音源失效";
    }

    private static String sourceName(String source) {
        switch (source == null ? "" : source) {
            case "wy": return "网易云音乐";
            case "tx": return "QQ音乐";
            case "kg": return "酷狗音乐";
            case "kw": return "酷我音乐";
            default: return "自动音源";
        }
    }

    /**
     * 自动/全局音源模式，或手动音源的全部回退都失败后，自动切换下一首。
     * 连续失败达到队列长度或队列只有一首歌时停止，避免整张列表都失效时无限跳歌。
     */
    private void advanceAfterFailure(String reason, String token) {
        boolean shortReason = reason != null && reason.length() <= 24;
        if (playlist.size() <= 1) {
            // 只有一首歌，无处可跳：如实提示，不循环重试
            notifyError(shortReason ? reason : "本曲音源失效，无法播放");
            return;
        }
        if (autoSkipScheduled) {
            return;
        }
        failStreak++;
        if (failStreak >= playlist.size()) {
            failStreak = 0;
            notifyError("所有音乐源均失效，已停止播放");
            return;
        }
        autoSkipScheduled = true;
        // 取链失败时 e.getMessage() 会很长（含整条回退链），Toast 里换成简短提示
        notifyError(shortReason ? reason + "，自动切换下一首" : "本曲音源失效，自动切换下一首");
        handler.postDelayed(() -> {
            autoSkipScheduled = false;
            // 期间用户可能已经手动切歌/暂停，token 变了就别再跳
            if (token == null || !token.equals(loadToken) || playlist.isEmpty()) {
                return;
            }
            step(1);
        }, 400);
    }

    /** 播放已下载的本地文件；失败返回 false，让调用方回退到在线取链。 */
    private boolean playLocalUri(String uriString) {
        try {
            Uri uri = Uri.parse(uriString);
            if ("file".equals(uri.getScheme())) {
                if (uri.getPath() == null || !new File(uri.getPath()).exists()) {
                    return false;
                }
                player.setDataSource(uri.getPath());
            } else {
                if (appContext == null) {
                    return false;
                }
                player.setDataSource(appContext, uri);
            }
            player.prepareAsync();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------- 状态访问 ----------------

    public boolean isPlaying() {
        try {
            return prepared && player.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isPrepared() {
        return prepared;
    }

    public Song getCurrent() {
        if (currentIndex >= 0 && currentIndex < playlist.size()) {
            return playlist.get(currentIndex);
        }
        return null;
    }

    public List<Song> getPlaylist() {
        return playlist;
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    /** 当前播放顺序（随机模式下为隐藏队列顺序），供光碟列表展示。 */
    public List<Song> getPlaybackOrder() {
        return playOrder;
    }

    /** 当前歌曲在播放顺序中的位置。 */
    public int getPlaybackOrderIndex() {
        if (playMode == MODE_SHUFFLE && shufflePos >= 0) {
            return shufflePos;
        }
        return Math.max(0, currentIndex);
    }

    /** 播放顺序版本号，用于判断光碟列表是否需要刷新。 */
    public int getOrderVersion() {
        return orderVersion;
    }

    public int getPosition() {
        try {
            return prepared ? player.getCurrentPosition() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public int getDuration() {
        try {
            return prepared ? player.getDuration() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    public int getPlayMode() {
        return playMode;
    }

    public void setPlayMode(int mode) {
        if (playMode == mode) {
            return;
        }
        playMode = mode;
        rebuildPlayOrderForMode();
    }

    public String getQuality() {
        return quality;
    }

    public void setQuality(String q) {
        if (q != null && !q.isEmpty()) {
            quality = q;
        }
    }

    public void cyclePlayMode() {
        setPlayMode((playMode + 1) % 3);
    }

    // ---------------- 播放顺序 / 随机队列 ----------------

    /** 歌单结构或播放模式变化后，按当前模式重建播放顺序。 */
    private void rebuildPlayOrderForMode() {
        if (playMode == MODE_SHUFFLE) {
            resetShuffleQueue();
        } else {
            shuffleQueue.clear();
            shufflePos = -1;
            rebuildPlayOrder();
        }
    }

    /** 以当前歌曲为队首，重新生成一轮随机播放顺序。 */
    private void resetShuffleQueue() {
        shuffleQueue.clear();
        shufflePos = -1;
        if (!playlist.isEmpty()) {
            List<Integer> rest = new ArrayList<>();
            for (int i = 0; i < playlist.size(); i++) {
                if (i != currentIndex) {
                    rest.add(i);
                }
            }
            Collections.shuffle(rest, random);
            if (currentIndex >= 0 && currentIndex < playlist.size()) {
                shuffleQueue.add(currentIndex);
                shufflePos = 0;
            }
            shuffleQueue.addAll(rest);
        }
        rebuildPlayOrder();
    }

    /** 根据随机队列（或歌单顺序）生成供 UI 使用的播放顺序。 */
    private void rebuildPlayOrder() {
        playOrder.clear();
        if (playMode == MODE_SHUFFLE) {
            for (int idx : shuffleQueue) {
                if (idx >= 0 && idx < playlist.size()) {
                    playOrder.add(playlist.get(idx));
                }
            }
        } else {
            playOrder.addAll(playlist);
        }
        orderVersion++;
    }

    /** 拖动排序后同步随机队列中的下标，保持队列顺序不变。 */
    private void remapShuffleQueueAfterMove(int from, int to) {
        for (int i = 0; i < shuffleQueue.size(); i++) {
            int v = shuffleQueue.get(i);
            if (v == from) {
                v = to;
            } else if (from < v && v <= to) {
                v--;
            } else if (to <= v && v < from) {
                v++;
            }
            shuffleQueue.set(i, v);
        }
    }

    private void notifyPlaylistChanged() {
        for (Listener l : listeners) {
            l.onPlaylistChanged();
        }
    }

    /** 启动前台播放服务（通知栏媒体通知）；已启动时重复调用只会刷新通知。 */
    public void startPlaybackService() {
        if (appContext == null) {
            return;
        }
        try {
            Intent i = new Intent(appContext, PlaybackService.class);
            i.setAction(PlaybackService.ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(i);
            } else {
                appContext.startService(i);
            }
        } catch (Exception ignored) {
        }
    }

    public void stopPlaybackService() {
        if (appContext == null) {
            return;
        }
        try {
            appContext.stopService(new Intent(appContext, PlaybackService.class));
        } catch (Exception ignored) {
        }
    }

    public boolean hasSession() {
        return !playlist.isEmpty();
    }

    /** 从歌单删除某首歌。 */
    public void removeFromPlaylist(int index) {
        if (playlist.isEmpty() || index < 0 || index >= playlist.size()) {
            return;
        }
        if (playlist.size() == 1) {
            playlist.clear();
            currentIndex = -1;
            prepared = false;
            shuffleQueue.clear();
            shufflePos = -1;
            rebuildPlayOrder();
            try {
                player.reset();
            } catch (Exception ignored) {
            }
            saveSession();
            notifySongChanged();
            notifyPlayState(false);
            return;
        }
        boolean removingCurrent = (index == currentIndex);
        playlist.remove(index);
        if (playMode == MODE_SHUFFLE) {
            int removedAt = shuffleQueue.indexOf(index);
            if (removedAt >= 0) {
                shuffleQueue.remove(removedAt);
                if (removedAt < shufflePos) {
                    shufflePos--;
                }
            }
            for (int i = 0; i < shuffleQueue.size(); i++) {
                int v = shuffleQueue.get(i);
                if (v > index) {
                    shuffleQueue.set(i, v - 1);
                }
            }
            if (removingCurrent) {
                // 删除正在播放的歌：顺延到随机队列里的下一首
                if (shuffleQueue.isEmpty()) {
                    currentIndex = Math.min(index, playlist.size() - 1);
                    resetShuffleQueue();
                } else {
                    if (shufflePos < 0 || shufflePos >= shuffleQueue.size()) {
                        shufflePos = 0;
                    }
                    currentIndex = shuffleQueue.get(shufflePos);
                    rebuildPlayOrder();
                }
                saveSession();
                loadAndPlay(playlist.get(currentIndex));
                return;
            }
            if (index < currentIndex) {
                currentIndex--;
            }
            rebuildPlayOrder();
            saveSession();
            notifyPlaylistChanged();
            return;
        }
        if (index < currentIndex) {
            currentIndex--;
        } else if (removingCurrent) {
            currentIndex = Math.min(currentIndex, playlist.size() - 1);
            rebuildPlayOrder();
            saveSession();
            loadAndPlay(playlist.get(currentIndex));
            return;
        }
        rebuildPlayOrder();
        saveSession();
        notifyPlaylistChanged();
    }

    /** 拖动调整歌单顺序。 */
    public void movePlaylistItem(int from, int to) {
        if (from < 0 || to < 0 || from >= playlist.size() || to >= playlist.size()) {
            return;
        }
        Song s = playlist.remove(from);
        playlist.add(to, s);
        if (from == currentIndex) {
            currentIndex = to;
        } else if (from < currentIndex && to >= currentIndex) {
            currentIndex--;
        } else if (from > currentIndex && to <= currentIndex) {
            currentIndex++;
        }
        if (playMode == MODE_SHUFFLE) {
            remapShuffleQueueAfterMove(from, to);
        }
        rebuildPlayOrder();
        saveSession();
        notifyPlaylistChanged();
    }

    /** 将歌曲插入到当前歌的下一个播放位置。 */
    public void playNext(Song song) {
        if (song == null) {
            return;
        }
        if (playlist.isEmpty() || currentIndex < 0) {
            List<Song> single = new ArrayList<>();
            single.add(song);
            playList(single, 0);
            return;
        }
        int insertAt = Math.min(currentIndex + 1, playlist.size());
        playlist.add(insertAt, song);
        if (playMode == MODE_SHUFFLE) {
            // 下标后移，并把新歌插到随机队列里当前歌曲的后面
            for (int i = 0; i < shuffleQueue.size(); i++) {
                int v = shuffleQueue.get(i);
                if (v >= insertAt) {
                    shuffleQueue.set(i, v + 1);
                }
            }
            int at = Math.min(Math.max(0, shufflePos) + 1, shuffleQueue.size());
            shuffleQueue.add(at, insertAt);
        }
        rebuildPlayOrder();
        saveSession();
        notifyPlaylistChanged();
    }

    private void saveSession() {
        if (appContext == null || playlist.isEmpty()) {
            return;
        }
        int pos = 0;
        try {
            pos = player.getCurrentPosition();
        } catch (Exception ignored) {
        }
        LibraryStore.get(appContext).saveSession(playlist, currentIndex, pos, playMode);
    }

    /** 恢复上次的歌单与进度（不自动播放）。 */
    public void restoreSession() {
        if (appContext == null) {
            return;
        }
        applyRestoredSession(LibraryStore.get(appContext).restoreSession());
    }

    /**
     * 应用后台解析好的上次播放队列（需在主线程调用）。
     *
     * <p>解析改到后台后，用户可能在恢复完成前已经手动开始播放；此时保留用户的选择，
     * 不覆盖当前队列。</p>
     */
    public void applyRestoredSession(LibraryStore.Session s) {
        if (s == null || s.playlist == null || s.playlist.isEmpty()) {
            return;
        }
        if (!playlist.isEmpty()) {
            return;
        }
        playlist = new ArrayList<>(s.playlist);
        currentIndex = Math.min(Math.max(0, s.index), playlist.size() - 1);
        playMode = s.playMode;
        rebuildPlayOrderForMode();
        pendingSeekMs = Math.max(0, s.positionMs);
        loadAndPlay(playlist.get(currentIndex));
    }

    // ---------------- 回调 ----------------

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifySongChanged() {
        Song s = getCurrent();
        for (Listener l : listeners) {
            l.onSongChanged(s);
        }
    }

    private void notifyPlayState(boolean playing) {
        for (Listener l : listeners) {
            l.onPlayStateChanged(playing);
        }
    }

    private void notifyProgress() {
        try {
            int p = player.getCurrentPosition();
            int d = player.getDuration();
            notifyProgress(p, d);
        } catch (Exception ignored) {
        }
    }

    private void notifyProgress(int p, int d) {
        for (Listener l : listeners) {
            l.onProgress(p, d);
        }
    }

    private void notifyError(String msg) {
        for (Listener l : listeners) {
            l.onError(msg);
        }
    }

}
