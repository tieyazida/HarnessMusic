package com.tieyazida.claudemusic.adapter;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;

import java.util.ArrayList;
import java.util.List;

public class BannerAdapter extends RecyclerView.Adapter<BannerAdapter.VH> {

    public interface OnBannerClick {
        void onClick(Banner banner);
    }

    public static class Banner {
        public final String title;
        public final String subtitle;
        public final int color;
        public final String keyword;

        public Banner(String title, String subtitle, int color, String keyword) {
            this.title = title;
            this.subtitle = subtitle;
            this.color = color;
            this.keyword = keyword;
        }
    }

    private final List<Banner> data = new ArrayList<>();
    private final OnBannerClick onClick;

    public BannerAdapter(OnBannerClick onClick) {
        this.onClick = onClick;
    }

    public void setData(List<Banner> list) {
        data.clear();
        if (list != null) {
            data.addAll(list);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_banner, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Banner b = data.get(position);
        holder.title.setText(b.title);
        holder.subtitle.setText(b.subtitle);
        Context c = holder.card.getContext();
        Drawable d = ContextCompat.getDrawable(c, R.drawable.bg_banner);
        if (d != null) {
            d.mutate().setTint(b.color);
            holder.card.setBackground(d);
        }
        holder.itemView.setOnClickListener(v -> {
            if (onClick != null) {
                onClick.onClick(b);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final LinearLayout card;
        final TextView title;
        final TextView subtitle;

        VH(@NonNull View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.banner_card);
            title = itemView.findViewById(R.id.banner_title);
            subtitle = itemView.findViewById(R.id.banner_subtitle);
        }
    }
}
