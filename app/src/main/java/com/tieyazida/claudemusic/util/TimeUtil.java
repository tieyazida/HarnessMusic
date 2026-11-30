package com.tieyazida.claudemusic.util;

import java.util.Locale;

public final class TimeUtil {
    private TimeUtil() {
    }

    public static String formatMs(long ms) {
        if (ms < 0) ms = 0;
        long totalSec = ms / 1000;
        long m = totalSec / 60;
        long s = totalSec % 60;
        return String.format(Locale.US, "%02d:%02d", m, s);
    }
}
