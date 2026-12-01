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
 * 播放队列底部弹窗（当前播放 / 最近播放，支持删除与拖动排序）。
 *
 * <p>三个关键处理（都是真机上踩出来的）：</p>
 * <ul>
 *   <li><b>头部置顶</b>：页签行在布局里位于 RecyclerView 之外，本身不随列表滚动；
 *   弹窗高度取整屏，页签贴着状态栏下方，头顶不会留一大块暗色空白。</li>
 *   <li><b>禁止整条下滑</b>：BottomSheetBehavior 默认会把竖直拖动当成「下滑关闭」，
 *   在列表顶部往下拖第一行时，手势被它抢走，表现为「第一首拖不动」，长按行体拖动
 *   甚至会把整个弹窗拖走。所以这里直接 behavior.setDraggable(false)，关掉整条下滑，
 *   只保留点击外部 / 右上角 × 关闭。拖动排序期间再用 requestDisallowInterceptTouchEvent
 *   兜一层，确保手势始终归 ItemTouchHelper。</li>
 *   <li><b>只认把手</b>：长按整行拖动会和 BottomSheet 的下滑手势、条目的点击/长按
 *   互相打架，所以 isLongPressDragEnabled() 返回 false，拖动统一由右侧把手发起
 *   （照抄歌单页 SongAdapter 的写法：OnTouchListener 里直接 startDrag 并 return false）。</li>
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

        final BottomSheetDialog dialog = new BottomSheetDialog(context);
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
                if (helperRef[0] == null
                        || holder.getBindingAdapterPosition() == RecyclerView.NO_POSITION) {
                    return;
                }
                // 兜底：把这一串手势从父容器（BottomSheet / CoordinatorLayout）手里要回来。
                if (rv.getParent() instanceof ViewGroup) {
                    ((ViewGroup) rv.getParent()).requestDisallowInterceptTouchEvent(true);
                }
                helperRef[0].startDrag(holder);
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
                // 弹窗已经 setDraggable(false)，BottomSheet 不会再抢竖直手势，
                // 所以长按整行也能拖，和右侧把手两条路都通。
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
                // 拖动结束后再同步高亮，避免拖动过程中刷新打断动画。
                recyclerView.post(() ->
                        adapterRef[0].setCurrentIndex(PlayerManager.get().getCurrentIndex()));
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
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet =
                    dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet == null) {
                return;
            }
            bottomSheet.setBackgroundColor(Color.TRANSPARENT);

            // 弹窗占满整个窗口高度：页签紧贴顶部，头顶不会留一大块暗色空白。
            ViewGroup.LayoutParams lp = bottomSheet.getLayoutParams();
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            bottomSheet.setLayoutParams(lp);

            final BottomSheetBehavior<?> behavior = BottomSheetBehavior.from(bottomSheet);
            behavior.setSkipCollapsed(true);
            behavior.setFitToContents(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            // 关键：彻底关掉整条下滑。否则在列表顶部往下拖第一行时，手势会被
            // BottomSheetBehavior 当成「下滑关闭」抢走，第一首永远拖不动。
            behavior.setDraggable(false);

            bottomSheet.post(() -> {
                int h = bottomSheet.getHeight();
                if (h > 0) {
                    behavior.setPeekHeight(h);
                }
            });
        });
        dialog.show();
    }
}
