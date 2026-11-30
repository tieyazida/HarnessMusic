package com.tieyazida.claudemusic.api;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 跨源歌词匹配测试：宁可不匹配，也不能把同名不同曲的歌词贴过来。 */
public class LyricMatchTest {

    @Test
    public void titleMatchesIgnoresBracketSuffix() {
        assertTrue(LyricMatch.titleMatches("Bad News (Live)", "Bad News"));
        assertTrue(LyricMatch.titleMatches("Patient Zero", "Patient Zero"));
        assertFalse(LyricMatch.titleMatches("Bad News", "Good News"));
        assertFalse(LyricMatch.titleMatches("Bad News Live in Tokyo", "Bad News"));
    }

    @Test
    public void titleMatchesNormalizesAmpersandAndAnd() {
        assertTrue(LyricMatch.titleMatches("Safe & Sound", "Safe and Sound"));
        assertTrue(LyricMatch.titleMatches("Rock + Roll", "Rock and Roll"));
    }

    @Test
    public void artistMatchesMultipleNames() {
        assertTrue(LyricMatch.artistMatches("Taylor Swift", "Taylor Swift"));
        assertTrue(LyricMatch.artistMatches("New Hope Club / Danna Paola", "Danna Paola"));
        assertTrue(LyricMatch.artistMatches("BoyWithUke & mxmtoon", "mxmtoon"));
        assertFalse(LyricMatch.artistMatches("YCK", "Taylor Swift"));
        assertFalse(LyricMatch.artistMatches("", "YCK"));
    }

    @Test
    public void splitArtistsNormalizesSeparators() {
        assertTrue(LyricMatch.splitArtists("K/DA、田小娟 & Bea Miller")
                .contains("bea miller".replace(" ", "")));
        assertTrue(LyricMatch.splitArtists("A feat. B").contains("b"));
    }
}
