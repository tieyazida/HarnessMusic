package com.tieyazida.claudemusic;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.tieyazida.claudemusic.util.CacheManager;
import com.tieyazida.claudemusic.util.TaskRunner;

/**
 * 主界面左上角「设置」：从左侧滑出的设置抽屉，目前提供缓存管理。
 */
public final class SettingsDrawer {
    private SettingsDrawer() {
    }

    public static void show(Context context) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        final Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View content = LayoutInflater.from(context).inflate(R.layout.drawer_settings, null);
        dialog.setContentView(content);

        Window window = dialog.getWindow();
        int width = Math.min(dp(context, 320),
                Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.82f));
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.START | Gravity.TOP);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.45f);
            window.setWindowAnimations(R.style.Animation_ClaudeMusic_LeftDrawer);
            window.setLayout(width, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        final TextView cacheSize = content.findViewById(R.id.drawer_cache_size);
        updateCacheSize(app, cacheSize);
        content.findViewById(R.id.drawer_close).setOnClickListener(v -> dialog.dismiss());
        content.findViewById(R.id.drawer_cache).setOnClickListener(v ->
                showCacheDialog(context, app, () -> updateCacheSize(app, cacheSize),
                        dialog::dismiss));
        content.findViewById(R.id.drawer_love).setOnClickListener(v ->
                LovePowerDialog.show(context));
        content.findViewById(R.id.drawer_update).setOnClickListener(v -> {
            if (context instanceof android.app.Activity) {
                Updater.checkManually((android.app.Activity) context);
            }
        });
        content.findViewById(R.id.drawer_custom_source).setOnClickListener(v -> {
            if (context instanceof android.app.Activity) {
                dialog.dismiss();
                LxSourceDialog.show((android.app.Activity) context);
            } else {
                Toast.makeText(app, "当前界面不支持管理自定义音源", Toast.LENGTH_SHORT).show();
            }
        });

        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (window != null) {
            // 部分主题在 show 时会重置窗口宽度，这里再固定一次。
            window.setLayout(width, ViewGroup.LayoutParams.MATCH_PARENT);
            window.getDecorView().setPadding(0, 0, 0, 0);
        }
    }

    private static void updateCacheSize(Context app, TextView text) {
        if (text == null) {
            return;
        }
        text.setText(R.string.cache_calculating);
        TaskRunner.run(() -> {
            final String size = CacheManager.formatSize(CacheManager.totalCacheSize(app));
            TaskRunner.runOnMain(() -> text.setText(size));
        });
    }

    private static void showCacheDialog(Context context, Context app, Runnable onChanged,
                                        Runnable onOpenDetail) {
        final LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(context, 20), dp(context, 4), dp(context, 20), 0);

        final TextView imageSize = sizeText(context);
        final TextView audioSize = sizeText(context);
        final TextView otherSize = sizeText(context);
        final TextView totalSize = new TextView(context);
        totalSize.setTextSize(14);
        totalSize.setTextColor(0xFF1E1E1E);
        totalSize.setTypeface(null, Typeface.BOLD);
        totalSize.setPadding(0, dp(context, 14), 0, 0);

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.cache_manage)
                .setView(box)
                .setPositiveButton(R.string.cache_clear_all, null)
                .setNegativeButton(R.string.close, null)
                .create();

        final Runnable refresh = () ->
                refreshSizes(app, imageSize, audioSize, otherSize, totalSize);

        LinearLayout imageRow = cacheRow(context, context.getString(R.string.cache_image), imageSize);
        TextView imageClear = clearButton(context);
        imageRow.addView(imageClear);
        imageClear.setOnClickListener(v -> clearAsync(app, imageClear,
                () -> CacheManager.clearImageCache(app), () -> {
                    refresh.run();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                }));
        box.addView(imageRow);
        box.addView(divider(context));

        LinearLayout audioRow = cacheRow(context, context.getString(R.string.cache_audio), audioSize);
        TextView audioClear = clearButton(context);
        audioRow.addView(audioClear);
        audioClear.setOnClickListener(v -> clearAsync(app, audioClear,
                () -> CacheManager.clearAudioCache(app), () -> {
                    refresh.run();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                }));
        box.addView(audioRow);
        box.addView(divider(context));

        LinearLayout otherRow = cacheRow(context, context.getString(R.string.cache_other), otherSize);
        TextView otherClear = clearButton(context);
        otherRow.addView(otherClear);
        otherClear.setOnClickListener(v -> clearAsync(app, otherClear,
                () -> CacheManager.clearOtherCache(app), () -> {
                    refresh.run();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                }));
        box.addView(otherRow);
        box.addView(divider(context));

        box.addView(totalSize);

        TextView detail = new TextView(context);
        detail.setText(R.string.cache_detail);
        detail.setTextSize(14);
        detail.setTextColor(ContextCompat.getColor(context, R.color.netease_red));
        detail.setPadding(0, dp(context, 14), 0, dp(context, 2));
        detail.setClickable(true);
        detail.setFocusable(true);
        TypedValue detailBg = new TypedValue();
        context.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, detailBg, true);
        detail.setBackgroundResource(detailBg.resourceId);
        detail.setOnClickListener(v -> {
            dialog.dismiss();
            if (onOpenDetail != null) {
                onOpenDetail.run();
            }
            context.startActivity(new Intent(context, CacheDetailActivity.class));
        });
        box.addView(detail);

        TextView hint = new TextView(context);
        hint.setText(R.string.cache_hint);
        hint.setTextSize(12);
        hint.setTextColor(0xFF888888);
        hint.setPadding(0, dp(context, 6), 0, 0);
        box.addView(hint);

        dialog.setOnShowListener(d -> {
            final android.widget.Button clearAll = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (clearAll != null) {
                clearAll.setTextColor(ContextCompat.getColor(context, R.color.netease_red));
                clearAll.setOnClickListener(v -> clearAsync(app, clearAll,
                        () -> CacheManager.clearAllCache(app), () -> {
                            refresh.run();
                            if (onChanged != null) {
                                onChanged.run();
                            }
                        }));
            }
            android.widget.Button close = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (close != null) {
                close.setTextColor(0xFF666666);
            }
        });
        dialog.show();
        refresh.run();
    }

    private static void refreshSizes(Context app, TextView imageSize, TextView audioSize,
                                     TextView otherSize, TextView totalSize) {
        imageSize.setText(R.string.cache_calculating);
        audioSize.setText(R.string.cache_calculating);
        otherSize.setText(R.string.cache_calculating);
        totalSize.setText(R.string.cache_calculating);
        TaskRunner.run(() -> {
            final long image = CacheManager.imageCacheSize(app);
            final long audio = CacheManager.audioCacheSize(app);
            final long other = CacheManager.otherCacheSize(app);
            final String imageText = CacheManager.formatSize(image);
            final String audioText = CacheManager.formatSize(audio);
            final String otherText = CacheManager.formatSize(other);
            final String totalText = app.getString(R.string.cache_total,
                    CacheManager.formatSize(image + audio + other));
            TaskRunner.runOnMain(() -> {
                imageSize.setText(imageText);
                audioSize.setText(audioText);
                otherSize.setText(otherText);
                totalSize.setText(totalText);
            });
        });
    }

    private static void clearAsync(Context app, View trigger,
                                   Runnable action, Runnable done) {
        trigger.setEnabled(false);
        trigger.setAlpha(0.4f);
        TaskRunner.run(() -> {
            action.run();
            TaskRunner.runOnMain(() -> {
                trigger.setEnabled(true);
                trigger.setAlpha(1f);
                Toast.makeText(app, R.string.cache_cleared, Toast.LENGTH_SHORT).show();
                if (done != null) {
                    done.run();
                }
            });
        });
    }

    private static LinearLayout cacheRow(Context context, String title, TextView size) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(context, 12), 0, dp(context, 12));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView name = new TextView(context);
        name.setText(title);
        name.setTextSize(15);
        name.setTextColor(0xFF1E1E1E);
        texts.addView(name);
        texts.addView(size);
        row.addView(texts);
        return row;
    }

    private static TextView sizeText(Context context) {
        TextView size = new TextView(context);
        size.setTextSize(12);
        size.setTextColor(0xFF757575);
        size.setText(R.string.cache_calculating);
        return size;
    }

    private static TextView clearButton(Context context) {
        TextView button = new TextView(context);
        button.setText(R.string.cache_clear);
        button.setTextSize(14);
        button.setTextColor(ContextCompat.getColor(context, R.color.netease_red));
        button.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
        TypedValue tv = new TypedValue();
        context.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true);
        button.setBackgroundResource(tv.resourceId);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private static View divider(Context context) {
        View divider = new View(context);
        divider.setBackgroundColor(0xFFE0E0E0);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)));
        return divider;
    }

    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }
}
