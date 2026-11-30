package com.tieyazida.claudemusic.model;

public class LyricLine {
    public final long time; // 毫秒
    public final String text;
    public final String translation; // 翻译，可能为 null

    public LyricLine(long time, String text) {
        this(time, text, null);
    }

    public LyricLine(long time, String text, String translation) {
        this.time = time;
        this.text = text;
        this.translation = translation;
    }

    public boolean hasTranslation() {
        return translation != null && !translation.isEmpty();
    }
}
