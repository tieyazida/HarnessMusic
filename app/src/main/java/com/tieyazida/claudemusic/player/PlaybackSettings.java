package com.tieyazida.claudemusic.player;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** 播放相关的轻量设置。 */
public final class PlaybackSettings {
    private static final String PREFS = "playback_settings";
    private static final String KEY_GLOBAL_SOURCE = "global_source";
    private static final Set<String> SUPPORTED_SOURCES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("wy", "tx", "kg", "kw")));

    private final SharedPreferences prefs;

    public PlaybackSettings(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 全局首选音源；空串表示不指定。 */
    public String getGlobalSource() {
        return normalizeSource(prefs.getString(KEY_GLOBAL_SOURCE, ""));
    }

    public void setGlobalSource(String source) {
        prefs.edit().putString(KEY_GLOBAL_SOURCE, normalizeSource(source)).apply();
    }

    public static boolean isSupportedSource(String source) {
        return SUPPORTED_SOURCES.contains(source);
    }

    private static String normalizeSource(String source) {
        String value = source == null ? "" : source.trim();
        if (isSupportedSource(value)) return value;
        // LX 自定义音源（lx:<脚本id>）也允许设为全局音源。
        if (value.startsWith("lx:")) return value;
        return "";
    }
}
