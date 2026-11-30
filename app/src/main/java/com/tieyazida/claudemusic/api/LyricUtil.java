package com.tieyazida.claudemusic.api;

import android.util.Base64;

import com.tieyazida.claudemusic.model.LyricLine;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 歌词通用工具：各平台接口有的回明文 LRC、有的回 Base64（QQ/酷狗），
 * 这里统一解码，并把「原文 + 翻译」两份 LRC 按时间标签合并成一份。
 *
 * <p>时间标签同时兼容标准写法 {@code [mm:ss.SSS]} 和网易云用户上传的
 * {@code [mm:ss:SSS]}（毫秒分隔符是冒号）。后者在网易云曲库里并不少见，
 * 如果只认小数点，整首歌词会被解析器丢掉，只剩第一行还能显示。</p>
 */
public final class LyricUtil {

    private static final Pattern LRC_TAG =
            Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");

    private LyricUtil() {
    }

    /** 平台返回的歌词可能是 Base64；能解出 LRC 就返回解码结果，否则原样返回。 */
    public static String decodeMaybeBase64(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return "";
        }
        // 已经是明文 LRC / 纯文本，不做多余解码
        if (text.startsWith("[") || text.contains("\n") || text.contains("[00:")) {
            return text;
        }
        try {
            byte[] data = Base64.decode(text, Base64.DEFAULT);
            String decoded = new String(data, StandardCharsets.UTF_8);
            if (decoded.contains("[") && decoded.contains("]")) {
                return decoded;
            }
        } catch (Exception ignored) {
            // 不是 Base64，按明文处理
        }
        return text;
    }

    /** 是否含有可解析的带时间轴歌词。 */
    public static boolean hasTimedLine(String lrc) {
        if (lrc == null || lrc.isEmpty()) {
            return false;
        }
        return LRC_TAG.matcher(lrc).find();
    }

    /** 是否已经带了翻译（同一时间戳下紧跟一行不同文本）。 */
    public static boolean hasAnyTranslation(String lrc) {
        for (LyricLine line : LyricParser.parse(lrc)) {
            if (line.hasTranslation()) {
                return true;
            }
        }
        return false;
    }

    /** 合并原词与翻译：只接受时间戳完全相同的翻译行。 */
    public static String merge(String lrc, String tlrc) {
        return mergeInternal(lrc, tlrc, 0L);
    }

    /**
     * 合并原词与翻译，允许翻译时间戳与原文有几毫秒到几百毫秒的偏差。
     * 用于「酷狗/酷我原词 + 网易云翻译」这种跨平台组合。
     */
    public static String mergeWithTolerance(String lrc, String tlrc, long toleranceMs) {
        return mergeInternal(lrc, tlrc, Math.max(0L, toleranceMs), 0L);
    }

    /**
     * 跨平台合并：不同平台的 LRC 常整体相差半秒到两秒，先估一个整体偏移量，
     * 再按偏移后的时间戳对齐翻译，个别仍对不上的行再用原始时间戳兜底。
     */
    public static String mergeAligned(String lrc, String tlrc, long toleranceMs) {
        String base = lrc == null ? "" : lrc.trim();
        String trans = tlrc == null ? "" : tlrc.trim();
        if (base.isEmpty() || trans.isEmpty()
                || !hasTimedLine(base) || !hasTimedLine(trans)) {
            return base;
        }
        List<TimedText> originals = parseTimedLines(base);
        List<TimedText> translations = parseTimedLines(trans);
        if (originals.isEmpty() || translations.isEmpty()) {
            return base;
        }
        long offset = estimateOffset(originals, translations, Math.max(300L, toleranceMs));
        if (offset == Long.MIN_VALUE) {
            return base;
        }
        return mergeInternal(base, trans, Math.max(0L, toleranceMs), offset);
    }

    /**
     * 扫描 -2s ~ +2s 的偏移量，取能让最多行对上的那个。
     * 这样即使两个平台的歌词整体错开一秒多，也能正确贴合，而不是错行。
     */
    private static long estimateOffset(List<TimedText> originals,
                                       List<TimedText> translations, long toleranceMs) {
        long bestOffset = Long.MIN_VALUE;
        int bestCount = 0;
        for (long offset = -2000L; offset <= 2000L; offset += 50L) {
            int count = 0;
            for (TimedText original : originals) {
                if (nearest(translations, original.timeMs + offset, toleranceMs) != null) {
                    count++;
                }
            }
            if (count > bestCount
                    || (count == bestCount && Math.abs(offset) < Math.abs(bestOffset))) {
                bestCount = count;
                bestOffset = offset;
            }
        }
        int needed = Math.max(2, originals.size() / 4);
        return bestCount >= needed ? bestOffset : Long.MIN_VALUE;
    }

    private static String mergeInternal(String lrc, String tlrc, long toleranceMs) {
        return mergeInternal(lrc, tlrc, toleranceMs, 0L);
    }

    private static String mergeInternal(String lrc, String tlrc, long toleranceMs, long offsetMs) {
        String base = lrc == null ? "" : lrc.trim();
        String trans = tlrc == null ? "" : tlrc.trim();
        if (base.isEmpty()) {
            return trans;
        }
        if (trans.isEmpty() || !hasTimedLine(base) || !hasTimedLine(trans)) {
            return base;
        }

        List<TimedText> translations = parseTimedLines(trans);
        if (translations.isEmpty()) {
            return base;
        }

        StringBuilder sb = new StringBuilder(base.length() + trans.length());
        int matched = 0;
        for (String raw : base.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            sb.append(line).append('\n');
            List<Tag> tags = parseTags(line);
            if (tags.isEmpty()) {
                continue;
            }
            String text = line.substring(tags.get(tags.size() - 1).end).trim();
            if (text.isEmpty()) {
                continue;
            }
            TimedText tr = nearest(translations, tags.get(0).timeMs + offsetMs, toleranceMs);
            // 整体偏移仍对不上时（个别行的时间轴不同步），再用原始时间戳试一次
            if ((tr == null || isNoiseTranslation(tr.text, text)) && offsetMs != 0) {
                TimedText direct = nearest(translations, tags.get(0).timeMs, 250L);
                if (direct != null && !isNoiseTranslation(direct.text, text)) {
                    tr = direct;
                }
            }
            if (tr == null || isNoiseTranslation(tr.text, text)) {
                continue;
            }
            // 一行可能有多个时间标签，每个时间点都要补一条同时间的翻译
            for (Tag tag : tags) {
                sb.append(tag.raw).append(tr.text).append('\n');
            }
            matched++;
        }
        return matched == 0 ? base : sb.toString();
    }

    private static List<TimedText> parseTimedLines(String lrc) {
        List<TimedText> list = new ArrayList<>();
        for (String raw : lrc.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            List<Tag> tags = parseTags(line);
            if (tags.isEmpty()) {
                continue;
            }
            String text = line.substring(tags.get(tags.size() - 1).end).trim();
            if (text.isEmpty()) {
                continue;
            }
            for (Tag tag : tags) {
                list.add(new TimedText(tag.timeMs, text));
            }
        }
        list.sort((a, b) -> Long.compare(a.timeMs, b.timeMs));
        return list;
    }

    private static List<Tag> parseTags(String line) {
        List<Tag> tags = new ArrayList<>();
        Matcher m = LRC_TAG.matcher(line);
        while (m.find()) {
            tags.add(new Tag(m.group(), tagToMillis(m), m.end()));
        }
        return tags;
    }

    private static long tagToMillis(Matcher m) {
        int min = Integer.parseInt(m.group(1));
        int sec = Integer.parseInt(m.group(2));
        int ms = 0;
        if (m.group(3) != null) {
            String frac = m.group(3);
            int v = Integer.parseInt(frac);
            if (frac.length() == 1) {
                ms = v * 100;
            } else if (frac.length() == 2) {
                ms = v * 10;
            } else {
                ms = v;
            }
        }
        return (min * 60L + sec) * 1000L + ms;
    }

    private static TimedText nearest(List<TimedText> list, long timeMs, long toleranceMs) {
        TimedText best = null;
        long bestDiff = Long.MAX_VALUE;
        for (TimedText t : list) {
            long diff = Math.abs(t.timeMs - timeMs);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = t;
            }
        }
        if (best == null) {
            return null;
        }
        if (toleranceMs <= 0 ? bestDiff != 0 : bestDiff > toleranceMs) {
            return null;
        }
        return best;
    }

    /** 过滤 QQ 的「//」、翻译版权声明，以及和原文一模一样的「翻译」。 */
    private static boolean isNoiseTranslation(String text, String original) {
        String t = text.trim();
        if (t.isEmpty()) {
            return true;
        }
        if (t.matches("[\\s/／\\\\\\-—_=*·.。…:：;；,，!！?？~～]+")) {
            return true;
        }
        if (t.contains("翻译作品") && t.contains("著作权")) {
            return true;
        }
        return normalizeForCompare(t).equals(normalizeForCompare(original));
    }

    private static String normalizeForCompare(String s) {
        return s.toLowerCase(Locale.US).replaceAll("[\\s\\p{Punct}，。！？：；、]", "");
    }

    /** 毫秒 → {@code [mm:ss.SSS]}。 */
    public static String formatTag(long ms) {
        if (ms < 0) {
            ms = 0;
        }
        long min = ms / 60000L;
        long sec = (ms % 60000L) / 1000L;
        long milli = ms % 1000L;
        return String.format(Locale.US, "[%02d:%02d.%03d]", min, sec, milli);
    }

    private static final class Tag {
        final String raw;
        final long timeMs;
        final int end;

        Tag(String raw, long timeMs, int end) {
            this.raw = raw;
            this.timeMs = timeMs;
            this.end = end;
        }
    }

    private static final class TimedText {
        final long timeMs;
        final String text;

        TimedText(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }
}
