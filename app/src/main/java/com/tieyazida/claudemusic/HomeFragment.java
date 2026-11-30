package com.tieyazida.claudemusic;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.tieyazida.claudemusic.adapter.BannerAdapter;
import com.tieyazida.claudemusic.adapter.PlaylistAdapter;
import com.tieyazida.claudemusic.adapter.SongAdapter;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.model.SearchResult;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.TaskRunner;

import java.util.ArrayList;
import java.util.List;

public class HomeFragment extends Fragment {

    private static final String DEFAULT_KEYWORD = "热歌";

    private SongAdapter songAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_home, container, false);

        // 轮播图
        RecyclerView banner = v.findViewById(R.id.home_banner);
        banner.setLayoutManager(new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        BannerAdapter bannerAdapter = new BannerAdapter(b ->
                startActivity(SearchActivity.intent(getContext(), b.keyword)));
        bannerAdapter.setData(buildBanners());
        banner.setAdapter(bannerAdapter);
        new PagerSnapHelper().attachToRecyclerView(banner);

        // 推荐歌单
        RecyclerView playlist = v.findViewById(R.id.home_playlist);
        playlist.setLayoutManager(new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        PlaylistAdapter playlistAdapter = new PlaylistAdapter(p ->
                startActivity(SearchActivity.intent(getContext(), p.keyword)));
        playlistAdapter.setData(buildPlaylists());
        playlist.setAdapter(playlistAdapter);

        // 推荐歌曲
        RecyclerView songs = v.findViewById(R.id.home_songs);
        songs.setLayoutManager(new LinearLayoutManager(getContext()));
        songAdapter = new SongAdapter(requireContext(), new SongAdapter.OnSongAction() {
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
        songs.setAdapter(songAdapter);

        v.findViewById(R.id.home_search_bar).setOnClickListener(x ->
                startActivity(new Intent(getContext(), SearchActivity.class)));

        loadSongs();
        return v;
    }

    private void loadSongs() {
        TaskRunner.run(() -> {
            try {
                SearchResult r = MusicSourceEngine.search(DEFAULT_KEYWORD, 1, 20);
                TaskRunner.runOnMain(() -> {
                    if (songAdapter != null && isAdded()) {
                        songAdapter.setData(r.list);
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    private List<BannerAdapter.Banner> buildBanners() {
        List<BannerAdapter.Banner> list = new ArrayList<>();
        list.add(new BannerAdapter.Banner("每日推荐", "为你精挑细选好音乐", Color.parseColor("#EC4141"), "热歌"));
        list.add(new BannerAdapter.Banner("热歌榜", "全网热门歌曲一网打尽", Color.parseColor("#3B7BFF"), "热门歌曲"));
        list.add(new BannerAdapter.Banner("新歌速递", "最新上架单曲抢先听", Color.parseColor("#FF9F3B"), "新歌"));
        return list;
    }

    private List<PlaylistAdapter.Playlist> buildPlaylists() {
        List<PlaylistAdapter.Playlist> list = new ArrayList<>();
        list.add(new PlaylistAdapter.Playlist("华语流行精选", "100首", Color.parseColor("#EC4141"), "华语流行"));
        list.add(new PlaylistAdapter.Playlist("欧美热单", "80首", Color.parseColor("#3B7BFF"), "欧美"));
        list.add(new PlaylistAdapter.Playlist("治愈轻音乐", "50首", Color.parseColor("#2FBF71"), "轻音乐"));
        list.add(new PlaylistAdapter.Playlist("深夜电台", "60首", Color.parseColor("#8B5CF6"), "纯音乐"));
        list.add(new PlaylistAdapter.Playlist("经典老歌", "120首", Color.parseColor("#F59E0B"), "经典老歌"));
        list.add(new PlaylistAdapter.Playlist("粤语经典", "90首", Color.parseColor("#14B8A6"), "粤语"));
        return list;
    }
}
