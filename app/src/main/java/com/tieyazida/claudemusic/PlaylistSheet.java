package com.tieyazida.claudemusic;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.tieyazida.claudemusic.adapter.QueueAdapter;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;

import java.util.ArrayList;
import java.util.List;

/**
 * 播放歌单底部弹窗（当前播放 / 历史播放，支持删除与拖动排序）。
 */
public final class PlaylistSheet {
    private PlaylistSheet() {
    }

    public static void show(Context context) {
        List<Song> playlist = PlayerManager.get().getPlaylist();
        if (playlist == null || playlist.isEmpty()) {
            return;
        }

        BottomSheetDialog dialog = new BottomSheetDialog(context);
        View sheet = LayoutInflater.from(context).inflate(R.layout.sheet_playlist, null);
        RecyclerView rv = sheet.findViewById(R.id.sheet_list);
        LinearLayout tabCurrentLayout = sheet.findViewById(R.id.sheet_tab_current);
        TextView tabCurrentText = sheet.findViewById(R.id.sheet_tab_current_text);
        TextView tabHistory = sheet.findViewById(R.id.sheet_tab_history);
        TextView count = sheet.findViewById(R.id.sheet_count);

        rv.setLayoutManager(new LinearLayoutManager(context));

        final List<Song> currentList = new ArrayList<>(playlist);
        final ItemTouchHelper[] helperRef = new ItemTouchHelper[1];
        final QueueAdapter[] adapterRef = new QueueAdapter[1];

        adapterRef[0] = new QueueAdapter(currentList, true, new QueueAdapter.OnSongAction() {
            @Override
            public void onItemClick(int position) {
                PlayerManager.get().playList(currentList, position);
                dialog.dismiss();
            }

            @Override
            public void onRemove(int position) {
                PlayerManager.get().removeFromPlaylist(position);
                currentList.remove(position);
                adapterRef[0].setCurrentIndex(PlayerManager.get().getCurrentIndex());
                count.setText(String.valueOf(currentList.size()));
                if (currentList.isEmpty()) {
                    dialog.dismiss();
                }
            }

            @Override
            public void onStartDrag(QueueAdapter.VH holder) {
                if (helperRef[0] != null) {
                    helperRef[0].startDrag(holder);
                }
            }
        });
        rv.setAdapter(adapterRef[0]);
        adapterRef[0].setCurrentIndex(PlayerManager.get().getCurrentIndex());
        int cur = PlayerManager.get().getCurrentIndex();
        if (cur >= 0 && cur < currentList.size()) {
            ((LinearLayoutManager) rv.getLayoutManager()).scrollToPositionWithOffset(cur, 0);
        }

        helperRef[0] = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(RecyclerView rv, RecyclerView.ViewHolder vh,
                                  RecyclerView.ViewHolder target) {
                int from = vh.getAdapterPosition();
                int to = target.getAdapterPosition();
                if (from < 0 || to < 0 || from >= currentList.size() || to >= currentList.size()) {
                    return false;
                }
                adapterRef[0].move(from, to);
                PlayerManager.get().movePlaylistItem(from, to);
                return true;
            }

            @Override
            public void onSwiped(RecyclerView.ViewHolder vh, int direction) {
            }
        });
        helperRef[0].attachToRecyclerView(rv);

        tabCurrentLayout.setOnClickListener(v -> {
            currentList.clear();
            currentList.addAll(PlayerManager.get().getPlaylist());
            adapterRef[0].setShowActions(true);
            adapterRef[0].setCurrentIndex(PlayerManager.get().getCurrentIndex());
            count.setText(String.valueOf(currentList.size()));
            tabCurrentText.setTextColor(Color.WHITE);
            tabHistory.setTextColor(Color.GRAY);
        });
        tabHistory.setOnClickListener(v -> {
            currentList.clear();
            currentList.addAll(LibraryStore.get(context).getHistory());
            adapterRef[0].setShowActions(false);
            adapterRef[0].setCurrentIndex(-1);
            count.setText(String.valueOf(currentList.size()));
            tabHistory.setTextColor(Color.WHITE);
            tabCurrentText.setTextColor(Color.GRAY);
        });

        count.setText(String.valueOf(currentList.size()));

        dialog.setContentView(sheet);
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        }
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                ViewGroup.LayoutParams lp = bottomSheet.getLayoutParams();
                lp.height = context.getResources().getDisplayMetrics().heightPixels * 2 / 3;
                bottomSheet.setLayoutParams(lp);
            }
        });
        dialog.show();
    }
}
