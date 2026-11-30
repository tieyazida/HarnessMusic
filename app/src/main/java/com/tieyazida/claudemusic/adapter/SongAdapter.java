package com.tieyazida.claudemusic.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;
import com.tieyazida.claudemusic.SongMenuSheet;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.util.ImageLoader;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SongAdapter extends RecyclerView.Adapter<SongAdapter.VH> {

    public interface OnSongAction {
        void onPlay(List<Song> playlist, int position);

        void onFavoriteChanged(Song song, boolean nowFavorite);

        void onPlayNext(Song song);
    }

    private final List<Song> data = new ArrayList<>();
    private final OnSongAction action;
    private final LibraryStore store;
    private final int redColor;
    private final int hintColor;
    private final int primaryColor;
    private Song currentSong;
    private boolean coverLoadingEnabled = true;
    private boolean selectionMode = false;
    private final Set<Integer> selected = new HashSet<>();
    private String menuMode;
    private String playlistName;

    public void setMenuContext(String mode, String playlistName) {
        this.menuMode = mode;
        this.playlistName = playlistName;
    }

    public SongAdapter(Context context, OnSongAction action) {
        this.action = action;
        this.store = LibraryStore.get(context);
        this.redColor = ContextCompat.getColor(context, R.color.netease_red);
        this.hintColor = ContextCompat.getColor(context, R.color.text_hint);
        this.primaryColor = ContextCompat.getColor(context, R.color.text_primary);
    }

    /**
     * 拖动右侧滚动条时暂停封面加载，避免快速滑动时同步读盘/下载大量封面造成卡顿。
     * 松手后恢复并重新绑定当前可见条目。
     */
    public void setCoverLoadingEnabled(boolean enabled) {
        if (coverLoadingEnabled == enabled) {
            return;
        }
        coverLoadingEnabled = enabled;
        if (enabled) {
            notifyDataSetChanged();
        }
    }

    /** 标记当前正在播放的歌曲，便于「定位当前歌曲」后快速辨认。 */
    public void setCurrentSong(Song song) {
        if (sameSong(currentSong, song)) {
            return;
        }
        Song previous = currentSong;
        currentSong = song;
        // 只重绘新旧两行：整表刷新会让所有可见条目重新绑定封面，滑动时尤其浪费。
        int oldIndex = indexOf(previous);
        if (oldIndex >= 0) {
            notifyItemChanged(oldIndex);
        }
        int newIndex = indexOf(song);
        if (newIndex >= 0) {
            notifyItemChanged(newIndex);
        }
    }

    private int indexOf(Song song) {
        if (song == null) {
            return -1;
        }
        for (int i = 0; i < data.size(); i++) {
            if (sameSong(data.get(i), song)) {
                return i;
            }
        }
        return -1;
    }

    private boolean sameSong(Song a, Song b) {
        if (a == null || b == null) {
            return false;
        }
        if (!a.id.isEmpty() && !b.id.isEmpty()) {
            return a.id.equals(b.id) && a.source.equals(b.source);
        }
        return a.name.equals(b.name) && a.singer.equals(b.singer);
    }

    public void setData(List<Song> songs) {
        data.clear();
        if (songs != null) {
            data.addAll(songs);
        }
        notifyDataSetChanged();
    }

    public void addData(List<Song> songs) {
        if (songs == null || songs.isEmpty()) {
            return;
        }
        int start = data.size();
        data.addAll(songs);
        notifyItemRangeInserted(start, songs.size());
    }

    public List<Song> getData() {
        return data;
    }

    public void setSelectionMode(boolean mode) {
        if (selectionMode == mode) {
            return;
        }
        selectionMode = mode;
        selected.clear();
        notifyDataSetChanged();
    }

    public boolean isSelectionMode() {
        return selectionMode;
    }

    public Set<Integer> getSelected() {
        return selected;
    }

    public void toggleSelection(int position) {
        if (selected.contains(position)) {
            selected.remove(position);
        } else {
            selected.add(position);
        }
        notifyItemChanged(position);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_song, parent, false);
        final VH holder = new VH(v);
        // 点击监听只在创建条目时设置一次：滚动时绑定不再分配新的监听对象。
        holder.itemView.setOnClickListener(x -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos < 0 || pos >= data.size()) {
                return;
            }
            if (selectionMode) {
                toggleSelection(pos);
            } else if (action != null) {
                action.onPlay(data, pos);
            }
        });
        holder.fav.setOnClickListener(x -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos < 0 || pos >= data.size()) {
                return;
            }
            Song s = data.get(pos);
            store.toggleFavorite(s);
            boolean now = store.isFavorite(s);
            holder.favBound = true;
            holder.favState = now;
            holder.fav.setImageResource(now ? R.drawable.ic_heart : R.drawable.ic_heart_outline);
            holder.fav.setColorFilter(now ? redColor : hintColor);
            Toast.makeText(holder.itemView.getContext(), now ? "已喜欢" : "已取消喜欢",
                    Toast.LENGTH_SHORT).show();
            if (action != null) {
                action.onFavoriteChanged(s, now);
            }
        });
        holder.playNext.setOnClickListener(x -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos < 0 || pos >= data.size()) {
                return;
            }
            if (action != null) {
                action.onPlayNext(data.get(pos));
            }
        });
        holder.more.setOnClickListener(x -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos < 0 || pos >= data.size()) {
                return;
            }
            SongMenuSheet.show(holder.itemView.getContext(), data.get(pos), menuMode, playlistName);
        });
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Song song = data.get(position);
        boolean selectedNow = selectionMode && selected.contains(position);
        int indexState = selectionMode ? (selectedNow ? 1 : 0) : -1;
        if (holder.indexState != indexState) {
            holder.indexState = indexState;
            if (indexState < 0) {
                holder.index.setVisibility(View.GONE);
            } else {
                holder.index.setVisibility(View.VISIBLE);
                holder.index.setText(selectedNow ? "☑" : "☐");
                holder.index.setTextColor(selectedNow ? redColor : hintColor);
            }
        }
        holder.name.setText(song.name);
        int nameColor = sameSong(song, currentSong) ? redColor : primaryColor;
        if (holder.name.getCurrentTextColor() != nameColor) {
            holder.name.setTextColor(nameColor);
        }
        holder.singer.setText(song.singer);
        if (coverLoadingEnabled) {
            ImageLoader.load(holder.cover, song.pic, R.drawable.ic_music_note);
        } else {
            // 清空 tag，防止拖动前发出的异步封面请求回填到已复用的条目上。
            holder.cover.setTag(null);
            holder.cover.setImageResource(R.drawable.ic_music_note);
        }

        boolean fav = store.isFavorite(song);
        if (!holder.favBound || holder.favState != fav) {
            holder.favBound = true;
            holder.favState = fav;
            holder.fav.setImageResource(fav ? R.drawable.ic_heart : R.drawable.ic_heart_outline);
            holder.fav.setColorFilter(fav ? redColor : hintColor);
        }

        boolean downloaded = store.isDownloaded(song);
        if (holder.downloadState != downloaded) {
            holder.downloadState = downloaded;
            holder.downloadMark.setVisibility(downloaded ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView index;
        final com.google.android.material.imageview.ShapeableImageView cover;
        final TextView name;
        final TextView singer;
        final ImageView playNext;
        final ImageView fav;
        final ImageView more;
        final TextView downloadMark;
        /** 多选序号状态：-1 隐藏，0 未选，1 已选。 */
        int indexState = -1;
        boolean favBound;
        boolean favState;
        boolean downloadState;

        VH(@NonNull View itemView) {
            super(itemView);
            index = itemView.findViewById(R.id.song_index);
            // 列表默认不显示多选序号；先隐藏，避免复用条目时残留 24dp 空白。
            index.setVisibility(View.GONE);
            cover = itemView.findViewById(R.id.song_cover);
            name = itemView.findViewById(R.id.song_name);
            singer = itemView.findViewById(R.id.song_singer);
            playNext = itemView.findViewById(R.id.song_play_next);
            fav = itemView.findViewById(R.id.song_fav);
            more = itemView.findViewById(R.id.song_more);
            downloadMark = itemView.findViewById(R.id.song_download_mark);
        }
    }
}
