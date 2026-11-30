package com.tieyazida.claudemusic;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.adapter.SongAdapter;
import com.tieyazida.claudemusic.adapter.SuggestAdapter;
import com.tieyazida.claudemusic.adapter.TagAdapter;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.api.SearchSuggestApi;
import com.tieyazida.claudemusic.model.SearchResult;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.EdgeToEdge;
import com.tieyazida.claudemusic.util.TaskRunner;

import java.util.Arrays;
import java.util.List;

public class SearchActivity extends AppCompatActivity {

    private static final String EXTRA_KEYWORD = "keyword";

    public static Intent intent(Context c, String keyword) {
        Intent i = new Intent(c, SearchActivity.class);
        if (keyword != null && !keyword.isEmpty()) {
            i.putExtra(EXTRA_KEYWORD, keyword);
        }
        return i;
    }

    private static final List<String> HOT_KEYWORDS = Arrays.asList(
            "周杰伦", "林俊杰", "邓紫棋", "薛之谦", "陈奕迅",
            "华语流行", "抖音热歌", "粤语", "轻音乐", "纯音乐");

    private EditText edit;
    private ImageView clear;
    private RecyclerView results;
    private TextView empty;
    private ProgressBar progress;
    private LinearLayout suggest;
    private RecyclerView historyList;
    private RecyclerView hotList;
    private TextView platformWy;
    private TextView platformTx;
    private TextView platformKg;
    private TextView platformKw;
    private SongAdapter adapter;
    private TagAdapter historyAdapter;
    private TagAdapter hotAdapter;
    private RecyclerView suggestionList;
    private SuggestAdapter suggestionAdapter;
    private LibraryStore store;

    private final Handler suggestHandler = new Handler(Looper.getMainLooper());
    private Runnable suggestRunnable;
    private int suggestSeq = 0;

    private String keyword = "";
    private int page = 1;
    private boolean loading = false;
    private boolean isEnd = false;
    private String currentSource = "wy";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);
        EdgeToEdge.applyPadding(this);

        edit = findViewById(R.id.search_edit);
        clear = findViewById(R.id.search_clear);
        results = findViewById(R.id.search_results);
        empty = findViewById(R.id.search_empty);
        progress = findViewById(R.id.search_progress);
        suggest = findViewById(R.id.search_suggest);
        historyList = findViewById(R.id.history_list);
        hotList = findViewById(R.id.hot_list);
        platformWy = findViewById(R.id.platform_wy);
        platformTx = findViewById(R.id.platform_tx);
        platformKg = findViewById(R.id.platform_kg);
        platformKw = findViewById(R.id.platform_kw);
        store = LibraryStore.get(this);

        results.setLayoutManager(new LinearLayoutManager(this));
        adapter = new SongAdapter(this, new SongAdapter.OnSongAction() {
            @Override
            public void onPlay(List<Song> list, int position) {
                PlayerManager.get().playList(list, position);
            }

            @Override
            public void onFavoriteChanged(Song song, boolean nowFavorite) {
            }

            @Override
            public void onPlayNext(Song song) {
                PlayerManager.get().playNext(song);
            }
        });
        results.setAdapter(adapter);

        // 输入联想：边输入边给出候选歌名/歌手，点一下直接搜索。
        suggestionList = findViewById(R.id.search_suggestion_list);
        suggestionList.setLayoutManager(new LinearLayoutManager(this));
        suggestionAdapter = new SuggestAdapter(this, item -> {
            edit.setText(item.query);
            edit.setSelection(edit.getText().length());
            clear.setVisibility(View.VISIBLE);
            doSearch();
        });
        suggestionList.setAdapter(suggestionAdapter);

        edit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String text = s == null ? "" : s.toString().trim();
                clear.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
                onKeywordChanged(text);
            }
        });

        results.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (loading || isEnd) {
                    return;
                }
                LinearLayoutManager lm = (LinearLayoutManager) recyclerView.getLayoutManager();
                if (lm != null && lm.findLastVisibleItemPosition() >= adapter.getItemCount() - 3) {
                    loadMore();
                }
            }
        });

        historyList.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        historyAdapter = new TagAdapter(tag -> {
            edit.setText(tag);
            edit.setSelection(tag.length());
            clear.setVisibility(View.VISIBLE);
            doSearch();
        });
        historyList.setAdapter(historyAdapter);

        hotList.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        hotAdapter = new TagAdapter(tag -> {
            edit.setText(tag);
            edit.setSelection(tag.length());
            clear.setVisibility(View.VISIBLE);
            doSearch();
        });
        hotList.setAdapter(hotAdapter);

        findViewById(R.id.history_clear).setOnClickListener(v -> {
            store.clearSearchHistory();
            historyAdapter.setData(null);
        });

        findViewById(R.id.search_back).setOnClickListener(v -> finish());
        findViewById(R.id.search_btn).setOnClickListener(v -> doSearch());
        platformWy.setOnClickListener(v -> switchSource("wy"));
        platformTx.setOnClickListener(v -> switchSource("tx"));
        platformKg.setOnClickListener(v -> switchSource("kg"));
        platformKw.setOnClickListener(v -> switchSource("kw"));
        edit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch();
                return true;
            }
            return false;
        });
        clear.setOnClickListener(v -> {
            edit.setText("");
            clear.setVisibility(View.GONE);
            showSuggestions();
        });
        edit.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && edit.getText().length() > 0) {
                clear.setVisibility(View.VISIBLE);
            }
        });

        // 首页/轮播图/歌单跳转进来时，带关键词自动搜索
        String extraKeyword = getIntent().getStringExtra(EXTRA_KEYWORD);
        if (extraKeyword != null && !extraKeyword.isEmpty()) {
            edit.setText(extraKeyword);
            edit.setSelection(extraKeyword.length());
            clear.setVisibility(View.VISIBLE);
            doSearch();
        } else {
            showSuggestions();
        }
    }

    private void showSuggestions() {
        hideSuggestionList();
        suggest.setVisibility(View.VISIBLE);
        results.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        historyAdapter.setData(store.getSearchHistory());
        hotAdapter.setData(HOT_KEYWORDS);
    }

    private void doSearch() {
        keyword = edit.getText().toString().trim();
        if (keyword.isEmpty()) {
            return;
        }
        cancelSuggest();
        hideSuggestionList();
        hideKeyboard();
        clear.setVisibility(View.VISIBLE);
        store.addSearchHistory(keyword);
        suggest.setVisibility(View.GONE);
        results.setVisibility(View.VISIBLE);
        page = 1;
        isEnd = false;
        loadPage(true);
    }

    // ---------------- 搜索联想 ----------------

    /** 输入变化：清空时回到历史/热搜，其他情况展示联想列表。 */
    private void onKeywordChanged(String text) {
        cancelSuggest();
        if (text.isEmpty()) {
            showSuggestions();
            return;
        }
        suggestionList.setVisibility(View.VISIBLE);
        suggest.setVisibility(View.GONE);
        results.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        // 列表先清空，网络联想回来后再填充，避免显示上一个关键词的旧结果。
        suggestionAdapter.setData(null, text);
        suggestRunnable = () -> fetchSuggest(text);
        suggestHandler.postDelayed(suggestRunnable, 260);
    }

    private void fetchSuggest(final String text) {
        final int seq = ++suggestSeq;
        final String source = currentSource;
        TaskRunner.run(() -> {
            final List<SearchSuggestApi.Item> items = SearchSuggestApi.suggest(text, source, 8);
            TaskRunner.runOnMain(() -> {
                if (seq != suggestSeq || isFinishing()) {
                    return;
                }
                if (!text.equals(edit.getText().toString().trim())) {
                    return;
                }
                suggestionAdapter.setData(items, text);
                suggestionList.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
            });
        });
    }

    private void hideSuggestionList() {
        if (suggestionList != null) {
            suggestionList.setVisibility(View.GONE);
        }
    }

    private void cancelSuggest() {
        suggestSeq++;
        if (suggestRunnable != null) {
            suggestHandler.removeCallbacks(suggestRunnable);
            suggestRunnable = null;
        }
    }

    @Override
    protected void onDestroy() {
        cancelSuggest();
        super.onDestroy();
    }

    private void switchSource(String source) {
        if (source.equals(currentSource)) {
            return;
        }
        currentSource = source;
        updatePlatformStyle();
        String text = edit.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        if (suggestionList.getVisibility() == View.VISIBLE) {
            // 正在输入时切平台：刷新联想，而不是直接跳去搜索。
            onKeywordChanged(text);
        } else {
            doSearch();
        }
    }

    private void updatePlatformStyle() {
        int selected = getColor(R.color.netease_red);
        int normal = getColor(R.color.text_secondary);
        platformWy.setTextColor("wy".equals(currentSource) ? selected : normal);
        platformTx.setTextColor("tx".equals(currentSource) ? selected : normal);
        platformKg.setTextColor("kg".equals(currentSource) ? selected : normal);
        platformKw.setTextColor("kw".equals(currentSource) ? selected : normal);
    }

    private void loadMore() {
        if (keyword.isEmpty() || isEnd || loading) {
            return;
        }
        page++;
        loadPage(false);
    }

    private void loadPage(boolean reset) {
        if (loading) {
            return;
        }
        loading = true;
        if (reset) {
            progress.setVisibility(View.VISIBLE);
            empty.setVisibility(View.GONE);
        }
        final int reqPage = page;
        final String kw = keyword;
        TaskRunner.run(() -> {
            try {
                SearchResult r = MusicSourceEngine.search(kw, reqPage, 30, currentSource);
                TaskRunner.runOnMain(() -> {
                    loading = false;
                    progress.setVisibility(View.GONE);
                    if (reset) {
                        adapter.setData(r.list);
                    } else {
                        adapter.addData(r.list);
                    }
                    isEnd = r.isEnd;
                    // 正在输入联想时不要弹出空状态，避免盖住联想列表。
                    boolean typing = suggestionList.getVisibility() == View.VISIBLE;
                    empty.setVisibility(adapter.getItemCount() == 0 && !typing
                            ? View.VISIBLE : View.GONE);
                });
            } catch (Exception e) {
                final String err = e.getMessage();
                TaskRunner.runOnMain(() -> {
                    loading = false;
                    progress.setVisibility(View.GONE);
                    if (adapter.getItemCount() == 0
                            && suggestionList.getVisibility() != View.VISIBLE) {
                        empty.setText(err == null || err.isEmpty()
                                ? getString(R.string.load_failed) : err);
                        empty.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && edit != null) {
            imm.hideSoftInputFromWindow(edit.getWindowToken(), 0);
        }
    }
}
