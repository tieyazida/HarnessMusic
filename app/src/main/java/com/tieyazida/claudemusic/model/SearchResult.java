package com.tieyazida.claudemusic.model;

import java.util.ArrayList;
import java.util.List;

public class SearchResult {
    public final List<Song> list;
    public final boolean isEnd;
    public final int total;

    public SearchResult(List<Song> list, boolean isEnd, int total) {
        this.list = list == null ? new ArrayList<Song>() : list;
        this.isEnd = isEnd;
        this.total = total;
    }
}
