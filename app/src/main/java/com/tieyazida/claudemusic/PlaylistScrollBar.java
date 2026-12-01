package com.tieyazida.claudemusic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

/**
 * 歌单右侧的可拖拽滚动条。
 *
 * <p>轨道和滑块由本 View 自行绘制；按住滑块上下拖动，或直接点按轨道任意位置，
 * 都能快速滚动到对应位置。宽度只有 26dp，不会遮挡列表主要操作区域。</p>
 */
public class PlaylistScrollBar extends View {

    /** 拖动开始/结束回调，供列表在拖动期间暂停封面加载。 */
    public interface OnDragListener {
        void onDragStart();

        void onDragEnd();
    }

    private static final int TRACK_WIDTH_DP = 6;
    private static final int TRACK_INSET_DP = 6;
    private static final int MIN_THUMB_HEIGHT_DP = 44;
    private static final int TOUCH_SLOP_DP = 8;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();

    private RecyclerView recyclerView;
    private RecyclerView.Adapter<?> observedAdapter;
    private OnDragListener onDragListener;
    private boolean listenersRegistered;
    private boolean dragging;
    private boolean hasThumb;
    private float dragOffset;

    private final RecyclerView.OnScrollListener scrollListener = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
            updateThumb();
        }

        @Override
        public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
            updateThumb();
        }
    };

    private final RecyclerView.AdapterDataObserver dataObserver =
            new RecyclerView.AdapterDataObserver() {
                @Override
                public void onChanged() {
                    refresh();
                }

                @Override
                public void onItemRangeChanged(int positionStart, int itemCount) {
                    refresh();
                }

                @Override
                public void onItemRangeChanged(int positionStart, int itemCount, @Nullable Object payload) {
                    refresh();
                }

                @Override
                public void onItemRangeInserted(int positionStart, int itemCount) {
                    refresh();
                }

                @Override
                public void onItemRangeRemoved(int positionStart, int itemCount) {
                    refresh();
                }

                @Override
                public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
                    refresh();
                }
            };

    private final OnLayoutChangeListener layoutChangeListener =
            (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> updateThumb();

    public PlaylistScrollBar(Context context) {
        this(context, null);
    }

    public PlaylistScrollBar(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public PlaylistScrollBar(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        trackPaint.setColor(0x26FFFFFF);
        thumbPaint.setColor(0xE6FFFFFF);
        trackRect.setEmpty();
        thumbRect.setEmpty();
        setFocusable(true);
        setClickable(true);
        // 预计算不依赖尺寸的值；实际绘制时再按高度计算。
        setWillNotDraw(false);
    }

    public void setOnDragListener(@Nullable OnDragListener listener) {
        onDragListener = listener;
    }

    /** 绑定需要控制的歌单列表。 */
    public void attachToRecyclerView(@Nullable RecyclerView rv) {
        if (recyclerView == rv) {
            refresh();
            return;
        }
        unregisterListeners();
        recyclerView = rv;
        registerListeners();
        refresh();
    }

    /** 数据或布局变化后手动刷新滑块。 */
    public void refresh() {
        post(this::updateThumb);
    }

    private void registerListeners() {
        if (listenersRegistered || recyclerView == null) {
            return;
        }
        recyclerView.addOnScrollListener(scrollListener);
        recyclerView.addOnLayoutChangeListener(layoutChangeListener);
        listenersRegistered = true;
        syncDataObserver();
    }

    /**
     * 跟随 RecyclerView 当前的 adapter 注册/迁移数据观察者。
     * attachToRecyclerView 常常早于 setAdapter，此时拿不到 adapter，
     * 必须在每次刷新时重新对一次，否则数据变化后滑块不会更新。
     */
    private void syncDataObserver() {
        RecyclerView.Adapter<?> adapter = recyclerView == null ? null : recyclerView.getAdapter();
        if (adapter == observedAdapter) {
            return;
        }
        if (observedAdapter != null) {
            observedAdapter.unregisterAdapterDataObserver(dataObserver);
        }
        observedAdapter = adapter;
        if (observedAdapter != null) {
            observedAdapter.registerAdapterDataObserver(dataObserver);
        }
    }

    private void unregisterListeners() {
        if (!listenersRegistered) {
            return;
        }
        if (recyclerView != null) {
            recyclerView.removeOnScrollListener(scrollListener);
            recyclerView.removeOnLayoutChangeListener(layoutChangeListener);
        }
        if (observedAdapter != null) {
            observedAdapter.unregisterAdapterDataObserver(dataObserver);
            observedAdapter = null;
        }
        listenersRegistered = false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        registerListeners();
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        unregisterListeners();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateThumb();
    }

    private void updateThumb() {
        if (recyclerView != null && listenersRegistered) {
            syncDataObserver();
        }
        if (recyclerView == null || recyclerView.getAdapter() == null || getHeight() <= 0) {
            hasThumb = false;
            invalidate();
            return;
        }
        int range = recyclerView.computeVerticalScrollRange();
        int extent = recyclerView.computeVerticalScrollExtent();
        int offset = recyclerView.computeVerticalScrollOffset();
        if (range <= 0 || extent <= 0) {
            hasThumb = false;
            invalidate();
            return;
        }

        float density = getResources().getDisplayMetrics().density;
        float inset = TRACK_INSET_DP * density;
        float width = TRACK_WIDTH_DP * density;
        float centerX = getWidth() - inset - width / 2f;
        float trackTop = inset;
        float trackBottom = getHeight() - inset;
        float trackHeight = Math.max(1f, trackBottom - trackTop);
        trackRect.set(centerX - width / 2f, trackTop, centerX + width / 2f, trackBottom);

        boolean scrollable = range > extent;
        int minThumb = (int) (MIN_THUMB_HEIGHT_DP * density);
        int thumbHeight = scrollable
                ? Math.max(minThumb, Math.round(trackHeight * extent / (float) range))
                : Math.round(trackHeight);
        thumbHeight = Math.min((int) trackHeight, Math.max(1, thumbHeight));

        int maxOffset = Math.max(0, range - extent);
        float ratio = maxOffset == 0 ? 0f : Math.min(1f, offset / (float) maxOffset);
        float travel = Math.max(0f, trackHeight - thumbHeight);
        float thumbTop = trackTop + travel * ratio;
        thumbRect.set(centerX - width / 2f, thumbTop,
                centerX + width / 2f, thumbTop + thumbHeight);

        thumbPaint.setColor(scrollable ? 0xE6FFFFFF : 0x66FFFFFF);
        hasThumb = true;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (trackRect.isEmpty()) {
            return;
        }
        float radius = trackRect.width() / 2f;
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint);
        if (hasThumb && !thumbRect.isEmpty()) {
            canvas.drawRoundRect(thumbRect, radius, radius, thumbPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (recyclerView == null || !hasThumb || thumbRect.isEmpty()) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                dragging = true;
                if (onDragListener != null) {
                    onDragListener.onDragStart();
                }
                float y = event.getY();
                float slop = TOUCH_SLOP_DP * getResources().getDisplayMetrics().density;
                if (y >= thumbRect.top - slop && y <= thumbRect.bottom + slop) {
                    dragOffset = y - thumbRect.top;
                } else {
                    // 点按轨道空白处：以手指为中心移动滑块。
                    dragOffset = thumbRect.height() / 2f;
                    scrollToThumbTop(y - dragOffset);
                }
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    scrollToThumbTop(event.getY() - dragOffset);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    dragging = false;
                    if (onDragListener != null) {
                        onDragListener.onDragEnd();
                    }
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    performClick();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    if (onDragListener != null) {
                        onDragListener.onDragEnd();
                    }
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    return true;
                }
                return false;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void scrollToThumbTop(float targetTop) {
        float density = getResources().getDisplayMetrics().density;
        float trackTop = TRACK_INSET_DP * density;
        float trackHeight = Math.max(1f, getHeight() - trackTop - TRACK_INSET_DP * density);
        float travel = Math.max(0f, trackHeight - thumbRect.height());
        if (travel <= 0f) {
            return;
        }
        float top = Math.max(trackTop, Math.min(trackTop + travel, targetTop));
        float ratio = (top - trackTop) / travel;
        int range = recyclerView.computeVerticalScrollRange();
        int extent = recyclerView.computeVerticalScrollExtent();
        int maxOffset = Math.max(0, range - extent);
        int targetOffset = Math.round(maxOffset * ratio);
        int currentOffset = recyclerView.computeVerticalScrollOffset();
        int delta = targetOffset - currentOffset;
        if (delta != 0) {
            recyclerView.scrollBy(0, delta);
        }
    }
}
