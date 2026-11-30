package com.tieyazida.claudemusic.adapter;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;
import com.tieyazida.claudemusic.api.SearchSuggestApi;

import java.util.ArrayList;
import java.util.List;

/** 搜索联想列表适配器：命中关键词用红色标出。 */
public class SuggestAdapter extends RecyclerView.Adapter<SuggestAdapter.VH> {

    public interface OnSuggestionClick {
        void onClick(SearchSuggestApi.Item item);
    }

    private final List<SearchSuggestApi.Item> data = new ArrayList<>();
    private final OnSuggestionClick listener;
    private final int highlightColor;
    private String keyword = "";

    public SuggestAdapter(Context context, OnSuggestionClick listener) {
        this.listener = listener;
        this.highlightColor = ContextCompat.getColor(context, R.color.netease_red);
    }

    public void setData(List<SearchSuggestApi.Item> list, String keyword) {
        data.clear();
        if (list != null) {
            data.addAll(list);
        }
        this.keyword = keyword == null ? "" : keyword.trim();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_suggest, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final SearchSuggestApi.Item item = data.get(position);
        holder.title.setText(highlight(item.title));
        if (item.subtitle == null || item.subtitle.isEmpty()) {
            holder.subtitle.setVisibility(View.GONE);
        } else {
            holder.subtitle.setText(highlight(item.subtitle));
            holder.subtitle.setVisibility(View.VISIBLE);
        }
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onClick(item);
            }
        });
    }

    /** 把标题里与输入相同（忽略大小写）的片段标红。 */
    private CharSequence highlight(String text) {
        if (text == null || text.isEmpty() || keyword.isEmpty() || keyword.length() > text.length()) {
            return text;
        }
        SpannableString span = new SpannableString(text);
        int i = 0;
        while (i + keyword.length() <= text.length()) {
            if (text.regionMatches(true, i, keyword, 0, keyword.length())) {
                span.setSpan(new ForegroundColorSpan(highlightColor),
                        i, i + keyword.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i += keyword.length();
            } else {
                i++;
            }
        }
        return span;
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView subtitle;

        VH(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.suggest_title);
            subtitle = itemView.findViewById(R.id.suggest_subtitle);
        }
    }
}

