package com.tieyazida.claudemusic.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 歌词跨源匹配工具。
 *
 * <p>跨源找歌词/翻译时，最怕「同名不同曲」：例如两首歌都叫 {@code Bad News}，
 * 但歌手和时长完全不同。这里只做保守匹配：歌名归一化后比较，歌手按分隔符拆开
 * 逐个比对，时长由调用方再校验。</p>
 */
public final class LyricMatch {

    private LyricMatch() {
    }

    /** 去掉括号补语、feat. 段和标点，得到用于比较的歌名。 */
    public static String normalizeTitle(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.toLowerCase(Locale.US);
        s = s.replaceAll("[（(\\[【].*?[）)\\]】]", "");
        s = s.replaceAll("(?i)\\b(feat|ft|featuring)\\b\\.?.*$", "");
        // 「&」「+」与「and」在不同平台写法不一致，先统一再比较
        s = s.replace("&", " and ").replace("＋", " and ").replace("+", " and ");
        s = s.replaceAll("[\\s\\-_/.·'\"!?,，。！？：:；;、&+＋]", "");
        return s.trim();
    }

    /**
     * 歌名是否匹配。优先完全相等；只有双方都不算短、长度差很小时才允许包含，
     * 避免「Bad News」把「Bad News Live in Tokyo」之类的另一版本文本匹配进来。
     */
    public static boolean titleMatches(String candidate, String wanted) {
        String a = normalizeTitle(candidate);
        String b = normalizeTitle(wanted);
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if (a.equals(b)) {
            return true;
        }
        int shorter = Math.min(a.length(), b.length());
        int longer = Math.max(a.length(), b.length());
        if (shorter < 3) {
            return false;
        }
        if (longer - shorter > Math.max(2, shorter / 3)) {
            return false;
        }
        return a.contains(b) || b.contains(a);
    }

    /** 歌手是否匹配：任一方括号里的多个歌手有一个对得上即可。 */
    public static boolean artistMatches(String wanted, String got) {
        List<String> a = splitArtists(wanted);
        List<String> b = splitArtists(got);
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        for (String x : a) {
            for (String y : b) {
                if (x.equals(y)) {
                    return true;
                }
                if (x.length() >= 4 && y.length() >= 4
                        && Math.abs(x.length() - y.length()) <= 2
                        && (x.contains(y) || y.contains(x))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 把「A / B、C & D」这类多歌手字符串拆成归一化后的名字。 */
    public static List<String> splitArtists(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        String s = raw.toLowerCase(Locale.US);
        s = s.replaceAll("[（(\\[【].*?[）)\\]】]", "");
        s = s.replaceAll("(?i)\\b(feat|ft|featuring|with)\\b\\.?", "/");
        for (String part : s.split("[/,，、&;；+＋|]")) {
            String name = part.replaceAll("[\\s\\-_/.·'\"!?,，。！？：:；;、&+＋]", "").trim();
            if (!name.isEmpty() && !out.contains(name)) {
                out.add(name);
            }
        }
        return out;
    }
}
