package com.tieyazida.claudemusic;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.tieyazida.claudemusic.adapter.DiscAdapter;
import com.tieyazida.claudemusic.adapter.LyricAdapter;
import com.tieyazida.claudemusic.api.LyricParser;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.model.LyricLine;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.ColorUtil;
import com.tieyazida.claudemusic.util.EdgeToEdge;
import com.tieyazida.claudemusic.util.ImageLoader;
import com.tieyazida.claudemusic.util.TaskRunner;
import com.tieyazida.claudemusic.util.TimeUtil;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class PlayerActivity extends AppCompatActivity implements PlayerManager.Listener {

    private TextView title;
    private TextView singer;
    private TextView sourceChip;
    private TextView curTime;
    private TextView totalTime;
    private TextView toggleLyric;
    private TextView noLyric;
    private ImageView playBtn;
    private ImageView modeBtn;
    private FrameLayout cover;
    private RecyclerView discPager;
    private DiscAdapter discAdapter;
    private PagerSnapHelper pagerSnap;
    private LinearLayoutManager discLayoutManager;
    private int currentPosition = 0;
    private int lastOrderIndex = -1;
    private int lastOrderVersion = -1;
    private boolean fromPagerSwipe = false;
    /** 光碟是否由用户手指拖动（用于区分程序触发的滚动）。 */
    private boolean discDragging = false;
    private LinearLayout coverPage;
    private LinearLayout lyricPage;
    private RecyclerView lyricList;
    private SeekBar seekbar;
    private View root;
    private View topInfo;
    private TextView infoTitle;
    private TextView infoSinger;
    private ImageView infoLike;
    private ImageView infoComment;
    private ImageView lyricPlayBtn;
    private View centerLine;
    private ImageView stylus;
    private TextView transToggle;
    private TextView lyricTimeView;
    private TextView qualityLabel;

    private LyricAdapter lyricAdapter;
    private ObjectAnimator rotation;
    private List<LyricLine> lyrics = new ArrayList<>();
    private boolean userSeeking = false;
    private boolean onLyricPage = false;
    private long lastLyricTime = -1;
    private int currentBgColor = 0xFFFBE9E9;
    private boolean userDragging = false;
    private int currentLyricIndex = -1;
    private int lastScrollTargetIndex = -1;
    private int lastHighlightedPosition = -1;
    private int lyricItemHeight = 0;

    private final Handler autoScrollHandler = new Handler(Looper.getMainLooper());
    private final Runnable autoScrollRunnable = new Runnable() {
        @Override
        public void run() {
            userDragging = false;
            setLyricToolsVisible(false);
            if (onLyricPage && currentLyricIndex >= 0) {
                lastScrollTargetIndex = currentLyricIndex;
                smoothCenterLyric(currentLyricIndex);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);
        EdgeToEdge.applyPadding(this);

        title = findViewById(R.id.player_title);
        singer = findViewById(R.id.player_singer);
        sourceChip = findViewById(R.id.player_source_chip);
        curTime = findViewById(R.id.player_cur_time);
        totalTime = findViewById(R.id.player_total_time);
        toggleLyric = findViewById(R.id.player_toggle_lyric);
        noLyric = findViewById(R.id.player_no_lyric);
        playBtn = findViewById(R.id.player_play);
        modeBtn = findViewById(R.id.player_mode);
        cover = findViewById(R.id.player_cover);
        discPager = findViewById(R.id.disc_pager);
        coverPage = findViewById(R.id.player_cover_page);
        lyricPage = findViewById(R.id.player_lyric_page);
        lyricList = findViewById(R.id.player_lyric_list);
        seekbar = findViewById(R.id.player_seekbar);
        root = findViewById(R.id.player_root);
        topInfo = findViewById(R.id.player_top_info);
        infoTitle = findViewById(R.id.player_info_title);
        infoSinger = findViewById(R.id.player_info_singer);
        infoLike = findViewById(R.id.player_info_like);
        infoComment = findViewById(R.id.player_info_comment);
        lyricPlayBtn = findViewById(R.id.player_lyric_play);
        centerLine = findViewById(R.id.player_lyric_center_line);
        stylus = findViewById(R.id.player_stylus);
        stylus.setPivotX(dp(80));
        stylus.setPivotY(dp(31));
        transToggle = findViewById(R.id.player_trans_toggle);
        lyricTimeView = findViewById(R.id.player_lyric_time);
        qualityLabel = findViewById(R.id.quality_label);

        // 关键修复：给 RecyclerView 增加上下 Padding，并允许子项超出绘制
        // 如果不设这个，RecyclerView 的第一项永远无法滚动到屏幕正中间
        lyricList.post(() -> {
            int height = lyricList.getHeight();
            if (height > 0) {
                // 设置上下边距为高度的一半，保证任何一项都能滚到中间
                lyricList.setPadding(0, height / 2, 0, height / 2);
                lyricList.setClipToPadding(false);
            }
        });

        lyricAdapter = new LyricAdapter(this, () -> showCover());
        lyricList.setLayoutManager(new LinearLayoutManager(this));
        lyricList.setAdapter(lyricAdapter);
        lyricPage.setOnClickListener(v -> showCover());
        // 歌词页整块区域都支持单击切换回黑胶封面。用 GestureDetector 区分单击与滑动，
        // 这样在歌词行之间的空白处也能切换，同时不会影响上下滚动歌词。
        final GestureDetector lyricTapDetector = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        return true;
                    }

                    @Override
                    public boolean onSingleTapUp(MotionEvent e) {
                        if (onLyricPage) {
                            showCover();
                        }
                        return true;
                    }
                });
        lyricList.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            @Override
            public boolean onInterceptTouchEvent(RecyclerView rv, MotionEvent e) {
                lyricTapDetector.onTouchEvent(e);
                return false;
            }
        });
        lyricList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    userDragging = true;
                    setLyricToolsVisible(true);
                    autoScrollHandler.removeCallbacks(autoScrollRunnable);
                } else if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    if (userDragging) {
                        autoScrollHandler.removeCallbacks(autoScrollRunnable);
                        autoScrollHandler.postDelayed(autoScrollRunnable, 4000);
                    }
                }
            }

            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                updateLyricAlpha();
            }
        });

        discLayoutManager = new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false);
        discPager.setLayoutManager(discLayoutManager);
        discAdapter = new DiscAdapter(() -> showLyric());
        discPager.setAdapter(discAdapter);
        pagerSnap = new PagerSnapHelper();
        pagerSnap.attachToRecyclerView(discPager);
        discPager.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    discDragging = true;
                    stylus.animate().rotation(-30f).setDuration(200).start();
                } else if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    onPagerIdle();
                }
            }

            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                updateDiscAlpha();
                if (rotation == null) {
                    resetRotation();
                }
            }
        });
        discAdapter.setSongs(PlayerManager.get().getPlaybackOrder());
        int n = discAdapter.getSongCount();
        int orderIndex = PlayerManager.get().getPlaybackOrderIndex();
        currentPosition = n > 0 ? orderIndex + n * 500 : 0;
        lastOrderIndex = orderIndex;
        lastOrderVersion = PlayerManager.get().getOrderVersion();
        discPager.post(() -> {
            discPager.scrollToPosition(currentPosition);
            discPager.post(this::resetRotation);
        });

        rotation = null;

        findViewById(R.id.player_collapse).setOnClickListener(v -> finish());
        playBtn.setOnClickListener(v -> PlayerManager.get().toggle());
        findViewById(R.id.player_prev).setOnClickListener(v -> PlayerManager.get().prev());
        findViewById(R.id.player_next).setOnClickListener(v -> PlayerManager.get().next());
        modeBtn.setOnClickListener(v -> {
            PlayerManager.get().cyclePlayMode();
            updateModeIcon();
            syncDiscToCurrentOrder();
        });
        findViewById(R.id.player_queue).setOnClickListener(v -> showPlaylistDialog());
        findViewById(R.id.player_more).setOnClickListener(v -> showMoreSheet());
        infoLike.setOnClickListener(v -> {
            Song s = PlayerManager.get().getCurrent();
            if (s == null) return;
            LibraryStore.get(this).toggleFavorite(s);
            updateLikeIcon();
            Toast.makeText(this, LibraryStore.get(this).isFavorite(s) ? "已喜欢" : "已取消喜欢", Toast.LENGTH_SHORT).show();
        });
        infoComment.setOnClickListener(v -> Toast.makeText(this, getString(R.string.comment) + "功能开发中", Toast.LENGTH_SHORT).show());
        transToggle.setOnClickListener(v -> {
            lyricAdapter.setShowTranslation(!lyricAdapter.isShowTranslation());
            updateTransToggle();
        });
        lyricPlayBtn.setOnClickListener(v -> playCurrentLyric());
        qualityLabel.setOnClickListener(v -> showQualitySheet());
        sourceChip.setOnClickListener(v -> showSourceSheet());
        updateQualityLabel();

        toggleLyric.setOnClickListener(v -> togglePage());

        seekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) curTime.setText(TimeUtil.formatMs(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                userSeeking = false;
                PlayerManager.get().seekTo(seekBar.getProgress());
            }
        });

        PlayerManager.get().addListener(this);
        refresh();
        updatePageInfo();
        loadLyric();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        LxSourceDialog.onActivityResult(this, requestCode, resultCode, data);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        PlayerManager.get().removeListener(this);
        autoScrollHandler.removeCallbacks(autoScrollRunnable);
        if (rotation != null) rotation.cancel();
    }

    // ---------------- 页面切换 ----------------
    private void showLyric() {
        if (onLyricPage) return;
        onLyricPage = true;
        updatePageInfo();
        toggleLyric.setText("封面");
        lyricPage.setAlpha(0f);
        lyricPage.setVisibility(View.VISIBLE);
        coverPage.animate().alpha(0f).setDuration(220).withEndAction(() -> coverPage.setVisibility(View.GONE)).start();
        lyricPage.animate().alpha(1f).setDuration(220).start();

        // 当页面展示出来、有了真实宽高时，立即进行定位
        lyricList.post(() -> {
            // 再次确保 Padding 正确（防止横竖屏切换等导致高度变化）
            int height = lyricList.getHeight();
            if (height > 0 && lyricList.getPaddingTop() != height / 2) {
                lyricList.setPadding(0, height / 2, 0, height / 2);
                lyricList.setClipToPadding(false);
            }
            updateLyricAlpha();
            int targetIdx = currentLyricIndex;
            if (targetIdx < 0 || targetIdx >= lyrics.size()) {
                // 如果进度还没回调，找第一句有文字的歌
                for (int i = 0; i < lyrics.size(); i++) {
                    if (!lyrics.get(i).text.isEmpty() && lyrics.get(i).time >= 0) {
                        targetIdx = i;
                        break;
                    }
                }
            }
            if (targetIdx >= 0 && targetIdx < lyrics.size()) {
                lastScrollTargetIndex = targetIdx;
                centerLyric(targetIdx);
            }
        });
    }

    private void showCover() {
        if (!onLyricPage) return;
        onLyricPage = false;
        updatePageInfo();
        userDragging = false;
        setLyricToolsVisible(false);
        autoScrollHandler.removeCallbacks(autoScrollRunnable);
        toggleLyric.setText(R.string.lyrics);
        coverPage.setAlpha(0f);
        coverPage.setVisibility(View.VISIBLE);
        lyricPage.animate().alpha(0f).setDuration(220).withEndAction(() -> lyricPage.setVisibility(View.GONE)).start();
        coverPage.animate().alpha(1f).setDuration(220).start();
    }

    private void togglePage() {
        if (onLyricPage) showCover();
        else showLyric();
    }

    private void updatePageInfo() {
        if (onLyricPage) {
            topInfo.setVisibility(View.VISIBLE);
            infoTitle.setVisibility(View.GONE);
            infoSinger.setVisibility(View.GONE);
        } else {
            topInfo.setVisibility(View.GONE);
            infoTitle.setVisibility(View.VISIBLE);
            infoSinger.setVisibility(View.VISIBLE);
        }
        updateTransToggle();
    }

    private void updateTransToggle() {
        if (transToggle == null) return;
        boolean show = lyricAdapter.isShowTranslation();
        transToggle.setTextColor(getColor(show ? R.color.white : R.color.text_hint));
        boolean hasTrans = lyricAdapter.hasAnyTranslation();
        transToggle.setVisibility(onLyricPage && hasTrans ? View.VISIBLE : View.GONE);
    }

    // ---------------- 刷新 UI ----------------
    private void refresh() {

        Song s = PlayerManager.get().getCurrent();
        if (s == null) {
            finish();
            return;
        }
        title.setText(s.name);
        singer.setText(s.singer);
        infoTitle.setText(s.name);
        infoSinger.setText(s.singer);
        updateLikeIcon();
        sourceChip.setText("音源 · " + sourceName(s.playbackSource()) + " ▾");
        if (discAdapter != null) {
            syncDiscSongsIfNeeded();
        }
        updatePlayIcon(PlayerManager.get().isPlaying());
        updateModeIcon();
        updateProgress(PlayerManager.get().getPosition(), PlayerManager.get().getDuration());
        updateRotation(PlayerManager.get().isPlaying());
        updateStylus(PlayerManager.get().isPlaying());
        applyCoverColor();
    }

    private void applyCoverColor() {
        Song s = PlayerManager.get().getCurrent();
        if (s == null) return;
        if (s.pic == null || s.pic.isEmpty()) {
            animateBackgroundColor(getColor(R.color.bg_player_status));
            return;
        }
        final String pic = s.pic;
        TaskRunner.run(() -> {
            Bitmap bmp = ImageLoader.loadBitmap(pic);
            if (bmp == null) return;
            int color = ColorUtil.averageColor(bmp);

            // 限制背景亮度，不能太白
            int r = Color.red(color);
            int g = Color.green(color);
            int b = Color.blue(color);
            double luminance = 0.299 * r + 0.587 * g + 0.114 * b;
            if (luminance > 150) {
                double ratio = 150.0 / luminance;
                r = (int) (r * ratio);
                g = (int) (g * ratio);
                b = (int) (b * ratio);
                color = Color.rgb(r, g, b);
            }

            final int finalColor = color;
            TaskRunner.runOnMain(() -> {
                Song cur = PlayerManager.get().getCurrent();
                if (cur != null && pic.equals(cur.pic)) {
                    animateBackgroundColor(finalColor);
                }
            });
        });
    }

    private void animateBackgroundColor(int toColor) {
        if (currentBgColor == toColor) {
            root.setBackgroundColor(toColor);
            getWindow().setStatusBarColor(toColor);
            return;
        }
        ValueAnimator anim = ValueAnimator.ofObject(new ArgbEvaluator(), currentBgColor, toColor);
        anim.setDuration(500);
        anim.addUpdateListener(a -> {
            int c = (Integer) a.getAnimatedValue();
            root.setBackgroundColor(c);
            getWindow().setStatusBarColor(c);
        });
        anim.start();
        currentBgColor = toColor;
    }

    private String sourceName(String source) {
        if (com.tieyazida.claudemusic.api.LxSourceManager.isScriptSource(source)) {
            return "自定义音源";
        }
        switch (source == null ? "" : source) {
            case "wy": return "网易云音乐";
            case "tx": return "QQ音乐";
            case "kw": return "酷我音乐";
            case "kg": return "酷狗音乐";
            case "mg": return "咪咕音乐";
            case "qsvip": return "汽水VIP";
            case "local": return "本地音乐";
            default: return "聚合音源";
        }
    }

    /** 点击底部的「音源」标签，弹出手动选择播放音源的面板。 */
    private void showSourceSheet() {
        Song s = PlayerManager.get().getCurrent();
        if (s == null) return;

        BottomSheetDialog dialog = new BottomSheetDialog(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(20), dp(16), dp(16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);

        TextView title = new TextView(this);
        title.setText("选择音源");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        container.addView(title);

        TextView hint = new TextView(this);
        hint.setText("当前播放：" + sourceName(s.playbackSource()));
        hint.setTextColor(getColor(R.color.text_secondary));
        hint.setTextSize(13);
        hint.setPadding(0, dp(4), 0, dp(6));
        container.addView(hint);

        String manual = s.manualSource == null ? "" : s.manualSource;
        container.addView(sheetRow((manual.isEmpty() ? "✓ " : "") + "自动（多源兜底，失效切歌）", v -> {
            dialog.dismiss();
            switchPlaybackSource("");
        }));
        for (String src : new String[]{"wy", "tx", "kg", "kw"}) {
            container.addView(sheetRow((src.equals(manual) ? "✓ " : "") + sourceName(src), v -> {
                dialog.dismiss();
                switchPlaybackSource(src);
            }));
        }
        com.tieyazida.claudemusic.api.LxSourceManager lxManager = com.tieyazida.claudemusic.api.LxSourceManager.get(this);
        for (JSONObject meta : lxManager.getScripts()) {
            if (!meta.optBoolean("enabled", true)) continue;
            String lxSource = com.tieyazida.claudemusic.api.LxSourceManager.scriptSourceId(meta.optString("id"));
            String lxName = meta.optString("name", "自定义音源");
            container.addView(sheetRow((lxSource.equals(manual) ? "✓ " : "") + "自定义音源 · " + lxName, v -> {
                dialog.dismiss();
                switchPlaybackSource(lxSource);
            }));
        }

        TextView globalTitle = new TextView(this);
        globalTitle.setText("全局音源（所有歌曲优先使用）");
        globalTitle.setTextColor(Color.WHITE);
        globalTitle.setTextSize(15);
        globalTitle.setTypeface(null, Typeface.BOLD);
        globalTitle.setPadding(0, dp(18), 0, dp(4));
        container.addView(globalTitle);

        String global = PlayerManager.get().getGlobalSource();
        container.addView(sheetRow((global.isEmpty() ? "✓ " : "") + "无（按歌曲原音源）", v -> {
            dialog.dismiss();
            switchGlobalSource("");
        }));
        for (String src : new String[]{"wy", "tx", "kg", "kw"}) {
            container.addView(sheetRow((src.equals(global) ? "✓ " : "") + sourceName(src), v -> {
                dialog.dismiss();
                switchGlobalSource(src);
            }));
        }
        for (JSONObject meta : lxManager.getScripts()) {
            if (!meta.optBoolean("enabled", true)) continue;
            String lxSource = com.tieyazida.claudemusic.api.LxSourceManager.scriptSourceId(meta.optString("id"));
            String lxName = meta.optString("name", "自定义音源");
            container.addView(sheetRow((lxSource.equals(global) ? "✓ " : "") + "自定义音源 · " + lxName, v -> {
                dialog.dismiss();
                switchGlobalSource(lxSource);
            }));
        }
        showSheet(dialog, container);
    }

    private void switchGlobalSource(String source) {
        PlayerManager.get().setGlobalSource(source);
        Toast.makeText(this, source.isEmpty() ? "已关闭全局音源" : "全局音源 · " + sourceName(source),
                Toast.LENGTH_SHORT).show();
    }

    /** 把当前歌曲切到指定音源（空串表示自动：同曲按 酷狗→酷我→网易云 兜底，全失效切下一首）。
     *  手动指定音源时优先该音源，失败后按播放页顺序回退其它音源，全部失效则尝试一次自动默认音源。 */
    private void switchPlaybackSource(String source) {
        Song s = PlayerManager.get().getCurrent();
        if (s == null) return;
        // 同一个音源再次点击也要重新尝试，尤其是上次失败的手动音源
        PlayerManager.get().switchSource(source);
        Toast.makeText(this, source.isEmpty() ? "已切换为自动音源" : "正在切换音源 · " + sourceName(source),
                Toast.LENGTH_SHORT).show();
    }

    private void updatePlayIcon(boolean playing) {
        playBtn.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    private void updateStylus(boolean playing) {
        if (stylus == null) return;
        stylus.animate().rotation(playing ? 0f : -30f).setDuration(300).start();
    }

    private void updateLikeIcon() {
        Song s = PlayerManager.get().getCurrent();
        boolean fav = LibraryStore.get(this).isFavorite(s);
        infoLike.setImageResource(fav ? R.drawable.ic_heart : R.drawable.ic_heart_outline);
        infoLike.setImageTintList(ColorStateList.valueOf(fav ? getColor(R.color.netease_red) : getColor(R.color.white)));
    }

    private void changeQuality(String q) {
        PlayerManager.get().setQuality(q);
        LibraryStore.get(this).saveQuality(q);
        updateQualityLabel();
    }

    private void updateQualityLabel() {
        qualityLabel.setText(qualityName(PlayerManager.get().getQuality()));
    }

    private String qualityName(String q) {
        switch (q == null ? "" : q) {
            case "128k": return "标准";
            case "192k": return "较高";
            case "320k": return "极高";
            case "flac": return "无损";
            default: return "极高";
        }
    }

    private void showQualitySheet() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(20), dp(16), dp(16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);

        TextView title = new TextView(this);
        title.setText("选择音质");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        container.addView(title);

        for (String q : new String[]{"128k", "192k", "320k", "flac"}) {
            container.addView(sheetRow(qualityName(q), v -> {
                changeQuality(q);
                dialog.dismiss();
            }));
        }
        showSheet(dialog, container);
    }

    /** 播放器右上角「更多」：与歌单列表里的歌曲菜单保持一致。 */
    private void showMoreSheet() {
        Song s = PlayerManager.get().getCurrent();
        if (s == null) return;
        SongMenuSheet.show(this, s);
    }

    private TextView sheetRow(String text, View.OnClickListener listener) {
        TextView row = new TextView(this);
        row.setText(text);
        row.setTextColor(Color.WHITE);
        row.setTextSize(15);
        row.setPadding(0, dp(14), 0, dp(14));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        row.setOnClickListener(listener);
        return row;
    }

    private void showSheet(BottomSheetDialog dialog, View content) {
        dialog.setContentView(content);
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) bottomSheet.setBackgroundColor(Color.TRANSPARENT);
        });
        dialog.show();
    }

    private void updateModeIcon() {
        int mode = PlayerManager.get().getPlayMode();
        if (mode == PlayerManager.MODE_SINGLE_LOOP) modeBtn.setImageResource(R.drawable.ic_repeat_one);
        else if (mode == PlayerManager.MODE_SHUFFLE) modeBtn.setImageResource(R.drawable.ic_shuffle);
        else modeBtn.setImageResource(R.drawable.ic_repeat);
    }

    private void updateProgress(int pos, int dur) {
        if (dur <= 0) {
            seekbar.setMax(100);
            seekbar.setProgress(0);
            curTime.setText("00:00");
            totalTime.setText("00:00");
        } else {
            seekbar.setMax(dur);
            seekbar.setProgress(Math.min(pos, dur));
            curTime.setText(TimeUtil.formatMs(pos));
            totalTime.setText(TimeUtil.formatMs(dur));
        }
    }

    private void updateRotation(boolean playing) {
        if (rotation == null) return;
        if (playing) {
            if (!rotation.isStarted()) rotation.start();
            else if (rotation.isPaused()) rotation.resume();
        } else {
            if (rotation.isStarted() && !rotation.isPaused()) rotation.pause();
        }
    }

    private void resetRotation() {
        if (rotation != null) rotation.cancel();
        rotation = null;
        View discView = findDiscVinyl(currentPosition);
        if (discView == null) return;
        discView.setRotation(0f);
        rotation = ObjectAnimator.ofFloat(discView, "rotation", 0f, 360f);
        rotation.setDuration(20000);
        rotation.setRepeatCount(ValueAnimator.INFINITE);
        rotation.setInterpolator(new LinearInterpolator());
        updateRotation(PlayerManager.get().isPlaying());
    }

    private View findDiscVinyl(int index) {
        RecyclerView.ViewHolder vh = discPager.findViewHolderForAdapterPosition(index);
        return vh != null ? vh.itemView : null;
    }

    private void onPagerIdle() {
        int centered = getCenteredPage();
        if (centered < 0) return;
        int n = discAdapter.getSongCount();
        if (n == 0) return;
        if (!discDragging) {
            // 程序触发的滚动（切歌、刷新顺序）不要反向当成用户拖动
            return;
        }
        discDragging = false;
        // 光碟排列的就是播放顺序（随机模式下即隐藏循环队列），
        // 所以拖过几格就按队列前进/后退几首。
        int delta = centered - currentPosition;
        if (delta != 0) {
            fromPagerSwipe = true;
            PlayerManager.get().skip(delta);
            fromPagerSwipe = false;
        }
        currentPosition = centered;
        updateDiscAlpha();
        resetRotation();
        updateStylus(PlayerManager.get().isPlaying());
    }

    private int getCenteredPage() {
        if (pagerSnap == null || discLayoutManager == null) return -1;
        View snap = pagerSnap.findSnapView(discLayoutManager);
        return snap == null ? -1 : discLayoutManager.getPosition(snap);
    }

    private void updateDiscAlpha() {
        if (discPager == null) return;
        int centerX = discPager.getWidth() / 2;
        if (centerX <= 0) return;
        for (int i = 0; i < discPager.getChildCount(); i++) {
            View child = discPager.getChildAt(i);
            int w = child.getWidth();
            if (w <= 0) continue;
            int childCenter = (child.getLeft() + child.getRight()) / 2;
            float dist = Math.abs(childCenter - centerX);
            float alpha = 1f - Math.min(1f, dist / (float) w);
            child.setAlpha(alpha);
        }
    }

    // ---------------- 歌词 ----------------
    private void loadLyric() {
        final Song song = PlayerManager.get().getCurrent();
        if (song == null) return;
        TaskRunner.run(() -> {
            try {
                String lrc = MusicSourceEngine.getLyric(song);
                List<LyricLine> parsed = LyricParser.parse(lrc);
                TaskRunner.runOnMain(() -> {
                    currentLyricIndex = -1;
                    lastScrollTargetIndex = -1;
                    lastHighlightedPosition = -1;
                    userDragging = false;
                    autoScrollHandler.removeCallbacks(autoScrollRunnable);

                    if (parsed.isEmpty()) {
                        lyrics = parsed;
                        lyricAdapter.setLines(parsed);
                        updateTransToggle();
                        lastLyricTime = -1;
                        if (noLyric != null) noLyric.setVisibility(View.VISIBLE);
                        return;
                    }
                    // 因为 RecyclerView 现在有了 Padding，不需要再手动加上下填充物了
                    lyrics = parsed;
                    lyricAdapter.setLines(parsed);
                    updateTransToggle();
                    if (noLyric != null) noLyric.setVisibility(View.GONE);

                    lyricList.post(() -> {
                        // 主动获取当前进度，如果在暂停状态进入，也能立刻找到对应行
                        int currentPos = PlayerManager.get().getPosition();
                        int idx = -1;
                        for (int i = 0; i < lyrics.size(); i++) {
                            if (lyrics.get(i).time <= currentPos) idx = i;
                            else break;
                        }
                        if (idx < 0) {
                            // 找第一句真正有文字的歌词
                            for (int i = 0; i < lyrics.size(); i++) {
                                if (!lyrics.get(i).text.isEmpty() && lyrics.get(i).time >= 0) {
                                    idx = i;
                                    break;
                                }
                            }
                        }
                        if (idx >= 0 && idx < lyrics.size()) {
                            currentLyricIndex = idx;
                            lastLyricTime = lyrics.get(idx).time;
                            lyricAdapter.setCurrentTime(lastLyricTime);
                            updateLyricAlpha();
                            lastScrollTargetIndex = idx;
                            centerLyric(idx);
                        }
                    });
                });
            } catch (Exception ignored) {}
        });
    }

    private void updateLyric(int pos) {
        if (lyrics.isEmpty()) return;
        int idx = -1;
        for (int i = 0; i < lyrics.size(); i++) {
            if (lyrics.get(i).time <= pos) idx = i;
            else break;
        }
        if (idx < 0) return;

        long curTime = lyrics.get(idx).time;
        if (curTime != lastLyricTime) {
            lastLyricTime = curTime;
            currentLyricIndex = idx;
            lyricAdapter.setCurrentTime(curTime);
            if (onLyricPage && !userDragging) {
                updateLyricAlpha();
            }
        }

        if (onLyricPage && !userDragging) {
            int targetScrollIdx = idx;
            if (idx + 1 < lyrics.size()) {
                long nextTime = lyrics.get(idx + 1).time;
                // 提前 500ms 开始滚动
                if (nextTime != Long.MAX_VALUE && nextTime - pos <= 500) {
                    targetScrollIdx = idx + 1;
                }
            }
            if (targetScrollIdx != lastScrollTargetIndex) {
                lastScrollTargetIndex = targetScrollIdx;
                smoothCenterLyric(targetScrollIdx);
            }
        }
    }

    private void setLyricToolsVisible(boolean visible) {
        int v = visible ? View.VISIBLE : View.GONE;
        if (centerLine != null) centerLine.setVisibility(v);
        if (lyricPlayBtn != null) lyricPlayBtn.setVisibility(v);
        if (lyricTimeView != null) lyricTimeView.setVisibility(v);
    }

    private void playCurrentLyric() {
        int idx = lyricAtCenter();
        if (idx < 0 || idx >= lyrics.size()) return;
        LyricLine line = lyrics.get(idx);
        if (line.text == null || line.text.isEmpty() || line.time < 0) return;

        userDragging = false;
        lastScrollTargetIndex = -1;
        autoScrollHandler.removeCallbacks(autoScrollRunnable);
        setLyricToolsVisible(false);
        PlayerManager.get().seekTo((int) line.time);
        PlayerManager.get().play();
    }

    private int lyricAtCenter() {
        LinearLayoutManager lm = (LinearLayoutManager) lyricList.getLayoutManager();
        if (lm == null || lyricList.getHeight() <= 0) return currentLyricIndex;
        int centerY = lyricList.getHeight() / 2;
        int best = -1;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < lyricList.getChildCount(); i++) {
            View child = lyricList.getChildAt(i);
            int childCenter = (child.getTop() + child.getBottom()) / 2;
            int dist = Math.abs(childCenter - centerY);
            if (dist < bestDist) {
                bestDist = dist;
                best = lyricList.getChildAdapterPosition(child);
            }
        }
        return best;
    }

    private void centerLyric(int idx) {
        LinearLayoutManager lm = (LinearLayoutManager) lyricList.getLayoutManager();
        if (lm == null || idx < 0 || idx >= lyrics.size()) return;

        boolean pair = idx > 0 && lyrics.get(idx - 1).time == lyrics.get(idx).time;
        int firstIdx = pair ? idx - 1 : idx;

        // 因为 lyricList 已经设置了上下半屏的 padding，
        // scrollToPosition 会自动考虑 padding，把目标行完美放在正中间。
        lm.scrollToPosition(firstIdx);
    }

    private void smoothCenterLyric(int idx) {
        LinearLayoutManager lm = (LinearLayoutManager) lyricList.getLayoutManager();
        if (lm == null || idx < 0 || lyricList.getHeight() <= 0) return;
        boolean pair = idx > 0 && lyrics.get(idx - 1).time == lyrics.get(idx).time;
        int firstIdx = pair ? idx - 1 : idx;

        RecyclerView.SmoothScroller scroller = new LinearSmoothScroller(this) {
            @Override
            protected float calculateSpeedPerPixel(DisplayMetrics displayMetrics) {
                return 25f / displayMetrics.densityDpi;
            }

            @Override
            protected int calculateTimeForScrolling(int dx) {
                int time = super.calculateTimeForScrolling(dx);
                if (dx < 500) return Math.max(time, 400);
                return Math.min(time, 800);
            }

            @Override
            public int calculateDtToFit(int viewStart, int viewEnd, int boxStart, int boxEnd, int snapPreference) {
                return (boxStart + boxEnd) / 2 - (viewStart + viewEnd) / 2;
            }
        };
        scroller.setTargetPosition(firstIdx);
        lm.startSmoothScroll(scroller);
    }

    private void updateLyricAlpha() {
        int centerY = lyricList.getHeight() / 2;
        if (centerY <= 0) return;

        int focusPos = userDragging ? lyricAtCenter() : -1;
        if (lyricTimeView != null) {
            if (userDragging && focusPos >= 0 && focusPos < lyrics.size()) {
                long t = lyrics.get(focusPos).time;
                lyricTimeView.setText(t >= 0 ? TimeUtil.formatMs(t) : "");
            } else {
                lyricTimeView.setText("");
            }
        }

        View activeView = null;

        for (int i = 0; i < lyricList.getChildCount(); i++) {
            View child = lyricList.getChildAt(i);
            int pos = lyricList.getChildAdapterPosition(child);
            if (pos < 0 || pos >= lyrics.size()) continue;

            boolean isActive = lyrics.get(pos).time == lastLyricTime;
            if (isActive) activeView = child;

            if (isActive) {
                child.setAlpha(1f);
            } else {
                int childCenter = (child.getTop() + child.getBottom()) / 2;
                float dist = Math.abs(childCenter - centerY) / (float) centerY;
                float alpha = dist < 0.5f ? 1f : 1f - (dist - 0.5f) * 2f;
                child.setAlpha(Math.max(0f, Math.min(1f, alpha)));
            }

            TextView tv = child.findViewById(R.id.lyric_text);
            TextView transTv = child.findViewById(R.id.lyric_trans);

            if (tv != null) {
                int color = lyricAdapter.getColorFor(pos, pos == focusPos);
                if (tv.getCurrentTextColor() != color) {
                    tv.setTextColor(color);
                }
            }

            if (transTv != null) {
                int transColor = isActive ? 0xCCFFFFFF : 0x66FFFFFF;
                if (pos == focusPos && !isActive) transColor = 0x99FFFFFF;
                if (transTv.getCurrentTextColor() != transColor) transTv.setTextColor(transColor);
            }
        }

        if (activeView != null) {
            int pos = lyricList.getChildAdapterPosition(activeView);
            if (pos != lastHighlightedPosition) {
                if (lastHighlightedPosition != -1) {
                    RecyclerView.ViewHolder lastVh = lyricList.findViewHolderForAdapterPosition(lastHighlightedPosition);
                    if (lastVh != null) lastVh.itemView.animate().scaleX(1f).scaleY(1f).setDuration(250).start();
                }
                activeView.animate().scaleX(1.15f).scaleY(1.15f).setDuration(250).start();
                lastHighlightedPosition = pos;
            }
        }
    }

    private int dp(int v) {
        return (int) (getResources().getDisplayMetrics().density * v);
    }

    private void showPlaylistDialog() {
        PlaylistSheet.show(this);
    }

    // ---------------- 播放器回调 ----------------
    @Override
    public void onSongChanged(Song song) {
        PlayerManager pm = PlayerManager.get();
        refresh();
        loadLyric();
        int n = discAdapter == null ? 0 : discAdapter.getSongCount();
        int orderIndex = pm.getPlaybackOrderIndex();
        if (!fromPagerSwipe && n > 0 && discPager != null) {
            // 播放顺序中的最短位移；随机队列循环到新的一轮时正好是 +1
            int delta = orderIndex - lastOrderIndex;
            delta = ((delta % n) + n) % n;
            if (delta > n / 2) delta -= n;
            if (delta != 0) {
                discDragging = false;
                currentPosition += delta;
                discPager.smoothScrollToPosition(currentPosition);
            }
        }
        lastOrderIndex = orderIndex;
        lastOrderVersion = pm.getOrderVersion();
        discPager.post(this::resetRotation);
    }

    @Override
    public void onPlaylistChanged() {
        syncDiscToCurrentOrder();
    }

    /** 播放顺序（含随机队列）发生变化时，刷新光碟列表。 */
    private void syncDiscSongsIfNeeded() {
        PlayerManager pm = PlayerManager.get();
        if (discAdapter == null || lastOrderVersion == pm.getOrderVersion()) return;
        discAdapter.setSongs(pm.getPlaybackOrder());
        lastOrderVersion = pm.getOrderVersion();
    }

    /** 立即把光碟定位到当前歌曲，并刷新列表顺序。 */
    private void syncDiscToCurrentOrder() {
        if (discAdapter == null) return;
        PlayerManager pm = PlayerManager.get();
        syncDiscSongsIfNeeded();
        int n = discAdapter.getSongCount();
        int orderIndex = pm.getPlaybackOrderIndex();
        lastOrderIndex = orderIndex;
        if (n == 0 || discPager == null) return;
        long base = Math.round((currentPosition - orderIndex) / (double) n);
        long target = base * n + orderIndex;
        if (target < 0) target += n;
        if (target > Integer.MAX_VALUE - 1) target -= n;
        currentPosition = (int) target;
        discDragging = false;
        discPager.scrollToPosition(currentPosition);
        discPager.post(this::resetRotation);
    }

    @Override
    public void onPlayStateChanged(boolean playing) {
        updatePlayIcon(playing);
        if (rotation == null) resetRotation();
        else updateRotation(playing);
        updateStylus(playing);
    }

    @Override
    public void onProgress(int positionMs, int durationMs) {
        if (!userSeeking) updateProgress(positionMs, durationMs);
        updateLyric(positionMs);
    }

    @Override
    public void onError(String message) {
        Toast.makeText(this, message == null ? getString(R.string.load_failed) : message, Toast.LENGTH_SHORT).show();
    }
}