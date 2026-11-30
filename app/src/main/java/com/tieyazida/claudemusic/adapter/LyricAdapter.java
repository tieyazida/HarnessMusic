package com.tieyazida.claudemusic.adapter;

import android.content.Context;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;
import com.tieyazida.claudemusic.model.LyricLine;

import java.util.ArrayList;
import java.util.List;

public class LyricAdapter extends RecyclerView.Adapter<LyricAdapter.VH> {

    public interface OnLyricClick {
        void onClick();
    }

    private final List<LyricLine> lines = new ArrayList<>();
    private final int activeColor;
    private final int normalColor;
    private final int focusedColor;
    private final OnLyricClick onClick;
    private final float density;
    private long currentTime = -1;
    private boolean showTranslation = true;

    public LyricAdapter(Context context, OnLyricClick onClick) {
        activeColor = Color.WHITE;   // 当前歌词全白
        normalColor = 0x80FFFFFF;    // 其它歌词半透明白
        focusedColor = 0xB3FFFFFF;   // 被中线指到的歌词：比灰亮一点
        this.onClick = onClick;
        this.density = context.getResources().getDisplayMetrics().density;
    }

    public void setLines(List<LyricLine> list) {
        lines.clear();
        if (list != null) {
            lines.addAll(list);
        }
        currentTime = -1;
        notifyDataSetChanged();
    }

    public void setCurrentTime(long time) {
        // 只是记录状态，不再触发 notifyItemChanged，避免卡顿
        currentTime = time;
    }

    public void setShowTranslation(boolean show) {
        if (show == showTranslation) {
            return;
        }
        showTranslation = show;
        notifyDataSetChanged();
    }

    public boolean isShowTranslation() {
        return showTranslation;
    }

    public boolean hasAnyTranslation() {
        for (LyricLine l : lines) {
            if (l.hasTranslation()) {
                return true;
            }
        }
        return false;
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_lyric, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        LyricLine line = lines.get(position);
        holder.itemView.setAlpha(1f);
        holder.itemView.setScaleX(1f);
        holder.itemView.setScaleY(1f);

        // 边距和字号固定，由 Activity 用动画去控制放大缩小
        int hPad = dp(24);
        holder.itemView.setPadding(hPad, dp(8), hPad, dp(8));

        holder.text.setText(line.text);
        holder.text.setTextColor(normalColor);
        holder.text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);

        if (line.hasTranslation() && showTranslation) {
            holder.trans.setVisibility(View.VISIBLE);
            holder.trans.setText(line.translation);
        } else {
            holder.trans.setVisibility(View.GONE);
            holder.trans.setText("");
        }

        holder.itemView.setOnClickListener(v -> {
            if (onClick != null) {
                onClick.onClick();
            }
        });
    }

    public int getColorFor(int position, boolean focused) {
        if (position < 0 || position >= lines.size()) {
            return normalColor;
        }
        if (lines.get(position).time == currentTime) {
            return activeColor;
        }
        return focused ? focusedColor : normalColor;
    }

    private int dp(int v) {
        return (int) (density * v);
    }

    @Override
    public int getItemCount() {
        return lines.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView text;
        final TextView trans;

        VH(@NonNull View itemView) {
            super(itemView);
            text = itemView.findViewById(R.id.lyric_text);
            trans = itemView.findViewById(R.id.lyric_trans);
        }
    }
}