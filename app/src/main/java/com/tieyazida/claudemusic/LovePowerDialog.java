package com.tieyazida.claudemusic;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;

/**
 * 「用爱发电」：展示赞助收款码图片。
 */
public final class LovePowerDialog {
    private LovePowerDialog() {
    }

    public static void show(Context context) {
        if (context == null) {
            return;
        }
        final Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View content = LayoutInflater.from(context).inflate(R.layout.dialog_love_power, null);
        dialog.setContentView(content);

        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        int width = Math.min(Math.round(screenW * 0.92f), dp(context, 400));

        // 图片按比例自适应，同时不超过屏幕高度的 58%
        ImageView image = content.findViewById(R.id.love_power_image);
        if (image != null) {
            int imageWidth = width - dp(context, 32);
            int natural = Math.round(imageWidth * 1149f / 1280f);
            int maxHeight = Math.round(screenH * 0.58f);
            ViewGroup.LayoutParams lp = image.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = Math.min(natural, maxHeight);
            image.setLayoutParams(lp);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        }

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.CENTER);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.55f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        View close = content.findViewById(R.id.love_power_close);
        if (close != null) {
            close.setOnClickListener(v -> dialog.dismiss());
        }
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (window != null) {
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }
}
