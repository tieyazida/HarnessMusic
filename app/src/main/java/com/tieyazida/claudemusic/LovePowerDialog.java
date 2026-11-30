package com.tieyazida.claudemusic;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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

        ImageView image = content.findViewById(R.id.love_power_image);
        if (image != null) {
            // inScaled=false：避免图片被当成 mdpi 资源按屏幕密度放大，既糊又占内存。
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inScaled = false;
            Bitmap bitmap = BitmapFactory.decodeResource(context.getResources(),
                    R.drawable.love_power, opts);
            int naturalHeight = Math.round(screenH * 0.6f);
            if (bitmap != null) {
                image.setImageBitmap(bitmap);
                int imageWidth = width - dp(context, 32);
                int ratioHeight = Math.round(imageWidth * (float) bitmap.getHeight()
                        / (float) bitmap.getWidth());
                naturalHeight = Math.min(ratioHeight, Math.round(screenH * 0.6f));
            }
            ViewGroup.LayoutParams lp = image.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = naturalHeight;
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
