package com.tieyazida.claudemusic;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import com.tieyazida.claudemusic.adapter.SongAdapter;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.EdgeToEdge;
import com.tieyazida.claudemusic.util.ImageLoader;
import com.tieyazida.claudemusic.util.LocalMusicScanner;
import com.tieyazida.claudemusic.util.TaskRunner;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SongListActivity extends AppCompatActivity {

    public static final String TYPE_FAVORITE = "favorite";
    public static final String TYPE_HISTORY = "history";
    public static final String TYPE_LOCAL = "local";
    public static final String TYPE_PLAYLIST = "playlist";
    public static final String TYPE_DOWNLOAD = "download";
    private static final String EXTRA_TYPE = "type";
    private static final String EXTRA_PLAYLIST_NAME = "playlist_name";

    public static Intent intent(Context c, String type) {
        return new Intent(c, SongListActivity.class).putExtra(EXTRA_TYPE, type);
    }

    public static Intent playlistIntent(Context c, String name) {
        return new Intent(c, SongListActivity.class)
                .putExtra(EXTRA_TYPE, TYPE_PLAYLIST)
                .putExtra(EXTRA_PLAYLIST_NAME, name);
    }

    private LibraryStore store;
    private SongAdapter adapter;
    private RecyclerView recycler;
    private TextView empty;
    private TextView playAll;
    private TextView reimport;
    private TextView multiSelect;
    private TextView batchDownload;
    private TextView batchRemove;
    private EditText searchInput;
    private ImageView searchClear;
    private ImageView backTop;
    private ImageView locateCurrent;
    private PlaylistScrollBar scrollBar;
    private List<Song> data = new ArrayList<>();
    private String emptyHint = "";
    private String query = "";
    private boolean isFavorite;
    private String type;
    private String playlistName;

    /** 下载列表变化时即时刷新（删除下载后不用退出页面）。 */
    private final LibraryStore.DownloadsListener downloadsListener = () -> runOnUiThread(this::reload);

    private final ActivityResultLauncher<String> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    scanLocal();
                } else {
                    Toast.makeText(this, R.string.need_permission, Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_song_list);
        EdgeToEdge.applyPadding(this);

        type = getIntent().getStringExtra(EXTRA_TYPE);
        isFavorite = TYPE_FAVORITE.equals(type);
        playlistName = getIntent().getStringExtra(EXTRA_PLAYLIST_NAME);
        store = LibraryStore.get(this);

        TextView title = findViewById(R.id.list_title);
        empty = findViewById(R.id.list_empty);
        playAll = findViewById(R.id.list_play_all);
        reimport = findViewById(R.id.list_reimport);
        multiSelect = findViewById(R.id.list_multi);
        batchDownload = findViewById(R.id.list_batch_download);
        batchRemove = findViewById(R.id.list_batch_remove);
        searchInput = findViewById(R.id.list_search);
        searchClear = findViewById(R.id.list_search_clear);
        backTop = findViewById(R.id.list_back_top);
        locateCurrent = findViewById(R.id.list_locate);
        scrollBar = findViewById(R.id.list_scrollbar);

        if (TYPE_LOCAL.equals(type)) {
            title.setText(R.string.local_music);
            empty.setText(R.string.empty_local);
        } else if (TYPE_DOWNLOAD.equals(type)) {
            title.setText(R.string.download_music);
            empty.setText(R.string.empty_download);
        } else if (TYPE_PLAYLIST.equals(type)) {
            title.setText(playlistName == null ? getString(R.string.my_playlist) : playlistName);
            empty.setText(R.string.empty_favorite);
        } else {
            title.setText(isFavorite ? R.string.my_favorite : R.string.recent_play);
            empty.setText(isFavorite ? R.string.empty_favorite : R.string.empty_history);
        }

        emptyHint = empty.getText().toString();

        findViewById(R.id.list_back).setOnClickListener(v -> finish());

        recycler = findViewById(R.id.list_recycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new SongAdapter(this, new SongAdapter.OnSongAction() {
            @Override
            public void onPlay(List<Song> list, int position) {
                if (list == null || position < 0 || position >= list.size()) {
                    return;
                }
                // 搜索时点击的是过滤后的列表，播放队列仍然使用完整歌单，避免只播放搜索结果。
                Song picked = list.get(position);
                int fullIndex = indexOfSong(data, picked);
                if (fullIndex >= 0) {
                    PlayerManager.get().playList(data, fullIndex);
                } else {
                    PlayerManager.get().playList(list, position);
                }
            }

            @Override
            public void onFavoriteChanged(Song song, boolean nowFavorite) {
                if (isFavorite && !nowFavorite) {
                    reload();
                }
            }

            @Override
            public void onPlayNext(Song song) {
                PlayerManager.get().playNext(song);
            }
        });
        recycler.setAdapter(adapter);
        // 复用更多列表项，减少来回滑动时的重新绑定。
        recycler.setItemViewCacheSize(32);
        scrollBar.attachToRecyclerView(recycler);
        scrollBar.setOnDragListener(new PlaylistScrollBar.OnDragListener() {
            @Override
            public void onDragStart() {
                // 拖动滚动条时只滚动列表，不加载封面，避免连续读盘/下载造成卡顿。
                adapter.setCoverLoadingEnabled(false);
            }

            @Override
            public void onDragEnd() {
                adapter.setCoverLoadingEnabled(true);
            }
        });
        adapter.setMenuContext(
                TYPE_PLAYLIST.equals(type) ? "playlist"
                        : (TYPE_DOWNLOAD.equals(type) ? "download" : null),
                playlistName);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String text = s == null ? "" : s.toString().trim();
                if (!text.equals(query)) {
                    query = text;
                    renderList();
                    // 新关键词的结果从顶部开始展示。
                    recycler.scrollToPosition(0);
                }
            }
        });
        searchClear.setOnClickListener(v -> searchInput.setText(""));

        playAll.setOnClickListener(v -> {
            List<Song> visible = adapter.getData();
            if (visible != null && !visible.isEmpty()) {
                PlayerManager.get().playList(new ArrayList<>(visible), 0);
            }
        });

        // 直接跳转，避免从歌单底部一路滚动时连续加载封面。
        backTop.setOnClickListener(v -> recycler.scrollToPosition(0));
        locateCurrent.setOnClickListener(v -> locateCurrentSong());

        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                updateQuickActions();
            }

            @Override
            public void onScrollStateChanged(RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    prefetchCovers();
                }
            }
        });

        // 导入的歌单：显示「重新导入」按钮
        if (TYPE_PLAYLIST.equals(type)) {
            LibraryStore.PlaylistSource src = store.getPlaylistSource(playlistName);
            if (src != null && (src.id > 0 || (src.raw != null && !src.raw.isEmpty()))) {
                reimport.setVisibility(View.VISIBLE);
                reimport.setOnClickListener(v -> reimportPlaylist(src));
            }
        }

        multiSelect.setOnClickListener(v -> {
            boolean mode = !adapter.isSelectionMode();
            adapter.setSelectionMode(mode);
            multiSelect.setText(mode ? "取消" : "多选");
            batchDownload.setVisibility(mode ? View.VISIBLE : View.GONE);
            boolean removable = TYPE_PLAYLIST.equals(type) || TYPE_DOWNLOAD.equals(type);
            if (removable) {
                batchRemove.setText(TYPE_PLAYLIST.equals(type) ? "移除" : "删除");
                batchRemove.setVisibility(mode ? View.VISIBLE : View.GONE);
            }
        });

        batchDownload.setOnClickListener(v -> showBatchQualitySheet());

        batchRemove.setOnClickListener(v -> batchRemoveSelected());

        if (TYPE_LOCAL.equals(type)) {
            if (hasPermission()) {
                scanLocal();
            } else {
                permissionLauncher.launch(Manifest.permission.READ_MEDIA_AUDIO);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!TYPE_LOCAL.equals(type)) {
            reload();
        }
        if (TYPE_DOWNLOAD.equals(type)) {
            store.addDownloadsListener(downloadsListener);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (adapter != null) {
            // 防止拖动滚动条期间切到后台后，封面加载一直停留在暂停状态。
            adapter.setCoverLoadingEnabled(true);
        }
        store.removeDownloadsListener(downloadsListener);
    }

    private boolean hasPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void scanLocal() {
        empty.setVisibility(View.GONE);
        TaskRunner.run(() -> {
            List<Song> songs = LocalMusicScanner.scan(this);
            TaskRunner.runOnMain(() -> {
                data = songs == null ? new ArrayList<>() : songs;
                renderList();
            });
        });
    }

    private void reload() {
        List<Song> loaded;
        if (TYPE_PLAYLIST.equals(type)) {
            loaded = store.getPlaylistSongs(playlistName);
        } else if (TYPE_DOWNLOAD.equals(type)) {
            loaded = store.getDownloads();
        } else {
            loaded = isFavorite ? store.getFavorites() : store.getHistory();
        }
        data = loaded == null ? new ArrayList<>() : loaded;
        renderList();
    }

    /** 按关键词过滤歌单，并把结果同步到列表、空状态和快捷按钮。 */
    private void renderList() {
        if (adapter == null) {
            return;
        }
        // 过滤后条目下标会变化，多选状态无法安全保留，搜索或刷新时退出多选。
        if (adapter.isSelectionMode()) {
            exitSelection();
        }
        List<Song> visible = filterSongs(data, query);
        adapter.setData(visible);
        adapter.setCurrentSong(PlayerManager.get().getCurrent());
        scrollBar.refresh();

        boolean noData = data.isEmpty();
        boolean noResult = !noData && visible.isEmpty();
        if (noData) {
            empty.setText(emptyHint);
            empty.setVisibility(View.VISIBLE);
        } else if (noResult) {
            empty.setText(R.string.no_result);
            empty.setVisibility(View.VISIBLE);
        } else {
            empty.setVisibility(View.GONE);
        }
        playAll.setVisibility(noData || noResult ? View.GONE : View.VISIBLE);
        searchClear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        recycler.post(this::updateQuickActions);
    }

    private List<Song> filterSongs(List<Song> source, String keyword) {
        List<Song> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        String needle = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            result.addAll(source);
            return result;
        }
        for (Song song : source) {
            if (song == null) {
                continue;
            }
            String name = song.name == null ? "" : song.name.toLowerCase(Locale.ROOT);
            String singer = song.singer == null ? "" : song.singer.toLowerCase(Locale.ROOT);
            String album = song.album == null ? "" : song.album.toLowerCase(Locale.ROOT);
            if (name.contains(needle) || singer.contains(needle) || album.contains(needle)) {
                result.add(song);
            }
        }
        return result;
    }

    private void locateCurrentSong() {
        Song current = PlayerManager.get().getCurrent();
        if (current == null) {
            Toast.makeText(this, "当前没有正在播放的歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        int index = indexOfSong(adapter.getData(), current);
        if (index < 0 && !query.isEmpty()) {
            // 当前歌曲被搜索条件过滤掉时，先清空搜索再定位。
            searchInput.setText("");
            query = "";
            renderList();
            index = indexOfSong(adapter.getData(), current);
        }
        if (index < 0) {
            Toast.makeText(this, "当前歌曲不在本歌单中", Toast.LENGTH_SHORT).show();
            return;
        }
        hideKeyboard();
        final int target = index;
        recycler.post(() -> {
            RecyclerView.LayoutManager lm = recycler.getLayoutManager();
            if (lm instanceof LinearLayoutManager) {
                ((LinearLayoutManager) lm).scrollToPositionWithOffset(target, dp(12));
            } else {
                recycler.scrollToPosition(target);
            }
            updateQuickActions();
        });
    }

    private void hideKeyboard() {
        InputMethodManager imm =
                (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && searchInput.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
    }

    private void updateQuickActions() {
        boolean hasItems = adapter != null && adapter.getItemCount() > 0;
        locateCurrent.setEnabled(hasItems);
        backTop.setEnabled(hasItems);
        // 两个按钮保持同色同透明度，只靠图标区分功能。
        locateCurrent.setAlpha(hasItems ? 1f : 0.35f);
        backTop.setAlpha(hasItems ? 1f : 0.35f);
    }

    /**
     * 滑动停止后提前解码后面一屏的封面，下次滑动时直接命中内存缓存。
     * 只在空闲时预取，避免和正在滑动的条目抢解码线程。
     */
    private void prefetchCovers() {
        RecyclerView.LayoutManager lm = recycler.getLayoutManager();
        if (!(lm instanceof LinearLayoutManager) || adapter == null) {
            return;
        }
        List<Song> songs = adapter.getData();
        if (songs == null || songs.isEmpty()) {
            return;
        }
        int last = ((LinearLayoutManager) lm).findLastVisibleItemPosition();
        int end = Math.min(songs.size() - 1, last + 24);
        int coverPx = dp(44);
        for (int i = last + 1; i <= end; i++) {
            Song song = songs.get(i);
            if (song != null && song.pic != null && !song.pic.isEmpty()) {
                ImageLoader.preload(song.pic, coverPx);
            }
        }
    }

    private int indexOfSong(List<Song> songs, Song target) {
        if (songs == null || target == null) {
            return -1;
        }
        for (int i = 0; i < songs.size(); i++) {
            if (sameSong(songs.get(i), target)) {
                return i;
            }
        }
        return -1;
    }

    private boolean sameSong(Song a, Song b) {
        if (a == null || b == null) {
            return false;
        }
        if (!a.id.isEmpty() && !b.id.isEmpty()) {
            return a.id.equals(b.id) && a.source.equals(b.source);
        }
        return a.name.equals(b.name) && a.singer.equals(b.singer);
    }

    private void reimportPlaylist(LibraryStore.PlaylistSource src) {
        Toast.makeText(this, "正在重新导入…", Toast.LENGTH_SHORT).show();
        TaskRunner.run(() -> {
            try {
                String raw = src.raw != null && !src.raw.isEmpty()
                        ? src.raw : String.valueOf(src.id);
                MusicSourceEngine.PlaylistInfo info = MusicSourceEngine.importPlaylist(raw, src.token);
                if (info.songs.isEmpty()) {
                    final String emptyMsg = info.note.isEmpty() ? "歌单为空或导入失败" : info.note;
                    TaskRunner.runOnMain(() ->
                            Toast.makeText(this, emptyMsg, Toast.LENGTH_SHORT).show());
                    return;
                }
                final String name = playlistName;
                store.deletePlaylist(name);
                // 一次性写入并保持平台返回的顺序（逐首 addSongToPlaylist 会把顺序倒过来）。
                store.createPlaylistWithSongs(name, info.songs);
                store.savePlaylistSource(name, info.source, raw, src.id, src.token);
                final String tip = info.note.isEmpty()
                        ? "已重新导入 " + info.songs.size() + " 首"
                        : "已重新导入 " + info.songs.size() + " 首（" + info.note + "）";
                TaskRunner.runOnMain(() -> {
                    Toast.makeText(this, tip, Toast.LENGTH_SHORT).show();
                    reload();
                });
            } catch (Exception e) {
                final String msg = e.getMessage();
                TaskRunner.runOnMain(() ->
                        Toast.makeText(this,
                                msg == null || msg.isEmpty() ? "导入失败" : msg,
                                Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void showBatchQualitySheet() {
        if (adapter.getSelected().isEmpty()) {
            Toast.makeText(this, "请先选择歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(20), dp(16), dp(16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);
        TextView title = new TextView(this);
        title.setText("下载音质");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        container.addView(title);
        for (String q : new String[]{"128k", "192k", "320k", "flac"}) {
            container.addView(sheetRow(qualityName(q), v -> {
                batchDownloadSelected(q);
                dialog.dismiss();
            }));
        }
        showSheet(dialog, container);
    }

    private void batchDownloadSelected(String q) {
        Set<Integer> selected = adapter.getSelected();
        if (selected.isEmpty()) {
            return;
        }
        final List<Song> songs = new ArrayList<>();
        List<Song> visible = adapter.getData();
        for (int pos : selected) {
            if (pos >= 0 && pos < visible.size()) {
                songs.add(visible.get(pos));
            }
        }
        final String quality = q == null ? PlayerManager.get().getQuality() : q;
        Toast.makeText(this, "开始下载 " + songs.size() + " 首…", Toast.LENGTH_SHORT).show();
        TaskRunner.run(() -> {
            int okCount = 0;
            for (Song song : songs) {
                com.tieyazida.claudemusic.util.MusicDownloader.Result result =
                        com.tieyazida.claudemusic.util.MusicDownloader.download(this, song, quality);
                if (result.ok) {
                    LibraryStore.get(this).addDownload(song);
                    okCount++;
                }
            }
            final int count = okCount;
            TaskRunner.runOnMain(() -> {
                Toast.makeText(this, "已下载 " + count + " / " + songs.size() + " 首到 音乐/ClaudeMusic",
                        Toast.LENGTH_SHORT).show();
                exitSelection();
                reload();
            });
        });
    }

    private void batchRemoveSelected() {
        Set<Integer> selected = adapter.getSelected();
        if (selected.isEmpty()) {
            Toast.makeText(this, "请先选择歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        int removed = 0;
        List<Song> visible = adapter.getData();
        for (int pos : selected) {
            if (pos >= 0 && pos < visible.size()) {
                Song song = visible.get(pos);
                if (TYPE_PLAYLIST.equals(type)) {
                    store.removeSongFromPlaylist(playlistName, song);
                    removed++;
                } else if (TYPE_DOWNLOAD.equals(type)) {
                    store.removeDownload(song);
                    removed++;
                }
            }
        }
        Toast.makeText(this, "已移除 " + removed + " 首", Toast.LENGTH_SHORT).show();
        exitSelection();
        reload();
    }

    private void exitSelection() {
        adapter.setSelectionMode(false);
        multiSelect.setText("多选");
        batchDownload.setVisibility(View.GONE);
        batchRemove.setVisibility(View.GONE);
    }

    private String qualityName(String q) {
        switch (q == null ? "" : q) {
            case "128k":
                return "标准";
            case "192k":
                return "较高";
            case "320k":
                return "极高";
            case "flac":
                return "无损";
            default:
                return "极高";
        }
    }

    private TextView sheetRow(String text, View.OnClickListener listener) {
        TextView row = new TextView(this);
        row.setText(text);
        row.setTextColor(Color.WHITE);
        row.setTextSize(15);
        row.setPadding(0, dp(14), 0, dp(14));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        row.setOnClickListener(listener);
        return row;
    }

    private void showSheet(BottomSheetDialog dialog, View content) {
        dialog.setContentView(content);
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        }
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
            }
        });
        dialog.show();
    }

    private int dp(int v) {
        return (int) (getResources().getDisplayMetrics().density * v);
    }
}
