package com.tieyazida.claudemusic.util;

import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * 状态栏 / 刘海 / 灵动岛安全区适配。
 *
 * <p>targetSdk 35+ 的应用在 Android 15 起会被强制全屏绘制：窗口内容会画到状态栏、
 * 挖孔摄像头和手势条下面。若页面不留安全区，顶部的歌名 / 标题就会被灵动岛或
 * 挖孔挡住。这里统一给页面根布局补上安全区 padding（左右取系统栏与挖孔的较大值），
 * 让内容始终落在可显示区域内。</p>
 *
 * <p>Android 14 及以下窗口默认会避让系统栏，不需要额外处理。</p>
 */
public final class EdgeToEdge {
    private EdgeToEdge() {
    }

    public static void applyPadding(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 35) {
            return;
        }
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(
                activity.getWindow(), activity.getWindow().getDecorView());
        if (controller != null) {
            // 页面都是深色背景，状态栏/导航栏图标保持白色。
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup) || ((ViewGroup) content).getChildCount() == 0) {
            return;
        }
        final View root = ((ViewGroup) content).getChildAt(0);
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout());
            v.setPadding(
                    baseLeft + Math.max(bars.left, cutout.left),
                    baseTop + Math.max(bars.top, cutout.top),
                    baseRight + Math.max(bars.right, cutout.right),
                    baseBottom + Math.max(bars.bottom, cutout.bottom));
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }
}
