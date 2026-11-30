package com.tieyazida.claudemusic;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.util.Log;

import com.tieyazida.claudemusic.api.KugouApi;
import com.tieyazida.claudemusic.api.KuwoApi;
import com.tieyazida.claudemusic.api.LyricParser;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.api.QQMusicApi;
import com.tieyazida.claudemusic.model.LyricLine;
import com.tieyazida.claudemusic.model.Song;

import org.junit.Test;

import java.util.List;

/**
 * 真机/模拟器上的歌词接口冒烟测试：直接请求 QQ / 酷狗 / 酷我，避免被跨源兜底掩盖。
 */
public class LyricFetchTest {

    private static final String TAG = "LyricFetchTest";

    @Test
    public void qqLyric() {
        String lrc = QQMusicApi.lyric("0039MnYb0qxYhV#F000");
        Log.i(TAG, "QQ 歌词长度=" + lrc.length() + "\n" + head(lrc));
        assertTrue("QQ 歌词为空", lrc.length() > 0);
        assertTrue("QQ 歌词无时间轴", lrc.contains("[00:"));
    }

    @Test
    public void kugouLyric() {
        String lrc = KugouApi.lyric("b3a52a7a958bf0aed0ebfba2e9a818b7",
                "晴天", "周杰伦", 269);
        Log.i(TAG, "酷狗歌词长度=" + lrc.length() + "\n" + head(lrc));
        assertTrue("酷狗歌词为空", lrc.length() > 0);
        assertTrue("酷狗歌词无时间轴", lrc.contains("[00:"));
    }

    @Test
    public void kuwoLyric() {
        String lrc = KuwoApi.lyric("228908");
        Log.i(TAG, "酷我歌词长度=" + lrc.length() + "\n" + head(lrc));
        assertTrue("酷我歌词为空", lrc.length() > 0);
        assertTrue("酷我歌词无时间轴", lrc.contains("[00:"));
    }

    @Test
    public void engineDispatchAllSources() throws Exception {
        Song tx = new Song("0039MnYb0qxYhV#F000", "晴天", "周杰伦", "叶惠美", 269, "", "tx");
        Song kg = new Song("b3a52a7a958bf0aed0ebfba2e9a818b7", "晴天", "周杰伦", "叶惠美", 269, "", "kg");
        Song kw = new Song("228908", "晴天", "周杰伦", "叶惠美", 269, "", "kw");

        String txLrc = MusicSourceEngine.getLyric(tx);
        String kgLrc = MusicSourceEngine.getLyric(kg);
        String kwLrc = MusicSourceEngine.getLyric(kw);
        Log.i(TAG, "engine tx=" + txLrc.length() + " kg=" + kgLrc.length() + " kw=" + kwLrc.length());
        assertFalse("tx 歌词为空", txLrc.isEmpty());
        assertFalse("kg 歌词为空", kgLrc.isEmpty());
        assertFalse("kw 歌词为空", kwLrc.isEmpty());
    }

    /** 回归：Bad News 的网易云歌词用 [mm:ss:SSS] 时间标签，不能被整首丢掉。 */
    @Test
    public void badNewsKeepsColonTimelineAndTranslation() throws Exception {
        Song song = new Song("1948606963", "Bad News", "YCK", "Image", 211, "", "wy");
        String lrc = MusicSourceEngine.getLyric(song);
        List<LyricLine> lines = LyricParser.parse(lrc);
        assertTrue("Bad News 歌词行数过少", lines.size() > 20);
        Log.i(TAG, "Bad News 行数=" + lines.size() + " 首行=" + lines.get(0).text);
        assertTrue("Bad News 没有翻译", hasTranslation(lines));
    }

    /** 回归：酷狗自身不带翻译时，应从网易云同曲补齐。 */
    @Test
    public void kugouGetsNeteaseTranslation() throws Exception {
        Song song = new Song("914ED309A1C303376272263DBA2B5144",
                "Patient Zero", "Taylor Swift", "", 225, "", "kg");
        String lrc = MusicSourceEngine.getLyric(song);
        List<LyricLine> lines = LyricParser.parse(lrc);
        Log.i(TAG, "Patient Zero 行数=" + lines.size());
        assertTrue("酷狗歌词行数过少", lines.size() > 20);
        assertTrue("酷狗歌词没有翻译", hasTranslation(lines));
    }

    private static boolean hasTranslation(List<LyricLine> lines) {
        for (LyricLine line : lines) {
            if (line.hasTranslation()) {
                return true;
            }
        }
        return false;
    }

    private static String head(String lrc) {
        if (lrc == null || lrc.isEmpty()) {
            return "";
        }
        int end = Math.min(lrc.length(), 300);
        return lrc.substring(0, end);
    }
}
