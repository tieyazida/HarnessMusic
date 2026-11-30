package com.tieyazida.claudemusic.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;

import java.util.ArrayList;
import java.util.List;

public class TagAdapter extends RecyclerView.Adapter<TagAdapter.VH> {

    public interface OnTagClick {
        void onClick(String tag);
    }

    private final List<String> data = new ArrayList<>();
    private final OnTagClick listener;

    public TagAdapter(OnTagClick listener) {
        this.listener = listener;
    }

    public void setData(List<String> list) {
        data.clear();
        if (list != null) {
            data.addAll(list);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_search_tag, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final String tag = data.get(position);
        holder.text.setText(tag);
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onClick(tag);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView text;

        VH(@NonNull View itemView) {
            super(itemView);
            text = itemView.findViewById(R.id.tag_text);
        }
    }
}
