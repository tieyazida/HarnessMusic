package com.tieyazida.claudemusic.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 歌词合并/时间标签工具测试。 */
public class LyricUtilTest {

    @Test
    public void hasTimedLineSupportsColonMilliseconds() {
        assertTrue(LyricUtil.hasTimedLine("[00:20:170]hello"));
        assertTrue(LyricUtil.hasTimedLine("[00:20.170]hello"));
        assertTrue(LyricUtil.hasTimedLine("[00:20]hello"));
        assertFalse(LyricUtil.hasTimedLine("[ti:hello]"));
        assertFalse(LyricUtil.hasTimedLine("plain text"));
    }

    @Test
    public void mergeColonTags() {
        String merged = LyricUtil.merge(
                "[00:20:170]hello\n[00:23:210]world",
                "[00:20:170]你好\n[00:23:210]世界");
        assertTrue(LyricUtil.hasAnyTranslation(merged));
        assertTrue(merged.contains("[00:20:170]hello"));
        assertTrue(merged.contains("[00:20:170]你好"));
        assertTrue(merged.contains("[00:23:210]世界"));
    }

    @Test
    public void mergeWithToleranceAlignsDifferentPrecision() {
        String merged = LyricUtil.mergeWithTolerance(
                "[00:11.39]If you wanna party with somebody\n[00:14.65]Who might know",
                "[00:11.368]如果你想与别人尽情狂欢\n[00:14.621]谁又知道他光环下的恶魔",
                500L);
        assertTrue(LyricUtil.hasAnyTranslation(merged));
        assertTrue(merged.contains("如果你想与别人尽情狂欢"));
        assertTrue(merged.contains("谁又知道他光环下的恶魔"));
    }

    @Test
    public void mergeAlignedFixesPlatformOffset() {
        String merged = LyricUtil.mergeAligned(
                "[00:17.15]I remember tears streaming down your face\n"
                        + "[00:20.33]When I said I'll never let you go\n"
                        + "[00:22.51]When all those shadows almost killed your light",
                "[00:16.130]我依稀记得你的泪珠顺颊而下\n"
                        + "[00:19.240]当我承诺着 将伴你终生\n"
                        + "[00:22.630]当层叠的阴影 遮蔽了你的光亮",
                400L);
        assertTrue(LyricUtil.hasAnyTranslation(merged));
        assertTrue(merged.contains("我依稀记得你的泪珠顺颊而下"));
        assertTrue(merged.contains("当我承诺着 将伴你终生"));
        assertTrue(merged.contains("当层叠的阴影 遮蔽了你的光亮"));
    }

    @Test
    public void mergeSkipsNoiseTranslations() {
        String merged = LyricUtil.mergeWithTolerance(
                "[00:00.00]Patient Zero - Taylor Swift\n[00:11.39]hello",
                "[00:00.00]TME享有本翻译作品的著作权\n[00:11.39]//",
                500L);
        assertFalse(LyricUtil.hasAnyTranslation(merged));
        assertEquals(2, merged.split("\\n").length);
    }

    @Test
    public void mergeSkipsSameText() {
        String merged = LyricUtil.merge("[00:10.00]hello", "[00:10.00]hello");
        assertFalse(LyricUtil.hasAnyTranslation(merged));
    }

    @Test
    public void formatTagKeepsMilliseconds() {
        assertEquals("[00:11.368]", LyricUtil.formatTag(11368L));
        assertEquals("[01:03.360]", LyricUtil.formatTag(63360L));
    }
}
