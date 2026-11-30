package com.tieyazida.claudemusic.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.imageview.ShapeableImageView;
import com.tieyazida.claudemusic.R;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.util.ImageLoader;

import java.util.ArrayList;
import java.util.List;

/**
 * 黑胶分页适配器：每页一张光碟（黑胶 + 封面）。
 */
public class DiscAdapter extends RecyclerView.Adapter<DiscAdapter.VH> {

    public interface OnDiscClick {
        void onClick();
    }

    private final List<Song> songs = new ArrayList<>();
    private final OnDiscClick onClick;

    public DiscAdapter(OnDiscClick onClick) {
        this.onClick = onClick;
    }

    public void setSongs(List<Song> list) {
        songs.clear();
        if (list != null) {
            songs.addAll(list);
        }
        notifyDataSetChanged();
    }

    /** 真实歌曲数量（用于取模映射）。 */
    public int getSongCount() {
        return songs.size();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_disc, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Song s = songs.get(position % songs.size());
        // 强行清空 tag，防止上一张图片的异步任务把图片贴到新页面上
        holder.cover.setTag(null);
        ImageLoader.load(holder.cover, s.pic, 0);
        holder.itemView.setOnClickListener(v -> {
            if (onClick != null) {
                onClick.onClick();
            }
        });
    }

    @Override
    public int getItemCount() {
        // 大范围虚拟循环，让光碟可以左右无限拖动
        return songs.isEmpty() ? 0 : songs.size() * 1000;
    }
    // 在 DiscAdapter 类中添加这个方法
    // 在 DiscAdapter 类中添加这个方法
    public void refreshPosition(int position) {
        if (!songs.isEmpty()) {
            notifyItemChanged(position);
        }
    }
    static class VH extends RecyclerView.ViewHolder {
        final ShapeableImageView cover;

        VH(@NonNull View itemView) {
            super(itemView);
            cover = itemView.findViewById(R.id.disc_cover);
        }
    }

}
