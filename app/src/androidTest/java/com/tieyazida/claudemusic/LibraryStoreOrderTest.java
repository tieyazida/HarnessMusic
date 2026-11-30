package com.tieyazida.claudemusic;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** 校验「收藏到歌单」把新歌放到第 1 位。 */
@RunWith(AndroidJUnit4.class)
public class LibraryStoreOrderTest {

    @Test
    public void newSongGoesToPlaylistTop() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        LibraryStore store = LibraryStore.get(context);
        String name = "__test_order__";
        store.deletePlaylist(name);
        store.createPlaylist(name);
        try {
            store.addSongToPlaylist(name, new Song("1", "A", "singer", "album", 180, "", "wy"));
            store.addSongToPlaylist(name, new Song("2", "B", "singer", "album", 180, "", "wy"));
            List<Song> list = store.getPlaylistSongs(name);
            assertEquals(2, list.size());
            assertEquals("B", list.get(0).name);
            assertEquals("A", list.get(1).name);
        } finally {
            store.deletePlaylist(name);
        }
    }
}
