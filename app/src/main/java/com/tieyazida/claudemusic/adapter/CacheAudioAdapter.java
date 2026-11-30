package com.tieyazida.claudemusic.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;
import com.tieyazida.claudemusic.util.CacheManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 详细清理里的音频缓存列表：显示歌曲名/歌手/大小，点击选中/取消。
 */
public class CacheAudioAdapter extends RecyclerView.Adapter<CacheAudioAdapter.VH> {

    public static final class Item {
        public final File file;
        public final String title;
        public final String singer;
        public final long size;
        public boolean selected;

        public Item(File file, String title, String singer, long size) {
            this.file = file;
            this.title = title == null ? "" : title;
            this.singer = singer == null ? "" : singer;
            this.size = size;
        }
    }

    public interface Listener {
        void onSelectionChanged();
    }

    private final List<Item> items = new ArrayList<>();
    private final Listener listener;

    public CacheAudioAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<Item> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        notifyDataSetChanged();
    }

    public List<Item> getItems() {
        return items;
    }

    public int getSelectedCount() {
        int count = 0;
        for (Item item : items) {
            if (item.selected) {
                count++;
            }
        }
        return count;
    }

    public boolean allSelected() {
        if (items.isEmpty()) {
            return false;
        }
        for (Item item : items) {
            if (!item.selected) {
                return false;
            }
        }
        return true;
    }

    public void selectAll(boolean selected) {
        for (Item item : items) {
            item.selected = selected;
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_cache_audio, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Item item = items.get(position);
        holder.check.setChecked(item.selected);
        holder.title.setText(item.title);
        holder.singer.setText(item.singer);
        holder.singer.setVisibility(item.singer.isEmpty() ? View.GONE : View.VISIBLE);
        holder.size.setText(CacheManager.formatSize(item.size));
        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION) {
                return;
            }
            Item current = items.get(pos);
            current.selected = !current.selected;
            notifyItemChanged(pos);
            if (listener != null) {
                listener.onSelectionChanged();
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class VH extends RecyclerView.ViewHolder {
        final CheckBox check;
        final TextView title;
        final TextView singer;
        final TextView size;

        VH(@NonNull View itemView) {
            super(itemView);
            check = itemView.findViewById(R.id.cache_audio_check);
            title = itemView.findViewById(R.id.cache_audio_title);
            singer = itemView.findViewById(R.id.cache_audio_singer);
            size = itemView.findViewById(R.id.cache_audio_size);
        }
    }
}
