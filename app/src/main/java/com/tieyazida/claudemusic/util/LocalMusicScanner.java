package com.tieyazida.claudemusic.util;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import com.tieyazida.claudemusic.model.Song;

import java.util.ArrayList;
import java.util.List;

/**
 * 扫描设备本地音乐（MediaStore）。
 */
public final class LocalMusicScanner {
    private LocalMusicScanner() {
    }

    public static List<Song> scan(Context context) {
        List<Song> list = new ArrayList<>();
        ContentResolver cr = context.getContentResolver();
        Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ALBUM_ID
        };
        String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0";
        String sortOrder = MediaStore.Audio.Media.TITLE + " ASC";
        Cursor c = null;
        try {
            c = cr.query(collection, projection, selection, null, sortOrder);
            if (c == null) {
                return list;
            }
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String title = c.getString(1);
                if (title == null || title.isEmpty()) {
                    title = "未知歌曲";
                }
                String artist = c.getString(2);
                String album = c.getString(3);
                long durationMs = c.getLong(4);
                long albumId = c.getLong(5);

                Uri contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);

                Song s = new Song();
                s.id = String.valueOf(id);
                s.name = title;
                s.singer = artist == null ? "未知歌手" : artist;
                s.album = album == null ? "" : album;
                s.duration = (int) (durationMs / 1000);
                s.localUri = contentUri.toString();
                s.source = "local";
                s.pic = "content://media/external/audio/albumart/" + albumId;
                list.add(s);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return list;
    }
}
