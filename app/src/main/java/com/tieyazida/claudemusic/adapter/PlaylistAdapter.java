package com.tieyazida.claudemusic.adapter;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;

import java.util.ArrayList;
import java.util.List;

public class PlaylistAdapter extends RecyclerView.Adapter<PlaylistAdapter.VH> {

    public interface OnPlaylistClick {
        void onClick(Playlist playlist);
    }

    public static class Playlist {
        public final String name;
        public final String desc;
        public final int color;
        public final String keyword;

        public Playlist(String name, String desc, int color, String keyword) {
            this.name = name;
            this.desc = desc;
            this.color = color;
            this.keyword = keyword;
        }
    }

    private final List<Playlist> data = new ArrayList<>();
    private final OnPlaylistClick onClick;

    public PlaylistAdapter(OnPlaylistClick onClick) {
        this.onClick = onClick;
    }

    public void setData(List<Playlist> list) {
        data.clear();
        if (list != null) {
            data.addAll(list);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_playlist, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Playlist p = data.get(position);
        holder.name.setText(p.name);
        holder.desc.setText(p.desc);
        Context c = holder.cover.getContext();
        Drawable d = ContextCompat.getDrawable(c, R.drawable.bg_playlist_cover);
        if (d != null) {
            d.mutate().setTint(p.color);
            holder.cover.setBackground(d);
        }
        holder.itemView.setOnClickListener(v -> {
            if (onClick != null) {
                onClick.onClick(p);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView cover;
        final TextView name;
        final TextView desc;

        VH(@NonNull View itemView) {
            super(itemView);
            cover = itemView.findViewById(R.id.playlist_cover);
            name = itemView.findViewById(R.id.playlist_name);
            desc = itemView.findViewById(R.id.playlist_desc);
        }
    }
}
