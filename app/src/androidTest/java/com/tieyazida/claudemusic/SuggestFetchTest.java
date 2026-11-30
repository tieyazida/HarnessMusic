package com.tieyazida.claudemusic;

import static org.junit.Assert.assertNotNull;

import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.tieyazida.claudemusic.api.SearchSuggestApi;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * 手动验证各家搜索联想接口的中文解析（联网测试，仅用于开发自测）。
 */
@RunWith(AndroidJUnit4.class)
public class SuggestFetchTest {

    private static final String TAG = "SuggestFetchTest";

    @Test
    public void suggestChineseKeyword() {
        String[] sources = {"wy", "tx", "kg", "kw"};
        for (String source : sources) {
            List<SearchSuggestApi.Item> items = SearchSuggestApi.suggest("晴天", source, 8);
            assertNotNull(items);
            Log.i(TAG, "source=" + source + " size=" + items.size());
            for (SearchSuggestApi.Item item : items) {
                Log.i(TAG, "  " + item.title + " | " + item.subtitle + " | " + item.query);
            }
        }
    }
}
