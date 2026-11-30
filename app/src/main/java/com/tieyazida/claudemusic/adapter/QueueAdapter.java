package com.tieyazida.claudemusic.adapter;

import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;
import com.tieyazida.claudemusic.model.Song;

import java.util.List;

/**
 * 播放队列 / 历史列表适配器：白字歌名 + 灰字歌手，右侧删除与拖动排序按钮。
 */
public class QueueAdapter extends RecyclerView.Adapter<QueueAdapter.VH> {

    public interface OnSongAction {
        void onItemClick(int position);

        void onRemove(int position);

        void onStartDrag(VH holder);
    }

    private final List<Song> data;
    private final OnSongAction listener;
    private boolean showActions;
    private int currentIndex = -1;

    public QueueAdapter(List<Song> data, boolean showActions, OnSongAction listener) {
        this.data = data;
        this.showActions = showActions;
        this.listener = listener;
    }

    public void setShowActions(boolean show) {
        this.showActions = show;
        notifyDataSetChanged();
    }

    public void setCurrentIndex(int index) {
        this.currentIndex = index;
        notifyDataSetChanged();
    }

    public void move(int from, int to) {
        Song s = data.remove(from);
        data.add(to, s);
        notifyItemMoved(from, to);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_playlist_song, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Song s = data.get(position);
        holder.name.setText(s.name);
        holder.name.setTextColor(position == currentIndex ? 0xFFEC4141 : 0xFFFFFFFF);
        holder.singer.setText(s.singer);
        holder.remove.setVisibility(showActions ? View.VISIBLE : View.GONE);
        holder.drag.setVisibility(showActions ? View.VISIBLE : View.GONE);

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onItemClick(position);
            }
        });
        holder.remove.setOnClickListener(v -> {
            if (listener != null) {
                listener.onRemove(position);
            }
        });
        holder.drag.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && listener != null) {
                listener.onStartDrag(holder);
            }
            return false;
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    public static class VH extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView singer;
        final ImageView remove;
        final ImageView drag;

        VH(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.playlist_song_name);
            singer = itemView.findViewById(R.id.playlist_song_singer);
            remove = itemView.findViewById(R.id.playlist_remove);
            drag = itemView.findViewById(R.id.playlist_drag);
        }
    }
}
