package com.tieyazida.claudemusic.adapter;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.R;
import com.tieyazida.claudemusic.util.CacheManager;
import com.tieyazida.claudemusic.util.TaskRunner;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 详细清理里的图片缓存网格：显示缩略图，点击选中/取消。
 */
public class CacheImageAdapter extends RecyclerView.Adapter<CacheImageAdapter.VH> {

    public static final class Item {
        public final File file;
        public final long size;
        public boolean selected;

        public Item(File file, long size) {
            this.file = file;
            this.size = size;
        }
    }

    public interface Listener {
        void onSelectionChanged();
    }

    private static final int THUMB_PX = 320;
    private static final LruCache<String, Bitmap> THUMBS =
            new LruCache<String, Bitmap>(16 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return Math.max(1, value.getByteCount());
                }
            };

    private final List<Item> items = new ArrayList<>();
    private final Listener listener;

    public CacheImageAdapter(Listener listener) {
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
                .inflate(R.layout.item_cache_image, parent, false);
        return new VH(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        Item item = items.get(position);
        holder.check.setVisibility(item.selected ? View.VISIBLE : View.GONE);
        holder.thumb.setAlpha(item.selected ? 0.55f : 1f);
        holder.size.setText(CacheManager.formatSize(item.size));
        loadThumb(holder.thumb, item.file);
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
    public void onViewRecycled(@NonNull VH holder) {
        holder.thumb.setTag(null);
        holder.thumb.setImageDrawable(null);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static void loadThumb(ImageView view, File file) {
        final String key = file.getAbsolutePath() + "@" + file.lastModified();
        view.setTag(key);
        Bitmap cached = THUMBS.get(key);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        TaskRunner.run(() -> {
            Bitmap bitmap = decodeThumb(file);
            if (bitmap != null) {
                THUMBS.put(key, bitmap);
            }
            TaskRunner.runOnMain(() -> {
                if (bitmap != null && key.equals(view.getTag())) {
                    view.setImageBitmap(bitmap);
                }
            });
        });
    }

    private static Bitmap decodeThumb(File file) {
        if (file == null || !file.exists()) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            int shortSide = Math.min(bounds.outWidth, bounds.outHeight);
            while (shortSide / (sample * 2) >= THUMB_PX) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (OutOfMemoryError | Exception e) {
            return null;
        }
    }

    static final class VH extends RecyclerView.ViewHolder {
        final ImageView thumb;
        final ImageView check;
        final TextView size;

        VH(@NonNull View itemView) {
            super(itemView);
            thumb = itemView.findViewById(R.id.cache_image_thumb);
            check = itemView.findViewById(R.id.cache_image_check);
            size = itemView.findViewById(R.id.cache_image_size);
        }
    }
}
