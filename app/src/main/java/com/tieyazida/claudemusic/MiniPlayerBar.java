package com.tieyazida.claudemusic;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.animation.LinearInterpolator;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.tieyazida.claudemusic.adapter.QueueAdapter;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.ImageLoader;

import java.util.ArrayList;
import java.util.List;

/**
 * 底部迷你播放条（悬浮圆角胶囊），支持左右滑动切歌。
 */
public class MiniPlayerBar extends LinearLayout implements PlayerManager.Listener {

    private ShapeableImageView cover;
    private ImageView vinyl;
    private FrameLayout disc;
    private TextView title;
    private TextView singer;
    private ImageView play;
    private ImageView queue;
    private CircularProgressIndicator progress;
    private ObjectAnimator rotation;

    private float downX = 0;
    private float downY = 0;

    public MiniPlayerBar(Context context) {
        this(context, null);
    }

    public MiniPlayerBar(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public MiniPlayerBar(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setOrientation(HORIZONTAL);
        setClipChildren(false);
        setClipToPadding(false);
        LayoutInflater.from(context).inflate(R.layout.view_mini_player, this, true);

        cover = findViewById(R.id.mini_cover);
        vinyl = findViewById(R.id.mini_vinyl);
        disc = findViewById(R.id.mini_disc);
        title = findViewById(R.id.mini_title);
        singer = findViewById(R.id.mini_singer);
        play = findViewById(R.id.mini_play);
        queue = findViewById(R.id.mini_queue);
        progress = findViewById(R.id.mini_progress);

        rotation = ObjectAnimator.ofFloat(disc, "rotation", 0f, 360f);
        rotation.setDuration(20000);
        rotation.setRepeatCount(ValueAnimator.INFINITE);
        rotation.setInterpolator(new LinearInterpolator());

        setOnClickListener(v -> {
            if (PlayerManager.get().hasSession()) {
                getContext().startActivity(new Intent(getContext(), PlayerActivity.class));
            }
        });
        play.setOnClickListener(v -> PlayerManager.get().toggle());
        queue.setOnClickListener(v -> showPlaylist());

        // 左右滑动切换歌曲
        setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    return false;
                case MotionEvent.ACTION_UP:
                    float dx = event.getX() - downX;
                    float dy = event.getY() - downY;
                    if (Math.abs(dx) > 120 && Math.abs(dx) > Math.abs(dy) * 2) {
                        if (dx < 0) {
                            PlayerManager.get().next();
                        } else {
                            PlayerManager.get().prev();
                        }
                        return true;
                    }
                    return false;
            }
            return false;
        });

        refresh();
    }

    private void showPlaylist() {
        PlaylistSheet.show(getContext());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        PlayerManager.get().addListener(this);
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        PlayerManager.get().removeListener(this);
        if (rotation != null) {
            rotation.cancel();
        }
    }

    private void refresh() {
        PlayerManager pm = PlayerManager.get();
        Song s = pm.getCurrent();
        if (s == null || !pm.hasSession()) {
            setVisibility(View.GONE);
            return;
        }
        setVisibility(View.VISIBLE);
        title.setText(s.name);
        singer.setText(s.singer);
        ImageLoader.load(cover, s.pic, 0);
        if (progress != null) {
            progress.setMax(100);
            progress.setProgressCompat(0, false);
        }
        updatePlayIcon(pm.isPlaying());
    }

    private void updatePlayIcon(boolean playing) {
        play.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    @Override
    public void onSongChanged(Song song) {
        resetRotation();
        refresh();
    }

    private void resetRotation() {
        if (rotation != null) {
            rotation.cancel();
        }
        disc.setRotation(0f);
        rotation = ObjectAnimator.ofFloat(disc, "rotation", 0f, 360f);
        rotation.setDuration(20000);
        rotation.setRepeatCount(ValueAnimator.INFINITE);
        rotation.setInterpolator(new LinearInterpolator());
        if (PlayerManager.get().isPlaying()) {
            rotation.start();
        }
    }

    @Override
    public void onPlayStateChanged(boolean playing) {
        updatePlayIcon(playing);
        if (rotation == null) {
            return;
        }
        if (playing) {
            if (!rotation.isStarted()) {
                rotation.start();
            } else if (rotation.isPaused()) {
                rotation.resume();
            }
        } else {
            if (rotation.isStarted() && !rotation.isPaused()) {
                rotation.pause();
            }
        }
    }

    @Override
    public void onProgress(int positionMs, int durationMs) {
        if (progress == null) {
            return;
        }
        if (durationMs > 0) {
            progress.setMax(durationMs);
            progress.setProgressCompat(positionMs, false);
        } else {
            progress.setProgressCompat(0, false);
        }
    }

    @Override
    public void onError(String message) {
    }
}
