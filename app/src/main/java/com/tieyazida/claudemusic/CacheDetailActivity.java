package com.tieyazida.claudemusic;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.tabs.TabLayout;
import com.tieyazida.claudemusic.adapter.CacheAudioAdapter;
import com.tieyazida.claudemusic.adapter.CacheImageAdapter;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.EdgeToEdge;
import com.tieyazida.claudemusic.util.ImageLoader;
import com.tieyazida.claudemusic.util.TaskRunner;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 详细清理缓存：逐张选择图片缓存、逐首选择音频缓存后删除。
 */
public class CacheDetailActivity extends AppCompatActivity {

    private CacheImageAdapter imageAdapter;
    private CacheAudioAdapter audioAdapter;
    private List<CacheImageAdapter.Item> imageItems = new ArrayList<>();
    private List<CacheAudioAdapter.Item> audioItems = new ArrayList<>();

    private RecyclerView imageList;
    private RecyclerView audioList;
    private View loading;
    private TextView empty;
    private TextView selectAll;
    private TextView selectedCount;
    private TextView deleteBtn;
    private TabLayout tabs;
    private boolean showingImages = true;
    private boolean loadingData = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_cache_detail);
        EdgeToEdge.applyPadding(this);

        imageList = findViewById(R.id.cache_image_list);
        audioList = findViewById(R.id.cache_audio_list);
        loading = findViewById(R.id.cache_loading);
        empty = findViewById(R.id.cache_empty);
        selectAll = findViewById(R.id.cache_select_all);
        selectedCount = findViewById(R.id.cache_selected_count);
        deleteBtn = findViewById(R.id.cache_delete_selected);
        tabs = findViewById(R.id.cache_tabs);

        findViewById(R.id.cache_back).setOnClickListener(v -> finish());

        imageAdapter = new CacheImageAdapter(this::onSelectionChanged);
        audioAdapter = new CacheAudioAdapter(this::onSelectionChanged);
        imageList.setLayoutManager(new GridLayoutManager(this, 3));
        imageList.setAdapter(imageAdapter);
        audioList.setLayoutManager(new LinearLayoutManager(this));
        audioList.setAdapter(audioAdapter);

        tabs.addTab(tabs.newTab().setText(R.string.cache_image));
        tabs.addTab(tabs.newTab().setText(R.string.cache_audio));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                showingImages = tab.getPosition() == 0;
                updateContent();
                updateSelectionUi();
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });

        selectAll.setOnClickListener(v -> toggleSelectAll());
        deleteBtn.setOnClickListener(v -> confirmDelete());
        loadData();
    }

    private void loadData() {
        loadingData = true;
        updateContent();
        updateSelectionUi();
        final Context app = getApplicationContext();
        final List<Song> queue = new ArrayList<>(PlayerManager.get().getPlaylist());

        TaskRunner.run(() -> {
            Map<String, Song> songs = buildSongIndex(app, queue);
            List<CacheImageAdapter.Item> images = scanImages(app);
            List<CacheAudioAdapter.Item> audios = scanAudio(app, songs);
            TaskRunner.runOnMain(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                imageAdapter.setItems(images);
                audioAdapter.setItems(audios);
                imageItems = imageAdapter.getItems();
                audioItems = audioAdapter.getItems();
                loadingData = false;
                updateTabs();
                updateContent();
                updateSelectionUi();
            });
        });
    }

    /** 音频缓存文件名是歌曲 ID，用本地库把 ID 还原成歌名/歌手。 */
    private static Map<String, Song> buildSongIndex(Context app, List<Song> queue) {
        List<Song> all = new ArrayList<>();
        if (queue != null) {
            all.addAll(queue);
        }
        LibraryStore store = LibraryStore.get(app);
        all.addAll(store.getFavorites());
        all.addAll(store.getHistory());
        Map<String, List<Song>> playlists = store.getPlaylistsSnapshot();
        if (playlists != null) {
            for (List<Song> list : playlists.values()) {
                if (list != null) {
                    all.addAll(list);
                }
            }
        }
        Map<String, Song> map = new HashMap<>();
        for (Song song : all) {
            if (song != null && song.id != null && !song.id.isEmpty()) {
                map.put(song.id, song);
            }
        }
        return map;
    }

    private static List<CacheImageAdapter.Item> scanImages(Context app) {
        List<CacheImageAdapter.Item> list = new ArrayList<>();
        File dir = new File(app.getCacheDir(), "images");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file == null || !file.isFile() || file.length() <= 0
                        || file.getName().endsWith(".tmp")) {
                    continue;
                }
                list.add(new CacheImageAdapter.Item(file, file.length()));
            }
        }
        Collections.sort(list, (a, b) ->
                Long.compare(b.file.lastModified(), a.file.lastModified()));
        return list;
    }

    private static List<CacheAudioAdapter.Item> scanAudio(Context app, Map<String, Song> songs) {
        List<CacheAudioAdapter.Item> list = new ArrayList<>();
        File dir = new File(app.getCacheDir(), "audio");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file == null || !file.isFile() || file.length() <= 0
                        || file.getName().endsWith(".tmp")) {
                    continue;
                }
                String name = file.getName();
                int dot = name.lastIndexOf('.');
                String id = dot > 0 ? name.substring(0, dot) : name;
                Song song = songs.get(id);
                String title = song == null ? null : song.name;
                String singer = song == null ? null : song.singer;
                if (title == null || title.isEmpty()) {
                    String[] tags = readTags(file);
                    if (tags != null) {
                        title = tags[0];
                        singer = tags[1];
                    }
                }
                if (title == null || title.isEmpty()) {
                    title = app.getString(R.string.cache_unknown_song);
                }
                list.add(new CacheAudioAdapter.Item(file, title,
                        singer == null ? "" : singer, file.length()));
            }
        }
        Collections.sort(list, (a, b) ->
                Long.compare(b.file.lastModified(), a.file.lastModified()));
        return list;
    }

    private static String[] readTags(File file) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            String title = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_TITLE);
            String artist = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_ARTIST);
            return new String[]{title, artist};
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void updateTabs() {
        TabLayout.Tab imageTab = tabs.getTabAt(0);
        if (imageTab != null) {
            imageTab.setText(getString(R.string.cache_tab_count,
                    getString(R.string.cache_image), imageItems.size()));
        }
        TabLayout.Tab audioTab = tabs.getTabAt(1);
        if (audioTab != null) {
            audioTab.setText(getString(R.string.cache_tab_count,
                    getString(R.string.cache_audio), audioItems.size()));
        }
    }

    private void updateContent() {
        if (loadingData) {
            loading.setVisibility(View.VISIBLE);
            imageList.setVisibility(View.GONE);
            audioList.setVisibility(View.GONE);
            empty.setVisibility(View.GONE);
            return;
        }
        loading.setVisibility(View.GONE);
        imageList.setVisibility(showingImages ? View.VISIBLE : View.GONE);
        audioList.setVisibility(showingImages ? View.GONE : View.VISIBLE);
        boolean noData = showingImages ? imageItems.isEmpty() : audioItems.isEmpty();
        empty.setVisibility(noData ? View.VISIBLE : View.GONE);
        empty.setText(showingImages ? R.string.cache_empty_images : R.string.cache_empty_audio);
    }

    private void updateSelectionUi() {
        int count = imageAdapter.getSelectedCount() + audioAdapter.getSelectedCount();
        selectedCount.setText(getString(R.string.cache_selected_count, count));
        boolean hasSelection = count > 0;
        deleteBtn.setEnabled(hasSelection);
        deleteBtn.setAlpha(hasSelection ? 1f : 0.4f);

        int total = showingImages ? imageAdapter.getItemCount() : audioAdapter.getItemCount();
        boolean all = showingImages ? imageAdapter.allSelected() : audioAdapter.allSelected();
        selectAll.setText(all && total > 0
                ? R.string.cache_select_none : R.string.cache_select_all);
        selectAll.setEnabled(total > 0);
        selectAll.setAlpha(total > 0 ? 1f : 0.4f);
    }

    private void onSelectionChanged() {
        updateSelectionUi();
    }

    private void toggleSelectAll() {
        if (showingImages) {
            imageAdapter.selectAll(!imageAdapter.allSelected());
        } else {
            audioAdapter.selectAll(!audioAdapter.allSelected());
        }
        updateSelectionUi();
    }

    private void confirmDelete() {
        int count = imageAdapter.getSelectedCount() + audioAdapter.getSelectedCount();
        if (count <= 0) {
            Toast.makeText(this, R.string.cache_select_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.cache_detail)
                .setMessage(getString(R.string.cache_delete_confirm, count))
                .setPositiveButton(R.string.delete, (dialog, which) -> deleteSelected())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void deleteSelected() {
        final List<CacheImageAdapter.Item> imagesToDelete = new ArrayList<>();
        final List<CacheAudioAdapter.Item> audioToDelete = new ArrayList<>();
        final Set<File> selectedFiles = new HashSet<>();
        for (CacheImageAdapter.Item item : imageItems) {
            if (item.selected) {
                imagesToDelete.add(item);
                selectedFiles.add(item.file);
            }
        }
        for (CacheAudioAdapter.Item item : audioItems) {
            if (item.selected) {
                audioToDelete.add(item);
                selectedFiles.add(item.file);
            }
        }
        if (selectedFiles.isEmpty()) {
            return;
        }
        deleteBtn.setEnabled(false);
        deleteBtn.setAlpha(0.4f);
        TaskRunner.run(() -> {
            int deleted = 0;
            for (CacheImageAdapter.Item item : imagesToDelete) {
                if (item.file.delete()) {
                    deleted++;
                }
            }
            for (CacheAudioAdapter.Item item : audioToDelete) {
                if (item.file.delete()) {
                    deleted++;
                }
            }
            if (!imagesToDelete.isEmpty()) {
                ImageLoader.clearMemoryCache();
            }
            final int deletedCount = deleted;
            TaskRunner.runOnMain(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                for (Iterator<CacheImageAdapter.Item> it = imageItems.iterator(); it.hasNext(); ) {
                    CacheImageAdapter.Item item = it.next();
                    if (selectedFiles.contains(item.file) && !item.file.exists()) {
                        it.remove();
                    }
                }
                for (Iterator<CacheAudioAdapter.Item> it = audioItems.iterator(); it.hasNext(); ) {
                    CacheAudioAdapter.Item item = it.next();
                    if (selectedFiles.contains(item.file) && !item.file.exists()) {
                        it.remove();
                    }
                }
                imageAdapter.notifyDataSetChanged();
                audioAdapter.notifyDataSetChanged();
                updateTabs();
                updateContent();
                updateSelectionUi();
                Toast.makeText(CacheDetailActivity.this,
                        getString(R.string.cache_deleted, deletedCount),
                        Toast.LENGTH_SHORT).show();
            });
        });
    }
}
