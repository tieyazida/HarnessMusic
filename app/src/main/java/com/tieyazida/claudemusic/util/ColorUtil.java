package com.tieyazida.claudemusic.util;

import android.graphics.Bitmap;

public final class ColorUtil {
    private ColorUtil() {
    }

    /**
     * 计算图片平均色。
     */
    public static int averageColor(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            return 0xFFFBE9E9;
        }
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int step = Math.max(1, Math.max(w, h) / 32);
        long r = 0, g = 0, b = 0;
        int count = 0;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int pixel = bitmap.getPixel(x, y);
                r += (pixel >> 16) & 0xFF;
                g += (pixel >> 8) & 0xFF;
                b += pixel & 0xFF;
                count++;
            }
        }
        if (count == 0) {
            return 0xFFFBE9E9;
        }
        int ar = (int) (r / count);
        int ag = (int) (g / count);
        int ab = (int) (b / count);
        return 0xFF000000 | (ar << 16) | (ag << 8) | ab;
    }
}
