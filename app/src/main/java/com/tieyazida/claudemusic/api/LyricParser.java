package com.tieyazida.claudemusic.api;

import com.tieyazida.claudemusic.model.LyricLine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LRC 歌词解析器：支持单行多时间标签，输出按时间排序的逐行歌词。
 *
 * <p>时间标签同时支持 {@code [mm:ss]}、{@code [mm:ss.SSS]} 和
 * {@code [mm:ss:SSS]} 三种写法。最后一种是网易云用户上传歌词里常见的非标准格式，
 * 例如 {@code [00:20:170]}，必须按毫秒解析，否则整行会被丢弃。</p>
 */
public final class LyricParser {
    private static final Pattern TIME_TAG =
            Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");

    private LyricParser() {
    }

    public static List<LyricLine> parse(String lrc) {
        List<LyricLine> result = new ArrayList<>();
        if (lrc == null || lrc.isEmpty()) {
            return result;
        }
        for (String raw : lrc.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            Matcher tm = TIME_TAG.matcher(line);
            List<Long> times = new ArrayList<>();
            int lastEnd = 0;
            while (tm.find()) {
                int min = Integer.parseInt(tm.group(1));
                int sec = Integer.parseInt(tm.group(2));
                int ms = 0;
                if (tm.group(3) != null) {
                    String msStr = tm.group(3);
                    int v = Integer.parseInt(msStr);
                    if (msStr.length() == 1) {
                        ms = v * 100;
                    } else if (msStr.length() == 2) {
                        ms = v * 10;
                    } else {
                        ms = v;
                    }
                }
                times.add((min * 60L + sec) * 1000L + ms);
                lastEnd = tm.end();
            }
            if (!times.isEmpty()) {
                String text = line.substring(lastEnd).trim();
                if (text.isEmpty()) {
                    continue;
                }
                for (long t : times) {
                    result.add(new LyricLine(t, text));
                }
            }
        }
        Collections.sort(result, (a, b) -> Long.compare(a.time, b.time));
        // 合并同一时间戳的原词与翻译（原词在前，翻译紧跟）
        List<LyricLine> merged = new ArrayList<>();
        for (int i = 0; i < result.size(); i++) {
            LyricLine cur = result.get(i);
            if (i + 1 < result.size() && result.get(i + 1).time == cur.time) {
                merged.add(new LyricLine(cur.time, cur.text, result.get(i + 1).text));
                i++;
            } else {
                merged.add(cur);
            }
        }
        return merged;
    }
}
