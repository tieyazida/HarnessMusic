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

    /** 多选数量变化回调：用于刷新「全选 / 已选 N 首」等界面状态。 */
    public interface OnSelectionChanged {
        void onSelectionChanged(int count);
    }

    /** 长按条目：进入「多选 + 排序」编辑态。 */
    public interface OnItemLongPress {
        void onLongPress();
    }

    /** 按住右侧把手开始拖动。 */
    public interface OnDragStart {
        void onDragStart(RecyclerView.ViewHolder holder);
    }

    private final List<Song> data = new ArrayList<>();
    private final OnSongAction action;
    private final LibraryStore store;
    private final int redColor;
    private final int hintColor;
    private final int primaryColor;
    private final int secondaryColor;
    private Song currentSong;
    private boolean coverLoadingEnabled = true;
    private boolean selectionMode = false;
    private boolean sortMode = false;
    private final Set<Integer> selected = new HashSet<>();
    private String menuMode;
    private String playlistName;
    private OnSelectionChanged selectionChanged;
    private OnItemLongPress longPress;
    private OnDragStart dragStart;

    public void setOnItemLongPress(OnItemLongPress listener) {
        this.longPress = listener;
    }

    public void setOnDragStart(OnDragStart listener) {
        this.dragStart = listener;
    }

    /** 是否处于「多选 / 排序」这类行内编辑态。 */
    public boolean isEditMode() {
        return selectionMode || sortMode;
    }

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
        this.secondaryColor = ContextCompat.getColor(context, R.color.text_secondary);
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

    public void setOnSelectionChanged(OnSelectionChanged listener) {
        this.selectionChanged = listener;
    }

    public void setSelectionMode(boolean mode) {
        if (selectionMode == mode) {
            return;
        }
        selectionMode = mode;
        selected.clear();
        notifyDataSetChanged();
        if (selectionChanged != null) {
            selectionChanged.onSelectionChanged(0);
        }
    }

    /** 编辑态：勾选框与拖拽把手同时出现，多选和排序一起用。 */
    public void setEditMode(boolean mode) {
        if (selectionMode == mode && sortMode == mode) {
            return;
        }
        selectionMode = mode;
        sortMode = mode;
        selected.clear();
        notifyDataSetChanged();
        if (selectionChanged != null) {
            selectionChanged.onSelectionChanged(0);
        }
    }

    public boolean isSelectionMode() {
        return selectionMode;
    }

    /** 排序模式：显示右侧拖拽把手，隐藏行内的喜欢/下一首/更多按钮。 */
    public void setSortMode(boolean mode) {
        if (sortMode == mode) {
            return;
        }
        sortMode = mode;
        if (mode) {
            selected.clear();
        }
        notifyDataSetChanged();
    }

    public boolean isSortMode() {
        return sortMode;
    }

    public Set<Integer> getSelected() {
        return selected;
    }

    public int getSelectedCount() {
        return selected.size();
    }

    public List<Song> getSelectedSongs() {
        List<Song> out = new ArrayList<>();
        for (int index : selected) {
            if (index >= 0 && index < data.size()) {
                out.add(data.get(index));
            }
        }
        return out;
    }

    public void selectAll() {
        selected.clear();
        for (int i = 0; i < data.size(); i++) {
            selected.add(i);
        }
        notifyDataSetChanged();
        if (selectionChanged != null) {
            selectionChanged.onSelectionChanged(selected.size());
        }
    }

    public void clearSelection() {
        if (selected.isEmpty()) {
            return;
        }
        selected.clear();
        notifyDataSetChanged();
        if (selectionChanged != null) {
            selectionChanged.onSelectionChanged(0);
        }
    }

    public void toggleSelection(int position) {
        if (selected.contains(position)) {
            selected.remove(position);
        } else {
            selected.add(position);
        }
        notifyItemChanged(position);
        if (selectionChanged != null) {
            selectionChanged.onSelectionChanged(selected.size());
        }
    }

    /** 拖动排序：就地交换数据并通知两条目，避免整表重绑造成封面闪烁。 */
    public void moveItem(int from, int to) {
        if (from < 0 || to < 0 || from >= data.size() || to >= data.size() || from == to) {
            return;
        }
        Song moved = data.remove(from);
        data.add(to, moved);
        notifyItemMoved(from, to);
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
            } else if (sortMode) {
                // 排序态下点按不触发播放，避免拖动时误触。
            } else if (action != null) {
                action.onPlay(data, pos);
            }
        });
        holder.itemView.setOnLongClickListener(x -> {
            if (selectionMode || sortMode) {
                return false;
            }
            if (longPress != null) {
                longPress.onLongPress();
                return true;
            }
            return false;
        });
        // 按住把手立刻开始拖动。这里必须返回 false：让 RecyclerView 自己处理 ACTION_DOWN，
        // 它才会记录初始触摸坐标，否则 ItemTouchHelper 以 (0,0) 为起点，条目会瞬间飞出屏幕。
        holder.drag.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN && dragStart != null) {
                dragStart.onDragStart(holder);
            }
            return false;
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
        holder.menuLines.setOnClickListener(x -> {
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

        // 多选勾选框：空心圆描边 / 选中时换成蓝底白勾
        int checkState = selectionMode ? (selectedNow ? 1 : 0) : -1;
        if (holder.checkState != checkState) {
            holder.checkState = checkState;
            holder.check.setVisibility(checkState < 0 ? View.GONE : View.VISIBLE);
            holder.checkIcon.setBackgroundResource(selectedNow
                    ? R.drawable.ic_check_circle_blue : R.drawable.bg_check_circle);
            holder.checkIcon.setImageDrawable(null);
        }
        // 选中行在 VIP 标签前多一个小蓝勾
        int markVis = selectedNow ? View.VISIBLE : View.GONE;
        if (holder.checkedMark.getVisibility() != markVis) {
            holder.checkedMark.setVisibility(markVis);
        }

        // 行内操作区：多选态换成三横线菜单，排序态全部隐藏
        int actionState = sortMode ? 0 : (selectionMode ? 2 : 1);
        if (holder.actionState != actionState) {
            holder.actionState = actionState;
            int normalVis = actionState == 1 ? View.VISIBLE : View.GONE;
            holder.fav.setVisibility(normalVis);
            holder.playNext.setVisibility(normalVis);
            holder.more.setVisibility(normalVis);
            holder.menuLines.setVisibility(actionState == 2 ? View.VISIBLE : View.GONE);
        }
        int dragVis = isEditMode() ? View.VISIBLE : View.GONE;
        if (holder.drag.getVisibility() != dragVis) {
            holder.drag.setVisibility(dragVis);
        }

        holder.name.setText(song.name);
        int nameColor = sameSong(song, currentSong) ? redColor : primaryColor;
        if (holder.name.getCurrentTextColor() != nameColor) {
            holder.name.setTextColor(nameColor);
        }
        int vipVis = song.vip ? View.VISIBLE : View.GONE;
        if (holder.vip.getVisibility() != vipVis) {
            holder.vip.setVisibility(vipVis);
        }
        // 音质标签：无损 -> SQ，320k -> HQ，其余不显示。
        String ext = song.ext == null ? "" : song.ext.toLowerCase(java.util.Locale.ROOT);
        String qualityText;
        if (ext.contains("flac") || ext.contains("sq") || ext.contains("ape")
                || ext.contains("wav") || ext.contains("dsd")) {
            qualityText = "SQ";
        } else if (ext.contains("320")) {
            qualityText = "HQ";
        } else {
            qualityText = "";
        }
        if (qualityText.isEmpty()) {
            if (holder.quality.getVisibility() != View.GONE) {
                holder.quality.setVisibility(View.GONE);
            }
        } else {
            if (!qualityText.equals(holder.qualityText)) {
                holder.qualityText = qualityText;
                holder.quality.setText(qualityText);
            }
            if (holder.quality.getVisibility() != View.VISIBLE) {
                holder.quality.setVisibility(View.VISIBLE);
            }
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
        final View check;
        final ImageView checkIcon;
        final com.google.android.material.imageview.ShapeableImageView cover;
        final TextView name;
        final TextView vip;
        final TextView quality;
        final TextView singer;
        final ImageView playNext;
        final ImageView fav;
        final ImageView more;
        final ImageView drag;
        final ImageView menuLines;
        final ImageView checkedMark;
        final TextView downloadMark;
        /** 勾选框状态：-1 隐藏，0 未选，1 已选。 */
        int checkState = -1;
        /** 行内操作区状态：0 隐藏，1 显示。 */
        int actionState = 1;
        boolean favBound;
        boolean favState;
        boolean downloadState;
        String qualityText = "";

        VH(@NonNull View itemView) {
            super(itemView);
            check = itemView.findViewById(R.id.song_check);
            checkIcon = itemView.findViewById(R.id.song_check_icon);
            cover = itemView.findViewById(R.id.song_cover);
            name = itemView.findViewById(R.id.song_name);
            vip = itemView.findViewById(R.id.song_vip);
            quality = itemView.findViewById(R.id.song_quality);
            singer = itemView.findViewById(R.id.song_singer);
            playNext = itemView.findViewById(R.id.song_play_next);
            fav = itemView.findViewById(R.id.song_fav);
            more = itemView.findViewById(R.id.song_more);
            drag = itemView.findViewById(R.id.song_drag);
            menuLines = itemView.findViewById(R.id.song_menu_lines);
            checkedMark = itemView.findViewById(R.id.song_checked_mark);
            downloadMark = itemView.findViewById(R.id.song_download_mark);
        }
    }
}
