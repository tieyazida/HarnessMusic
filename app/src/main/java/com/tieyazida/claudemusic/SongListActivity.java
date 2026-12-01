package com.tieyazida.claudemusic;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.imageview.ShapeableImageView;

import com.tieyazida.claudemusic.adapter.SongAdapter;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.AccountStore;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlaylistPrefs;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.EdgeToEdge;
import com.tieyazida.claudemusic.util.ImageLoader;
import com.tieyazida.claudemusic.util.LocalMusicScanner;
import com.tieyazida.claudemusic.util.TaskRunner;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 歌单 / 收藏 / 历史 / 下载 / 本地 共用的歌曲列表页。
 *
 * <p>页面结构参照网易云歌单详情：可滚动的头部（封面、标题、作者、分享/评论/收藏、
 * 播放全部与工具按钮）+ 歌曲列表 + 多选底部操作栏 + 迷你播放器。</p>
 */
public class SongListActivity extends AppCompatActivity {

    public static final String TYPE_FAVORITE = "favorite";
    public static final String TYPE_HISTORY = "history";
    public static final String TYPE_LOCAL = "local";
    public static final String TYPE_PLAYLIST = "playlist";
    public static final String TYPE_DOWNLOAD = "download";
    private static final String EXTRA_TYPE = "type";
    private static final String EXTRA_PLAYLIST_NAME = "playlist_name";

    /** 头部占一行，列表下标与适配器下标相差 1。 */
    private static final int HEADER_COUNT = 1;

    private static final String FILTER_ALL = "";
    private static final String FILTER_VIP = "vip";
    private static final String FILTER_DOWNLOADED = "downloaded";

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
    private View headerView;
    private FrameLayout topBarNormal;
    private LinearLayout topBarSelect;
    private LinearLayout searchBar;
    private LinearLayout selectionBar;
    private LinearLayout emptyBox;
    private TextView empty;
    private View playAll;
    private TextView selectAll;
    private View selectAllCircle;
    private ImageView selectAllIcon;
    private TextView selectCount;
    private TextView done;
    private TextView titleView;
    private EditText searchInput;
    private ImageView searchClear;
    private ImageView backTop;
    private ImageView locateCurrent;
    private PlaylistScrollBar scrollBar;
    private ShapeableImageView headerCover;
    private ShapeableImageView headerAvatar;
    private TextView headerTitle;
    private TextView headerCreator;
    private TextView headerPlayCount;
    private TextView headerSongCount;
    private ImageView headerFavoriteIcon;
    private TextView headerFavoriteText;
    private List<Song> data = new ArrayList<>();
    private String emptyHint = "";
    private String query = "";
    private String filter = FILTER_ALL;
    private boolean isFavorite;
    private String type;
    private String playlistName;
    private ItemTouchHelper touchHelper;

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

    /** 选择歌单壁纸。 */
    private final ActivityResultLauncher<String[]> wallpaperLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) {
                    return;
                }
                try {
                    getContentResolver().takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                }
                PlaylistPrefs.setWallpaper(this, headerKey(), uri.toString());
                applyWallpaper();
                Toast.makeText(this, "已设置歌单壁纸", Toast.LENGTH_SHORT).show();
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

        titleView = findViewById(R.id.list_title);
        emptyBox = findViewById(R.id.list_empty);
        empty = findViewById(R.id.list_empty_text);
        TextView emptyText = empty;
        topBarNormal = findViewById(R.id.list_topbar_normal);
        topBarSelect = findViewById(R.id.list_topbar_select);
        searchBar = findViewById(R.id.list_search_bar);
        selectionBar = findViewById(R.id.list_selection_bar);
        selectAll = findViewById(R.id.list_select_all);
        selectAllCircle = findViewById(R.id.list_select_all_circle);
        selectAllIcon = findViewById(R.id.list_select_all_icon);
        selectCount = findViewById(R.id.list_select_count);
        done = findViewById(R.id.list_done);
        searchInput = findViewById(R.id.list_search);
        searchClear = findViewById(R.id.list_search_clear);
        backTop = findViewById(R.id.list_back_top);
        locateCurrent = findViewById(R.id.list_locate);
        scrollBar = findViewById(R.id.list_scrollbar);

        if (TYPE_LOCAL.equals(type)) {
            titleView.setText(R.string.local_music);
            emptyText.setText(R.string.empty_local);
        } else if (TYPE_DOWNLOAD.equals(type)) {
            titleView.setText(R.string.download_music);
            emptyText.setText(R.string.empty_download);
        } else if (TYPE_PLAYLIST.equals(type)) {
            titleView.setText(playlistName == null ? getString(R.string.my_playlist) : playlistName);
            emptyText.setText(R.string.empty_favorite);
        } else {
            titleView.setText(isFavorite ? R.string.my_favorite : R.string.recent_play);
            emptyText.setText(isFavorite ? R.string.empty_favorite : R.string.empty_history);
        }
        emptyHint = emptyText.getText().toString();

        findViewById(R.id.list_back).setOnClickListener(v -> {
            if (adapter != null && adapter.isSelectionMode()) {
                exitSelection();
            } else if (adapter != null && adapter.isSortMode()) {
                exitSortMode();
            } else {
                finish();
            }
        });
        findViewById(R.id.list_search_toggle).setOnClickListener(v -> toggleSearchBar());
        findViewById(R.id.list_multi).setOnClickListener(v -> enterSelection());
        findViewById(R.id.list_more).setOnClickListener(v -> showMoreMenu());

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
        adapter.setOnSelectionChanged(count -> updateSelectionCount(count));
        setupHeader();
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

        attachItemTouchHelper();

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
                    scrollToTop();
                }
            }
        });
        searchClear.setOnClickListener(v -> searchInput.setText(""));

        selectAll.setOnClickListener(v -> {
            if (adapter.isSortMode()) {
                return;
            }
            if (adapter.getSelectedCount() == adapter.getItemCount()) {
                adapter.clearSelection();
            } else {
                adapter.selectAll();
            }
        });
        done.setOnClickListener(v -> {
            if (adapter.isSortMode()) {
                exitSortMode();
            } else {
                exitSelection();
            }
        });

        findViewById(R.id.list_batch_play_next).setOnClickListener(v -> batchPlayNext());
        findViewById(R.id.list_batch_favorite).setOnClickListener(v -> batchAddToPlaylist());
        findViewById(R.id.list_batch_download).setOnClickListener(v -> showBatchQualitySheet());
        findViewById(R.id.list_batch_remove).setOnClickListener(v -> batchRemoveSelected());

        // 直接跳转，避免从歌单底部一路滚动时连续加载封面。
        backTop.setOnClickListener(v -> scrollToTop());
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
                showReimportEntry(src);
            }
        }

        if (TYPE_LOCAL.equals(type)) {
            if (hasPermission()) {
                scanLocal();
            } else {
                permissionLauncher.launch(Manifest.permission.READ_MEDIA_AUDIO);
            }
        }
    }

    /** 把头部（封面/标题/按钮）作为列表的第 0 项，随列表一起滚动。 */
    private void setupHeader() {
        headerView = getLayoutInflater().inflate(R.layout.view_song_list_header, recycler, false);
        headerCover = headerView.findViewById(R.id.header_cover);
        headerAvatar = headerView.findViewById(R.id.header_avatar);
        headerTitle = headerView.findViewById(R.id.header_title);
        headerCreator = headerView.findViewById(R.id.header_creator);
        headerPlayCount = headerView.findViewById(R.id.header_play_count);
        headerSongCount = headerView.findViewById(R.id.header_song_count);
        headerFavoriteIcon = headerView.findViewById(R.id.header_favorite_icon);
        headerFavoriteText = headerView.findViewById(R.id.header_favorite_text);
        playAll = headerView.findViewById(R.id.list_play_all);

        playAll.setOnClickListener(v -> {
            List<Song> visible = adapter.getData();
            if (visible != null && !visible.isEmpty()) {
                PlayerManager.get().playList(new ArrayList<>(visible), 0);
            }
        });
        headerView.findViewById(R.id.header_share).setOnClickListener(v -> sharePlaylist());
        headerView.findViewById(R.id.header_comment).setOnClickListener(v ->
                Toast.makeText(this, "评论功能开发中", Toast.LENGTH_SHORT).show());
        headerView.findViewById(R.id.header_favorite).setOnClickListener(v -> togglePlaylistFavorite());
        headerView.findViewById(R.id.header_filter).setOnClickListener(v -> showFilterSheet());
        headerView.findViewById(R.id.header_download).setOnClickListener(v -> showDownloadAllSheet());
        headerView.findViewById(R.id.header_sort).setOnClickListener(v -> enterSortMode());

        headerTitle.setText(currentTitle());
        applyHeaderIdentity();
        applyWallpaper();
        refreshFavoriteCapsule();

        RecyclerView.Adapter<RecyclerView.ViewHolder> headerAdapter =
                new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                    @NonNull
                    @Override
                    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent,
                                                                      int viewType) {
                        return new RecyclerView.ViewHolder(headerView) {
                        };
                    }

                    @Override
                    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
                    }

                    @Override
                    public int getItemCount() {
                        return HEADER_COUNT;
                    }
                };
        recycler.setAdapter(new ConcatAdapter(headerAdapter, adapter));
    }

    private String currentTitle() {
        if (TYPE_LOCAL.equals(type)) {
            return getString(R.string.local_music);
        }
        if (TYPE_DOWNLOAD.equals(type)) {
            return getString(R.string.download_music);
        }
        if (TYPE_PLAYLIST.equals(type)) {
            return playlistName == null ? getString(R.string.my_playlist) : playlistName;
        }
        return isFavorite ? getString(R.string.my_favorite) : getString(R.string.recent_play);
    }

    /** 头部作者信息：优先用当前登录账号，未登录时用本地昵称。 */
    private void applyHeaderIdentity() {
        String name = "tieyazida";
        String avatar = "";
        try {
            AccountStore.Account account = AccountStore.get(this).current();
            if (account != null) {
                if (account.nickname != null && !account.nickname.isEmpty()) {
                    name = account.nickname;
                }
                if (account.avatar != null && !account.avatar.isEmpty()) {
                    avatar = account.avatar;
                }
            }
        } catch (Exception ignored) {
        }
        headerCreator.setText(name);
        if (!avatar.isEmpty()) {
            ImageLoader.load(headerAvatar, avatar, R.drawable.ic_mine);
        }
    }

    /** 歌单壁纸作为头部背景（半透明压暗，保证文字可读）。 */
    private void applyWallpaper() {
        String uri = PlaylistPrefs.getWallpaper(this, headerKey());
        if (uri == null || uri.isEmpty()) {
            headerView.setBackgroundColor(Color.TRANSPARENT);
            headerCover.setVisibility(View.VISIBLE);
            return;
        }
        try {
            ImageLoader.load(new ImageView(this), uri, 0);
        } catch (Exception ignored) {
        }
        headerCover.setVisibility(View.GONE);
        headerView.setBackgroundColor(ContextCompat.getColor(this, R.color.bg_gray));
        ImageView background = headerView.findViewById(R.id.header_wallpaper);
        if (background == null) {
            background = new ImageView(this);
            background.setId(R.id.header_wallpaper);
            background.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ((ViewGroup) headerView).addView(background, 0,
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260)));
        }
        background.setVisibility(View.VISIBLE);
        ImageLoader.load(background, uri, R.drawable.bg_cover_round);
    }

    private void refreshFavoriteCapsule() {
        boolean fav = PlaylistPrefs.isFavorite(this, headerKey());
        headerFavoriteIcon.setImageResource(fav ? R.drawable.ic_heart : R.drawable.ic_heart_outline);
        headerFavoriteText.setText(fav ? "已收藏" : "收藏");
        int color = ContextCompat.getColor(this, fav ? R.color.netease_red : R.color.text_primary);
        headerFavoriteIcon.setColorFilter(color);
        headerFavoriteText.setTextColor(color);
    }

    private void togglePlaylistFavorite() {
        boolean now = PlaylistPrefs.toggleFavorite(this, headerKey());
        refreshFavoriteCapsule();
        Toast.makeText(this, now ? "已收藏歌单" : "已取消收藏", Toast.LENGTH_SHORT).show();
    }

    /** 歌单偏好用的键：没有名字的类型退化成类型名。 */
    private String headerKey() {
        if (TYPE_PLAYLIST.equals(type) && playlistName != null) {
            return playlistName;
        }
        return type == null ? TYPE_FAVORITE : type;
    }

    private void toggleSearchBar() {
        if (searchBar.getVisibility() == View.VISIBLE) {
            searchBar.setVisibility(View.GONE);
            searchInput.setText("");
            query = "";
            hideKeyboard();
            renderList();
        } else {
            searchBar.setVisibility(View.VISIBLE);
            searchInput.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
            }
        }
    }

    private void sharePlaylist() {
        String text = "我在 HarnessMusic 听《" + currentTitle() + "》，共 " + data.size() + " 首";
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(send, "分享歌单"));
        } catch (Exception e) {
            Toast.makeText(this, "没有可用的分享应用", Toast.LENGTH_SHORT).show();
        }
    }

    private void attachItemTouchHelper() {
        ItemTouchHelper.Callback callback = new ItemTouchHelper.Callback() {
            @Override
            public int getMovementFlags(@NonNull RecyclerView rv,
                                        @NonNull RecyclerView.ViewHolder holder) {
                if (!adapter.isSortMode() || holder.getBindingAdapterPosition() <= 0) {
                    return makeMovementFlags(0, 0);
                }
                return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
            }

            @Override
            public boolean isLongPressDragEnabled() {
                return adapter.isSortMode();
            }

            @Override
            public boolean isItemViewSwipeEnabled() {
                return false;
            }

            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from,
                                  @NonNull RecyclerView.ViewHolder to) {
                int fromPos = from.getBindingAdapterPosition() - HEADER_COUNT;
                int toPos = to.getBindingAdapterPosition() - HEADER_COUNT;
                if (fromPos < 0 || toPos < 0) {
                    return false;
                }
                adapter.moveItem(fromPos, toPos);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {
            }

            @Override
            public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder holder) {
                super.clearView(rv, holder);
                persistOrder();
            }
        };
        touchHelper = new ItemTouchHelper(callback);
        touchHelper.attachToRecyclerView(recycler);
    }

    /** 拖动结束后把新顺序写回歌单。 */
    private void persistOrder() {
        if (!TYPE_PLAYLIST.equals(type) || playlistName == null || adapter == null) {
            return;
        }
        List<Song> ordered = new ArrayList<>(adapter.getData());
        store.setPlaylistSongs(playlistName, ordered);
        data = new ArrayList<>(ordered);
    }

    private void enterSortMode() {
        if (adapter.getItemCount() == 0) {
            Toast.makeText(this, "歌单里还没有歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        if (adapter.isSelectionMode()) {
            exitSelection();
        }
        adapter.setSortMode(true);
        topBarSelect.setVisibility(View.VISIBLE);
        selectAll.setVisibility(View.GONE);
        selectAllCircle.setVisibility(View.GONE);
        selectAllIcon.setVisibility(View.GONE);
        selectCount.setText("拖动歌曲右侧把手调整顺序");
        selectionBar.setVisibility(View.GONE);
        hideKeyboard();
        Toast.makeText(this, "长按歌曲并拖动即可排序", Toast.LENGTH_SHORT).show();
    }

    private void exitSortMode() {
        adapter.setSortMode(false);
        topBarSelect.setVisibility(View.GONE);
        selectAll.setVisibility(View.VISIBLE);
        selectAllCircle.setVisibility(View.VISIBLE);
        selectCount.setText("");
        persistOrder();
        renderList();
    }

    private void updateSelectionCount(int count) {
        if (adapter == null || adapter.isSortMode()) {
            return;
        }
        int total = adapter.getItemCount();
        boolean all = total > 0 && count == total;
        selectCount.setText(count == 0 ? "" : "已选 " + count + " 首");
        selectAllCircle.setVisibility(all ? View.GONE : View.VISIBLE);
        selectAllIcon.setVisibility(all ? View.VISIBLE : View.GONE);
    }

    private void batchPlayNext() {
        List<Song> picked = adapter.getSelectedSongs();
        if (picked.isEmpty()) {
            Toast.makeText(this, "请先选择歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        // playNext 每次插到当前歌曲后面，倒序插入才能保持界面顺序。
        for (int i = picked.size() - 1; i >= 0; i--) {
            PlayerManager.get().playNext(picked.get(i));
        }
        Toast.makeText(this, "已加入下一首播放 " + picked.size() + " 首", Toast.LENGTH_SHORT).show();
        exitSelection();
    }

    private void batchAddToPlaylist() {
        final List<Song> picked = adapter.getSelectedSongs();
        if (picked.isEmpty()) {
            Toast.makeText(this, "请先选择歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(20), dp(16), dp(16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);
        container.addView(sheetTitle("收藏到歌单"));

        container.addView(sheetRow("我喜欢的音乐", v -> {
            for (Song song : picked) {
                if (!store.isFavorite(song)) {
                    store.toggleFavorite(song);
                }
            }
            Toast.makeText(this, "已收藏 " + picked.size() + " 首", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
            exitSelection();
            if (isFavorite) {
                reload();
            }
        }));
        for (String name : store.getPlaylists()) {
            container.addView(sheetRow(name, v -> {
                for (Song song : picked) {
                    store.addSongToPlaylist(name, song);
                }
                Toast.makeText(this, "已收藏到 " + name, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                exitSelection();
                if (TYPE_PLAYLIST.equals(type) && name.equals(playlistName)) {
                    reload();
                }
            }));
        }
        showSheet(dialog, container);
    }

    private void showFilterSheet() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(20), dp(16), dp(16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);
        container.addView(sheetTitle("筛选歌曲"));

        String[][] options = {
                {"全部歌曲", FILTER_ALL},
                {"只看 VIP 歌曲", FILTER_VIP},
                {"只看已下载", FILTER_DOWNLOADED},
        };
        for (String[] option : options) {
            boolean active = option[1].equals(filter);
            TextView row = sheetRow(option[0] + (active ? "  ✓" : ""), v -> {
                filter = option[1];
                dialog.dismiss();
                renderList();
                scrollToTop();
            });
            if (active) {
                row.setTextColor(ContextCompat.getColor(this, R.color.netease_red));
            }
            container.addView(row);
        }
        showSheet(dialog, container);
    }

    private void showDownloadAllSheet() {
        final List<Song> visible = new ArrayList<>(adapter.getData());
        if (visible.isEmpty()) {
            Toast.makeText(this, "没有可下载的歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(20), dp(16), dp(16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);
        container.addView(sheetTitle("下载全部（" + visible.size() + " 首）"));
        for (String q : new String[]{"128k", "192k", "320k", "flac"}) {
            container.addView(sheetRow(qualityName(q), v -> {
                dialog.dismiss();
                downloadSongs(visible, q);
            }));
        }
        showSheet(dialog, container);
    }

    private void downloadSongs(List<Song> songs, String q) {
        if (songs == null || songs.isEmpty()) {
            return;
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
                reload();
            });
        });
    }

    /** 右上角三点菜单。 */
    private void showMoreMenu() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(16), dp(16), dp(16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);

        TextView header = new TextView(this);
        header.setText("歌单: " + currentTitle());
        header.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        header.setTextSize(13);
        header.setPadding(0, dp(4), 0, dp(10));
        container.addView(header);

        container.addView(menuRow(R.drawable.ic_wifi, "WiFi下自动下载歌曲",
                "下载会员歌曲将占用当月付费下载额度", true,
                PlaylistPrefs.isAutoDownloadWifi(this), checked -> {
                    PlaylistPrefs.setAutoDownloadWifi(this, checked);
                    Toast.makeText(this, checked ? "已开启 WiFi 自动下载" : "已关闭 WiFi 自动下载",
                            Toast.LENGTH_SHORT).show();
                }, null));

        container.addView(menuRow(R.drawable.ic_wallpaper, "歌单壁纸", null, false, false, null,
                v -> {
                    dialog.dismiss();
                    wallpaperLauncher.launch(new String[]{"image/*"});
                }));

        container.addView(menuRow(R.drawable.ic_add, "添加歌曲", null, false, false, null,
                v -> {
                    dialog.dismiss();
                    showAddSongsSheet();
                }));

        container.addView(menuRow(R.drawable.ic_history, "历史记录", null, false, false, null,
                v -> {
                    dialog.dismiss();
                    startActivity(intent(this, TYPE_HISTORY));
                }));

        container.addView(menuRow(R.drawable.ic_check_circle_outline, "多选歌曲", null, false, false, null,
                v -> {
                    dialog.dismiss();
                    enterSelection();
                }));

        container.addView(menuRow(R.drawable.ic_sort, "更改歌曲排序", null, false, false, null,
                v -> {
                    dialog.dismiss();
                    enterSortMode();
                }));

        container.addView(menuRow(R.drawable.ic_clear, "清空下载文件", null, false, false, null,
                v -> {
                    dialog.dismiss();
                    confirmClearDownloads();
                }));

        container.addView(menuRow(R.drawable.ic_widget, "添加小组件", "在桌面长按空白处 → 小组件 → HarnessMusic",
                false, false, null, v -> {
                    dialog.dismiss();
                    Toast.makeText(this, "长按桌面空白处 → 小组件 → HarnessMusic",
                            Toast.LENGTH_LONG).show();
                }));

        container.addView(menuRow(R.drawable.ic_music_note, "展示专辑封面", null, true,
                PlaylistPrefs.isShowAlbumCover(this), checked -> {
                    PlaylistPrefs.setShowAlbumCover(this, checked);
                    headerCover.setVisibility(checked ? View.VISIBLE : View.GONE);
                }, null));

        container.addView(menuRow(R.drawable.ic_ai, "复制DeepSeek锐评指令",
                "复制后到 DeepSeek 里粘贴，让 AI 锐评这张歌单", false, false, null,
                v -> {
                    dialog.dismiss();
                    copyAiPrompt();
                }));

        showSheet(dialog, container);
    }

    /** 开关回调：只关心「是否选中」。 */
    private interface CheckedConsumer {
        void accept(boolean checked);
    }

    /** 一行菜单：图标 + 标题 +（可选）副标题 +（可选）开关。 */
    private View menuRow(int iconRes, String title, String subtitle, boolean withSwitch,
                         boolean checked, CheckedConsumer listener,
                         View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(ContextCompat.getColor(this, R.color.text_primary));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        row.addView(icon, iconLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = dp(14);
        row.addView(texts, textLp);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        label.setTextSize(15);
        texts.addView(label);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subtitle);
            sub.setTextColor(ContextCompat.getColor(this, R.color.text_hint));
            sub.setTextSize(11);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(3);
            texts.addView(sub, subLp);
        }

        if (withSwitch) {
            SwitchCompat toggle = new SwitchCompat(this);
            toggle.setChecked(checked);
            if (listener != null) {
                toggle.setOnCheckedChangeListener((btn, isChecked) -> listener.accept(isChecked));
            }
            row.addView(toggle);
            row.setOnClickListener(v -> toggle.setChecked(!toggle.isChecked()));
        } else if (click != null) {
            row.setOnClickListener(click);
        }
        return row;
    }

    /** 「添加歌曲」：从收藏 / 最近播放 / 下载 / 本地里挑歌加入当前歌单。 */
    private void showAddSongsSheet() {
        final List<Song> candidates = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        addCandidates(candidates, seen, store.getFavorites());
        addCandidates(candidates, seen, store.getHistory());
        addCandidates(candidates, seen, store.getDownloads());
        if (candidates.isEmpty()) {
            Toast.makeText(this, "还没有可添加的歌曲，先去搜索喜欢的歌吧", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            Song song = candidates.get(i);
            labels[i] = song.name + " - " + song.singer;
        }
        boolean[] checked = new boolean[candidates.size()];
        new AlertDialog.Builder(this)
                .setTitle("添加歌曲到《" + currentTitle() + "》")
                .setMultiChoiceItems(labels, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加", (d, w) -> {
                    int added = 0;
                    for (int i = 0; i < candidates.size(); i++) {
                        if (checked[i]) {
                            store.addSongToPlaylist(playlistName, candidates.get(i));
                            added++;
                        }
                    }
                    Toast.makeText(this, "已添加 " + added + " 首", Toast.LENGTH_SHORT).show();
                    reload();
                })
                .show();
    }

    private void addCandidates(List<Song> out, Set<String> seen, List<Song> songs) {
        if (songs == null) {
            return;
        }
        for (Song song : songs) {
            if (song == null) {
                continue;
            }
            String key = song.id + "|" + song.source;
            if (seen.add(key)) {
                out.add(song);
            }
        }
    }

    private void confirmClearDownloads() {
        final List<Song> songs = new ArrayList<>(data);
        new AlertDialog.Builder(this)
                .setTitle("清空下载文件")
                .setMessage("将删除本歌单已下载的 " + countDownloaded(songs) + " 首歌曲的本地文件")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    int removed = 0;
                    for (Song song : songs) {
                        if (store.isDownloaded(song)) {
                            store.removeDownload(song);
                            removed++;
                        }
                    }
                    Toast.makeText(this, "已清空 " + removed + " 首下载文件", Toast.LENGTH_SHORT).show();
                    reload();
                })
                .show();
    }

    private int countDownloaded(List<Song> songs) {
        int count = 0;
        for (Song song : songs) {
            if (store.isDownloaded(song)) {
                count++;
            }
        }
        return count;
    }

    private void copyAiPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append("请作为一名毒舌但专业的乐评人，锐评下面这张歌单。");
        sb.append("先总结整体气质与听感，再挑 3 首最有代表性的歌曲点评，最后给一句总评。\n\n");
        sb.append("歌单名：").append(currentTitle()).append('\n');
        sb.append("曲目（共 ").append(data.size()).append(" 首）：\n");
        int limit = Math.min(data.size(), 80);
        for (int i = 0; i < limit; i++) {
            Song song = data.get(i);
            sb.append(i + 1).append(". ").append(song.name)
                    .append(" - ").append(song.singer).append('\n');
        }
        if (data.size() > limit) {
            sb.append("……（其余省略）\n");
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("deepseek-prompt", sb.toString()));
            Toast.makeText(this, "锐评指令已复制，去 DeepSeek 粘贴吧", Toast.LENGTH_SHORT).show();
        }
    }

    private void showReimportEntry(LibraryStore.PlaylistSource src) {
        headerView.findViewById(R.id.header_sort).setOnLongClickListener(v -> {
            reimportPlaylist(src);
            return true;
        });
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
        refreshFavoriteCapsule();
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
        emptyBox.setVisibility(View.GONE);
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

    /** 按关键词 + 筛选条件过滤歌单，并把结果同步到列表、头部和空状态。 */
    private void renderList() {
        if (adapter == null) {
            return;
        }
        // 过滤后条目下标会变化，多选状态无法安全保留，搜索或刷新时退出多选。
        if (adapter.isSelectionMode()) {
            exitSelection();
        }
        List<Song> visible = applyFilter(filterSongs(data, query));
        adapter.setData(visible);
        adapter.setCurrentSong(PlayerManager.get().getCurrent());
        scrollBar.refresh();

        boolean noData = data.isEmpty();
        boolean noResult = !noData && visible.isEmpty();
        if (noData) {
            empty.setText(emptyHint);
            emptyBox.setVisibility(View.VISIBLE);
        } else if (noResult) {
            empty.setText(R.string.no_result);
            emptyBox.setVisibility(View.VISIBLE);
        } else {
            emptyBox.setVisibility(View.GONE);
        }
        playAll.setVisibility(noData || noResult ? View.GONE : View.VISIBLE);
        searchClear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        updateHeaderStats(visible);
        recycler.post(this::updateQuickActions);
    }

    /** 头部统计：总首数、VIP 首数、播放次数占位。 */
    private void updateHeaderStats(List<Song> visible) {
        int total = visible.size();
        int vip = 0;
        for (Song song : visible) {
            if (song != null && song.vip) {
                vip++;
            }
        }
        if (vip > 0) {
            headerSongCount.setText(total + "首 · 含" + vip + "首VIP歌曲");
        } else {
            headerSongCount.setText(total + "首");
        }
        headerPlayCount.setText(data.size() + "首");
        headerTitle.setText(currentTitle());
        String cover = TYPE_PLAYLIST.equals(type) ? store.getPlaylistCover(playlistName) : "";
        if (cover == null || cover.isEmpty()) {
            cover = total > 0 && visible.get(0) != null ? visible.get(0).pic : "";
        }
        if (PlaylistPrefs.isShowAlbumCover(this)) {
            headerCover.setVisibility(View.VISIBLE);
            if (cover != null && !cover.isEmpty()) {
                ImageLoader.load(headerCover, cover, R.drawable.ic_music_note);
            }
        } else {
            headerCover.setVisibility(View.GONE);
        }
    }

    private List<Song> applyFilter(List<Song> songs) {
        if (FILTER_ALL.equals(filter)) {
            return songs;
        }
        List<Song> out = new ArrayList<>();
        for (Song song : songs) {
            if (song == null) {
                continue;
            }
            if (FILTER_VIP.equals(filter) && !song.vip) {
                continue;
            }
            if (FILTER_DOWNLOADED.equals(filter) && !store.isDownloaded(song)) {
                continue;
            }
            out.add(song);
        }
        return out;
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

    private void scrollToTop() {
        recycler.scrollToPosition(0);
    }

    private void locateCurrentSong() {
        Song current = PlayerManager.get().getCurrent();
        if (current == null) {
            Toast.makeText(this, "当前没有正在播放的歌曲", Toast.LENGTH_SHORT).show();
            return;
        }
        int index = indexOfSong(adapter.getData(), current);
        if (index < 0 && (!query.isEmpty() || !FILTER_ALL.equals(filter))) {
            // 当前歌曲被搜索/筛选条件过滤掉时，先恢复全部再定位。
            searchInput.setText("");
            query = "";
            filter = FILTER_ALL;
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
                ((LinearLayoutManager) lm).scrollToPositionWithOffset(target + HEADER_COUNT, dp(12));
            } else {
                recycler.scrollToPosition(target + HEADER_COUNT);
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
        int last = ((LinearLayoutManager) lm).findLastVisibleItemPosition() - HEADER_COUNT;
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
        container.addView(sheetTitle("下载音质"));
        for (String q : new String[]{"128k", "192k", "320k", "flac"}) {
            container.addView(sheetRow(qualityName(q), v -> {
                dialog.dismiss();
                batchDownloadSelected(q);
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
        downloadSongs(songs, q);
        exitSelection();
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
                } else if (isFavorite) {
                    if (store.isFavorite(song)) {
                        store.toggleFavorite(song);
                        removed++;
                    }
                }
            }
        }
        if (removed == 0) {
            Toast.makeText(this, "当前列表不支持删除", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "已移除 " + removed + " 首", Toast.LENGTH_SHORT).show();
        }
        exitSelection();
        reload();
    }

    private void enterSelection() {
        adapter.setSelectionMode(true);
        topBarSelect.setVisibility(View.VISIBLE);
        selectAll.setVisibility(View.VISIBLE);
        selectAllCircle.setVisibility(View.VISIBLE);
        selectAllIcon.setVisibility(View.GONE);
        selectCount.setText("");
        selectionBar.setVisibility(View.VISIBLE);
        findViewById(R.id.list_multi).setVisibility(View.GONE);
        boolean removable = TYPE_PLAYLIST.equals(type) || TYPE_DOWNLOAD.equals(type) || isFavorite;
        findViewById(R.id.list_batch_remove).setVisibility(removable ? View.VISIBLE : View.GONE);
    }

    private void exitSelection() {
        if (adapter == null || !adapter.isSelectionMode()) {
            return;
        }
        adapter.setSelectionMode(false);
        topBarSelect.setVisibility(View.GONE);
        selectionBar.setVisibility(View.GONE);
        findViewById(R.id.list_multi).setVisibility(View.VISIBLE);
        selectCount.setText("");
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

    private TextView sheetTitle(String text) {
        TextView title = new TextView(this);
        title.setText(text);
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(6));
        return title;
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
