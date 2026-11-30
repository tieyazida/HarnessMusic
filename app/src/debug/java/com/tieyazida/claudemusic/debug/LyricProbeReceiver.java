package com.tieyazida.claudemusic.debug;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.tieyazida.claudemusic.api.KugouApi;
import com.tieyazida.claudemusic.api.KuwoApi;
import com.tieyazida.claudemusic.api.LyricParser;
import com.tieyazida.claudemusic.api.LyricUtil;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.api.QQMusicApi;
import com.tieyazida.claudemusic.model.LyricLine;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.PlayerManager;

import java.util.List;

/**
 * 仅 Debug 包使用的歌词探针，方便在真机上通过 adb 验证各平台歌词链路，不影响正式包。
 *
 * <pre>
 * adb shell am broadcast -a com.tieyazida.claudemusic.DEBUG_LYRIC \
 *   --es source tx --es id 0039MnYb0qxYhV#F000 --es name 晴天 --es singer 周杰伦 --ei duration 269
 * </pre>
 */
public class LyricProbeReceiver extends BroadcastReceiver {

    private static final String TAG = "LyricProbe";

    @Override
    public void onReceive(Context context, Intent intent) {
        final String source = intent.getStringExtra("source");
        final String id = intent.getStringExtra("id");
        final String name = intent.getStringExtra("name");
        final String singer = intent.getStringExtra("singer");
        final int duration = intent.getIntExtra("duration", 0);
        final boolean play = intent.getBooleanExtra("play", false);
        new Thread(() -> {
            if (source == null || id == null) {
                probeSamples();
            } else {
                Song song = new Song(id, name, singer, "", duration, "", source);
                if (play) {
                    PlayerManager.init(context);
                    new Handler(Looper.getMainLooper())
                            .post(() -> PlayerManager.get().play(song));
                }
                probe(song);
            }
        }, "lyric-probe").start();
    }

    private static void probeSamples() {
        probe(new Song("0039MnYb0qxYhV#F000", "晴天", "周杰伦", "叶惠美", 269, "", "tx"));
        probe(new Song("b3a52a7a958bf0aed0ebfba2e9a818b7", "晴天", "周杰伦", "叶惠美", 269, "", "kg"));
        probe(new Song("228908", "晴天", "周杰伦", "叶惠美", 269, "", "kw"));
    }

    private static void probe(Song song) {
        String platform;
        try {
            switch (song.source) {
                case "tx":
                    platform = QQMusicApi.lyric(song.id);
                    break;
                case "kg":
                    platform = KugouApi.lyric(song.id, song.name, song.singer, song.duration);
                    break;
                case "kw":
                    platform = KuwoApi.lyric(song.id);
                    break;
                default:
                    platform = "";
            }
        } catch (Exception e) {
            platform = "ERROR " + e;
        }
        String engine;
        try {
            engine = MusicSourceEngine.getLyric(song);
        } catch (Exception e) {
            engine = "ERROR " + e;
        }
        List<LyricLine> parsed = LyricParser.parse(engine);
        int translated = 0;
        for (LyricLine line : parsed) {
            if (line.hasTranslation()) {
                translated++;
            }
        }
        Log.i(TAG, "source=" + song.source + " id=" + song.id
                + " platformLen=" + platform.length()
                + " engineLen=" + engine.length()
                + " hasTimed=" + LyricUtil.hasTimedLine(engine)
                + " lines=" + parsed.size()
                + " translated=" + translated
                + "\nplatform>>>\n" + head(platform)
                + "\nengine>>>\n" + head(engine));
    }

    private static String head(String s) {
        if (s == null) {
            return "null";
        }
        return s.length() <= 500 ? s : s.substring(0, 500);
    }
}
