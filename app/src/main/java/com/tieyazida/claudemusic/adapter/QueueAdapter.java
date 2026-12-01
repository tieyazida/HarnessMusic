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
 *
 * <p>点击与拖动监听只在 onCreateViewHolder 里挂一次。原来写在 onBindViewHolder 里，
 * 每次绑定都会重建监听器；而 setCurrentIndex / setShowActions 又会 notifyDataSetChanged，
 * 拖动过程中一刷新，ItemTouchHelper 持有的 ViewHolder 就失效，拖动随之中断。</p>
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
    /** 拖动进行中：禁止整表刷新，避免条目被重新绑定导致拖动中断。 */
    private boolean dragActive;
    /** 当前列表是否允许拖动排序（历史播放只读，不允许）。 */
    private boolean dragEnabled = true;

    public QueueAdapter(List<Song> data, boolean showActions, OnSongAction listener) {
        this.data = data;
        this.showActions = showActions;
        this.listener = listener;
    }

    public void setShowActions(boolean show) {
        if (this.showActions == show) {
            return;
        }
        this.showActions = show;
        if (!dragActive) {
            notifyDataSetChanged();
        }
    }

    public void setCurrentIndex(int index) {
        if (this.currentIndex == index) {
            return;
        }
        this.currentIndex = index;
        if (!dragActive) {
            notifyDataSetChanged();
        }
    }

    public boolean isDragEnabled() {
        return dragEnabled;
    }

    public void setDragEnabled(boolean enabled) {
        this.dragEnabled = enabled;
    }

    /** 拖动开始时调用，屏蔽刷新；clearView 时传 false 并 refresh()。 */
    public void setDragActive(boolean active) {
        this.dragActive = active;
    }

    /** 强制整表刷新（切换页签、拖动结束等场景）。 */
    public void refresh() {
        if (!dragActive) {
            notifyDataSetChanged();
        }
    }

    public void move(int from, int to) {
        if (from < 0 || to < 0 || from >= data.size() || to >= data.size() || from == to) {
            return;
        }
        Song s = data.remove(from);
        data.add(to, s);
        notifyItemMoved(from, to);
    }

    public void removeAt(int position) {
        if (position < 0 || position >= data.size()) {
            return;
        }
        data.remove(position);
        notifyItemRemoved(position);
        if (position < data.size()) {
            notifyItemRangeChanged(position, data.size() - position);
        }
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_playlist_song, parent, false);
        final VH holder = new VH(v);
        holder.itemView.setOnClickListener(view -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && listener != null) {
                listener.onItemClick(pos);
            }
        });
        holder.remove.setOnClickListener(view -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && listener != null) {
                listener.onRemove(pos);
            }
        });
        holder.drag.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && listener != null) {
                // 必须延后一帧再 startDrag：这次 ACTION_DOWN 还没派发给 RecyclerView，
                // ItemTouchHelper 此时记录的按下坐标是上一轮的旧值（甚至是 0,0），
                // 立刻开始拖动会让条目瞬间飞出屏幕，看起来就像「拖不动」。
                view.post(() -> {
                    if (holder.getBindingAdapterPosition() != RecyclerView.NO_POSITION) {
                        listener.onStartDrag(holder);
                    }
                });
            }
            // 返回 false，把事件继续交给 RecyclerView，拖动才能正常跟踪手指。
            return false;
        });
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Song s = data.get(position);
        holder.name.setText(s.name);
        holder.name.setTextColor(position == currentIndex ? 0xFFEC4141 : 0xFFFFFFFF);
        holder.singer.setText(s.singer);
        holder.remove.setVisibility(showActions ? View.VISIBLE : View.GONE);
        holder.drag.setVisibility(showActions ? View.VISIBLE : View.GONE);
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
