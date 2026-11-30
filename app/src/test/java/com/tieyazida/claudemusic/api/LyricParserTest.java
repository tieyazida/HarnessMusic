package com.tieyazida.claudemusic.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.tieyazida.claudemusic.model.LyricLine;

import org.junit.Test;

import java.util.List;

/** LRC 解析回归测试，重点覆盖网易云用户上传的 {@code [mm:ss:SSS]} 写法。 */
public class LyricParserTest {

    @Test
    public void parsesColonMilliseconds() {
        List<LyricLine> lines = LyricParser.parse(
                "[00:00.000] 作词 : Y C K\n"
                        + "[00:20:170]A mother****er on the westside of Fresno screams\n"
                        + "[01:03:360]See my face know I'm just bad news");
        assertEquals(3, lines.size());
        assertEquals(0L, lines.get(0).time);
        assertEquals(20170L, lines.get(1).time);
        assertEquals(63360L, lines.get(2).time);
        assertEquals("A mother****er on the westside of Fresno screams", lines.get(1).text);
    }

    @Test
    public void parsesStandardAndShortTags() {
        List<LyricLine> lines = LyricParser.parse(
                "[00:20]short\n[00:21.5]one-digit\n[00:22.17]two-digit\n[00:23.170]three-digit");
        assertEquals(4, lines.size());
        assertEquals(20000L, lines.get(0).time);
        assertEquals(21500L, lines.get(1).time);
        assertEquals(22170L, lines.get(2).time);
        assertEquals(23170L, lines.get(3).time);
    }

    @Test
    public void mergesSameTimestampTranslation() {
        List<LyricLine> lines = LyricParser.parse(
                "[00:10.00]hello\n[00:10.00]你好\n[00:12.00]world");
        assertEquals(2, lines.size());
        assertEquals("hello", lines.get(0).text);
        assertEquals("你好", lines.get(0).translation);
        assertFalse(lines.get(1).hasTranslation());
    }

    @Test
    public void dropsMetadataButKeepsLyrics() {
        List<LyricLine> lines = LyricParser.parse(
                "[ti:Bad News]\n[ar:YCK]\n[by:someone]\n[00:20:170]real line");
        assertEquals(1, lines.size());
        assertEquals(20170L, lines.get(0).time);
        assertTrue(lines.get(0).text.contains("real line"));
    }
}
