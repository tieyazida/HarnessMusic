package com.tieyazida.claudemusic;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.tieyazida.claudemusic.adapter.QueueAdapter;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;

import java.util.ArrayList;
import java.util.List;

/**
 * 播放歌单底部弹窗（当前播放 / 历史播放，支持删除与拖动排序）。
 *
 * <p>两处关键改动：</p>
 * <ul>
 *   <li>头部（页签行）在布局里位于 RecyclerView 之外，本身不随列表滚动；但 BottomSheet
 *   默认会在列表上滑时把自己折叠到 peekHeight，整个弹窗往下缩，页签就"不见了"。
 *   这里把 peekHeight 设成弹窗自身高度并 skipCollapsed，弹窗只能整体展开或关闭。</li>
 *   <li>拖动排序原先在 ACTION_DOWN 当帧就 startDrag，ItemTouchHelper 记录的按下坐标是旧值，
 *   条目会瞬间飞出屏幕；且刷新会重建 ViewHolder 打断拖动。现在改为延后一帧 startDrag，
 *   并在拖动期间屏蔽整表刷新（见 QueueAdapter）。</li>
 * </ul>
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
        View close = sheet.findViewById(R.id.sheet_close);
        if (close != null) {
            close.setOnClickListener(v -> dialog.dismiss());
        }

        rv.setLayoutManager(new LinearLayoutManager(context));
        rv.setHasFixedSize(false);

        final List<Song> currentList = new ArrayList<>(playlist);
        final ItemTouchHelper[] helperRef = new ItemTouchHelper[1];
        final QueueAdapter[] adapterRef = new QueueAdapter[1];

        adapterRef[0] = new QueueAdapter(currentList, true, new QueueAdapter.OnSongAction() {
            @Override
            public void onItemClick(int position) {
                if (position < 0 || position >= currentList.size()) {
                    return;
                }
                PlayerManager.get().playList(currentList, position);
                dialog.dismiss();
            }

            @Override
            public void onRemove(int position) {
                if (position < 0 || position >= currentList.size()) {
                    return;
                }
                PlayerManager.get().removeFromPlaylist(position);
                adapterRef[0].removeAt(position);
                adapterRef[0].setCurrentIndex(PlayerManager.get().getCurrentIndex());
                count.setText(String.valueOf(currentList.size()));
                if (currentList.isEmpty()) {
                    dialog.dismiss();
                }
            }

            @Override
            public void onStartDrag(QueueAdapter.VH holder) {
                if (helperRef[0] != null && holder.getBindingAdapterPosition() != RecyclerView.NO_POSITION) {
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
            public int getMovementFlags(@NonNull RecyclerView recyclerView,
                                        @NonNull RecyclerView.ViewHolder viewHolder) {
                // 只有「当前播放」页签可以排序；「最近播放」是只读历史。
                if (!adapterRef[0].isDragEnabled()) {
                    return makeMovementFlags(0, 0);
                }
                return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
            }

            @Override
            public boolean isLongPressDragEnabled() {
                // 长按整行也能拖，不再只能捏住右侧那个小把手。
                return adapterRef[0].isDragEnabled();
            }

            @Override
            public boolean isItemViewSwipeEnabled() {
                return false;
            }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder vh,
                                  @NonNull RecyclerView.ViewHolder target) {
                int from = vh.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from < 0 || to < 0 || from >= currentList.size() || to >= currentList.size()) {
                    return false;
                }
                adapterRef[0].move(from, to);
                PlayerManager.get().movePlaylistItem(from, to);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) {
            }

            @Override
            public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
                super.onSelectedChanged(viewHolder, actionState);
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    adapterRef[0].setDragActive(true);
                }
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                adapterRef[0].setDragActive(false);
                adapterRef[0].refresh();
            }
        });
        helperRef[0].attachToRecyclerView(rv);

        tabCurrentLayout.setOnClickListener(v -> {
            currentList.clear();
            currentList.addAll(PlayerManager.get().getPlaylist());
            adapterRef[0].setDragEnabled(true);
            adapterRef[0].setShowActions(true);
            adapterRef[0].setCurrentIndex(PlayerManager.get().getCurrentIndex());
            adapterRef[0].refresh();
            count.setText(String.valueOf(currentList.size()));
            tabCurrentText.setTextColor(Color.WHITE);
            tabHistory.setTextColor(Color.GRAY);
        });
        tabHistory.setOnClickListener(v -> {
            currentList.clear();
            currentList.addAll(LibraryStore.get(context).getHistory());
            adapterRef[0].setDragEnabled(false);
            adapterRef[0].setShowActions(false);
            adapterRef[0].setCurrentIndex(-1);
            adapterRef[0].refresh();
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
            if (bottomSheet == null) {
                return;
            }
            bottomSheet.setBackgroundColor(Color.TRANSPARENT);
            int height = Math.round(context.getResources().getDisplayMetrics().heightPixels * 0.66f);
            ViewGroup.LayoutParams lp = bottomSheet.getLayoutParams();
            lp.height = height;
            bottomSheet.setLayoutParams(lp);

            BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
            // peekHeight 与弹窗等高 + 跳过折叠态：列表滑动时整个弹窗不会再往下缩，
            // 页签行因此始终固定在顶部。
            behavior.setPeekHeight(height);
            behavior.setSkipCollapsed(true);
            behavior.setFitToContents(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        });
        dialog.show();
    }
}
