package com.tieyazida.claudemusic;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.imageview.ShapeableImageView;
import com.tieyazida.claudemusic.api.LoginManager;
import com.tieyazida.claudemusic.api.MusicSourceEngine;
import com.tieyazida.claudemusic.api.QQMusicLoginApi;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.model.UserProfile;
import com.tieyazida.claudemusic.player.AccountStore;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.util.ColorUtil;
import com.tieyazida.claudemusic.util.CookieUtil;
import com.tieyazida.claudemusic.util.ImageLoader;
import com.tieyazida.claudemusic.util.TaskRunner;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MineFragment extends Fragment {

    /** 头像地址 -> 平均色，避免每次切换页面都重新计算。 */
    private static final LruCache<String, Integer> AVATAR_COLORS = new LruCache<>(24);
    /** 每个 QQ 账号本次进程内只尝试补拉一次资料，避免页面切换时反复请求。 */
    private static final Set<String> QQ_PROFILE_ATTEMPTS =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    private String pendingCoverPlaylist;
    private ProgressDialog importProgressDialog;

    private final ActivityResultLauncher<String> coverPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null && pendingCoverPlaylist != null) {
                    LibraryStore.get(requireContext()).savePlaylistCover(pendingCoverPlaylist, uri.toString());
                    pendingCoverPlaylist = null;
                    View v = getView();
                    if (v != null) {
                        refreshPlaylists(v);
                    }
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.fragment_mine, container, false);

        // 头像背景占屏幕高度的一半。
        View header = v.findViewById(R.id.mine_header);
        ViewGroup.LayoutParams headerLp = header.getLayoutParams();
        headerLp.height = Math.round(getResources().getDisplayMetrics().heightPixels * 0.5f);
        header.setLayoutParams(headerLp);

        // 页面已顶到状态栏，给标题栏补上状态栏高度。
        View topBar = v.findViewById(R.id.mine_top_bar);
        ViewCompat.setOnApplyWindowInsetsListener(v, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.statusBars());
            topBar.setPadding(dp(20), bars.top + dp(18), dp(20), dp(8));
            return insets;
        });
        ViewCompat.requestApplyInsets(v);

        // 屏幕高度变化时重新计算底部留白，保证滚动终点正确。
        v.addOnLayoutChangeListener((view, left, top, right, bottom,
                                     oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom - top != oldBottom - oldTop) {
                updateScrollSpacer(view);
            }
        });

        v.findViewById(R.id.mine_favorite).setOnClickListener(x ->
                startActivity(SongListActivity.intent(requireContext(), SongListActivity.TYPE_FAVORITE)));

        v.findViewById(R.id.mine_history).setOnClickListener(x ->
                startActivity(SongListActivity.intent(requireContext(), SongListActivity.TYPE_HISTORY)));

        v.findViewById(R.id.mine_local).setOnClickListener(x ->
                startActivity(SongListActivity.intent(requireContext(), SongListActivity.TYPE_LOCAL)));

        v.findViewById(R.id.mine_download).setOnClickListener(x ->
                startActivity(SongListActivity.intent(requireContext(), SongListActivity.TYPE_DOWNLOAD)));

        v.findViewById(R.id.mine_add_playlist).setOnClickListener(x -> showCreatePlaylistDialog());
        v.findViewById(R.id.mine_import_playlist).setOnClickListener(x -> showImportPlaylistDialog());
        v.findViewById(R.id.mine_search).setOnClickListener(x ->
                startActivity(new Intent(requireContext(), SearchActivity.class)));
        v.findViewById(R.id.mine_settings).setOnClickListener(x ->
                SettingsDrawer.show(requireContext()));
        v.findViewById(R.id.mine_user_card).setOnClickListener(x -> {
            Intent intent = new Intent(requireContext(), LoginActivity.class);
            AccountStore.Account current = AccountStore.get(requireContext()).current();
            if (current != null && current.source != null && !current.source.isEmpty()) {
                intent.putExtra("source", current.source);
            }
            startActivity(intent);
        });

        refreshAccount(v);
        refreshPlaylists(v);
        return v;
    }

    @Override
    public void onResume() {
        super.onResume();
        View v = getView();
        if (v != null) {
            refreshAccount(v);
            refreshPlaylists(v);
        }
    }

    /** 根据本地保存的登录态刷新头像、昵称与平台，并让头像背景跟随头像平均色。 */
    private void refreshAccount(View v) {
        ShapeableImageView avatar = v.findViewById(R.id.mine_user_avatar);
        TextView name = v.findViewById(R.id.mine_user_name);
        TextView sub = v.findViewById(R.id.mine_user_sub);
        AccountStore.Account account = AccountStore.get(requireContext()).current();
        if (account == null) {
            avatar.setImageResource(R.drawable.ic_mine_white);
            name.setText(R.string.login_now);
            sub.setText(R.string.not_logged);
            applyHeaderColor(ContextCompat.getColor(requireContext(), R.color.bg_gray));
            return;
        }

        final String avatarUrl = account.avatar == null ? "" : account.avatar;
        name.setText(account.displayName());
        String platform = account.platformName();
        sub.setText(platform == null || platform.isEmpty() ? getString(R.string.not_logged) : platform);

        Integer cached = AVATAR_COLORS.get(avatarUrl);
        applyHeaderColor(cached != null
                ? cached
                : ContextCompat.getColor(requireContext(), R.color.netease_red));

        maybeRefreshQqProfile(account);

        ImageLoader.load(avatar, avatarUrl, R.drawable.ic_mine_white, bitmap -> {
            if (bitmap == null || avatarUrl.isEmpty()) {
                return;
            }
            TaskRunner.run(() -> {
                final int average = ColorUtil.averageColor(bitmap);
                AVATAR_COLORS.put(avatarUrl, average);
                TaskRunner.runOnMain(() -> {
                    if (!isAdded()) {
                        return;
                    }
                    AccountStore.Account current = AccountStore.get(requireContext()).current();
                    if (current != null && avatarUrl.equals(current.avatar)) {
                        applyHeaderColor(average);
                    }
                });
            });
        });
    }

    /** 历史 QQ 账号只存了 Cookie 时，后台补拉一次头像与昵称。 */
    private void maybeRefreshQqProfile(final AccountStore.Account account) {
        if (account == null || !LoginManager.QQMUSIC.equals(account.source)) {
            return;
        }
        if (account.avatar != null && !account.avatar.trim().isEmpty()) {
            return;
        }
        final String cookie = account.cookie == null ? "" : account.cookie.trim();
        if (cookie.isEmpty()) {
            return;
        }
        final String key = Integer.toHexString(cookie.hashCode());
        if (!QQ_PROFILE_ATTEMPTS.add(key)) {
            return;
        }
        final Context context = requireContext().getApplicationContext();
        final String userId = account.userId == null ? "" : account.userId;
        TaskRunner.run(() -> {
            UserProfile profile = QQMusicLoginApi.fetchProfile(cookie, userId);
            if (profile == null || profile.avatarUrl == null
                    || profile.avatarUrl.trim().isEmpty()) {
                return;
            }
            AccountStore.get(context).updateProfile(LoginManager.QQMUSIC, profile);
            TaskRunner.runOnMain(() -> {
                if (!isAdded()) {
                    return;
                }
                View view = getView();
                if (view != null) {
                    refreshAccount(view);
                }
            });
        });
    }

    /** 用头像平均色绘制顶部背景（底部稍微压暗，保证白色文字清晰）。 */
    private void applyHeaderColor(int color) {
        View v = getView();
        if (v == null) {
            return;
        }
        View header = v.findViewById(R.id.mine_header);
        int base = limitLuminance(color, 130);
        int dark = blend(base, Color.BLACK, 0.42f);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{base, dark});
        header.setBackground(bg);
    }

    /** 平均色过亮时按比例压暗，保留原色相。 */
    private static int limitLuminance(int color, int maxLuminance) {
        double luminance = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color);
        if (luminance <= maxLuminance || luminance <= 0) {
            return color;
        }
        double ratio = maxLuminance / luminance;
        return Color.rgb((int) (Color.red(color) * ratio),
                (int) (Color.green(color) * ratio),
                (int) (Color.blue(color) * ratio));
    }

    private static int blend(int from, int to, float ratio) {
        float inverse = 1f - ratio;
        return Color.rgb(
                (int) (Color.red(from) * inverse + Color.red(to) * ratio),
                (int) (Color.green(from) * inverse + Color.green(to) * ratio),
                (int) (Color.blue(from) * inverse + Color.blue(to) * ratio));
    }

    private void showCreatePlaylistDialog() {
        EditText input = new EditText(requireContext());
        input.setHint("歌单名称");
        new AlertDialog.Builder(requireContext())
                .setTitle("创建歌单")
                .setView(input)
                .setPositiveButton("创建", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        LibraryStore.get(requireContext()).createPlaylist(name);
                        View v = getView();
                        if (v != null) {
                            refreshPlaylists(v);
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showRenamePlaylistDialog(String oldName, View root) {
        EditText input = new EditText(requireContext());
        input.setText(oldName);
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(requireContext())
                .setTitle("重命名歌单")
                .setView(input)
                .setPositiveButton("保存", (d, w) -> {
                    String newName = input.getText().toString().trim();
                    if (newName.isEmpty()) {
                        Toast.makeText(requireContext(), "歌单名称不能为空", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (newName.equals(oldName)) {
                        return;
                    }
                    if (LibraryStore.get(requireContext()).renamePlaylist(oldName, newName)) {
                        refreshPlaylists(root);
                    } else {
                        Toast.makeText(requireContext(), "已存在同名歌单", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showImportPlaylistDialog() {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, 0);

        AccountStore.Account account = AccountStore.get(requireContext()).current();

        // 新增：一键导入当前登录账号的全部歌单。
        LinearLayout accountRow = new LinearLayout(requireContext());
        accountRow.setOrientation(LinearLayout.VERTICAL);
        TypedValue rowBg = new TypedValue();
        requireContext().getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, rowBg, true);
        accountRow.setBackgroundResource(rowBg.resourceId);
        accountRow.setPadding(0, dp(6), dp(8), dp(10));

        TextView accountTitle = new TextView(requireContext());
        accountTitle.setText("导入当前账号所有歌单");
        accountTitle.setTextSize(16);
        accountTitle.setTextColor(ContextCompat.getColor(requireContext(), R.color.netease_red));
        accountRow.addView(accountTitle);

        TextView accountSub = new TextView(requireContext());
        accountSub.setText(account == null
                ? "未登录，点击后请先登录账号"
                : account.platformName() + " · " + account.displayName() + "，自动读取全部歌单");
        accountSub.setTextSize(12);
        accountSub.setTextColor(Color.rgb(117, 117, 117));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(2);
        accountRow.addView(accountSub, subLp);
        box.addView(accountRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View accountDivider = new View(requireContext());
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dividerLp.bottomMargin = dp(4);
        accountDivider.setLayoutParams(dividerLp);
        accountDivider.setBackgroundColor(Color.rgb(224, 224, 224));
        box.addView(accountDivider);

        EditText linkInput = new EditText(requireContext());
        linkInput.setHint("粘贴 QQ / 酷狗 / 网易云歌单链接");
        linkInput.setSingleLine(true);
        linkInput.setHorizontallyScrolling(true);
        LinearLayout.LayoutParams linkLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        linkLp.topMargin = dp(8);
        box.addView(linkInput, linkLp);

        EditText tokenInput = new EditText(requireContext());
        tokenInput.setHint("网易云 MUSIC_U Token（可选）");
        tokenInput.setSingleLine(true);
        tokenInput.setHorizontallyScrolling(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        box.addView(tokenInput, lp);

        TextView tip = new TextView(requireContext());
        tip.setText("支持：y.qq.com 歌单、m.kugou.com/songlist/gcid_…、music.163.com 歌单或数字 ID");
        tip.setTextSize(12);
        tip.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tipLp.topMargin = dp(10);
        box.addView(tip, tipLp);

        ScrollView scroll = new ScrollView(requireContext());
        scroll.addView(box);

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle("导入歌单")
                .setView(scroll)
                .setPositiveButton("导入", (d, w) -> {
                    String raw = linkInput.getText().toString().trim();
                    if (raw.isEmpty()) {
                        Toast.makeText(requireContext(), "请填写歌单链接", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String token = tokenInput.getText().toString().trim();
                    doImportPlaylist(raw, token);
                })
                .setNegativeButton("取消", null)
                .create();
        accountRow.setOnClickListener(x -> {
            dialog.dismiss();
            showAccountPlaylistsImport();
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
    }

    /** 读取当前账号的歌单列表，确认后一次性全部导入。 */
    private void showAccountPlaylistsImport() {
        AccountStore.Account account = AccountStore.get(requireContext()).current();
        if (account == null || account.cookie == null || account.cookie.trim().isEmpty()) {
            Toast.makeText(requireContext(), "请先在「我的」页登录账号", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(requireContext(), "正在读取当前账号歌单…", Toast.LENGTH_SHORT).show();
        final Context appContext = requireContext().getApplicationContext();
        TaskRunner.run(() -> {
            try {
                List<MusicSourceEngine.AccountPlaylist> playlists =
                        MusicSourceEngine.getAccountPlaylists(account.source, account.cookie,
                                account.userId);
                int totalSongs = 0;
                for (MusicSourceEngine.AccountPlaylist p : playlists) {
                    totalSongs += p.total;
                }
                final int total = totalSongs;
                TaskRunner.runOnMain(() -> {
                    if (!isAdded()) {
                        return;
                    }
                    if (playlists.isEmpty()) {
                        Toast.makeText(requireContext(), "当前账号没有可导入的歌单",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new AlertDialog.Builder(requireContext())
                            .setTitle("导入当前账号所有歌单")
                            .setMessage("账号：" + account.displayName()
                                    + "（" + account.platformName() + "）\n"
                                    + "共 " + playlists.size() + " 个歌单"
                                    + (total > 0 ? "，约 " + total + " 首" : "")
                                    + "。\n\n已导入过的歌单会自动跳过。")
                            .setPositiveButton("全部导入", (d, w) ->
                                    doImportAllAccountPlaylists(account, playlists, appContext))
                            .setNegativeButton("取消", null)
                            .show();
                });
            } catch (Exception e) {
                final String msg = e.getMessage();
                TaskRunner.runOnMain(() -> Toast.makeText(appContext,
                        msg == null || msg.isEmpty() ? "读取账号歌单失败" : msg,
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private void doImportAllAccountPlaylists(AccountStore.Account account,
                                             List<MusicSourceEngine.AccountPlaylist> playlists,
                                             Context appContext) {
        updateImportProgress("准备导入 " + playlists.size() + " 个歌单…");
        TaskRunner.run(() -> {
            LibraryStore store = LibraryStore.get(appContext);
            int imported = 0;
            int skipped = 0;
            int failed = 0;
            int songsAdded = 0;
            List<String> failedNames = new ArrayList<>();

            for (int i = 0; i < playlists.size(); i++) {
                MusicSourceEngine.AccountPlaylist playlist = playlists.get(i);
                if (isSourceImported(store, playlist)) {
                    skipped++;
                    continue;
                }
                final int index = i + 1;
                final String progressName = playlist.name.isEmpty()
                        ? "未命名歌单" : playlist.name;
                TaskRunner.runOnMain(() -> updateImportProgress(
                        "正在导入 " + index + "/" + playlists.size() + "：" + progressName));
                try {
                    MusicSourceEngine.PlaylistInfo info = MusicSourceEngine.getAccountPlaylist(
                            playlist, account.cookie, account.userId);
                    if (info.songs.isEmpty()) {
                        failed++;
                        failedNames.add(progressName);
                        continue;
                    }
                    String base = info.name.isEmpty() ? playlist.name : info.name;
                    if (base == null || base.trim().isEmpty()) {
                        base = "导入歌单";
                    }
                    String name = uniquePlaylistName(store, base.trim());
                    int added = store.createPlaylistWithSongs(name, info.songs);
                    String token = "netease".equals(info.source)
                            ? CookieUtil.get(CookieUtil.parse(account.cookie), "MUSIC_U")
                            : "";
                    store.savePlaylistSource(name, info.source,
                            "qq".equals(info.source) ? "qq:" + playlist.id : playlist.id,
                            numericId(playlist.id), token);
                    imported++;
                    songsAdded += added;
                } catch (Exception e) {
                    failed++;
                    failedNames.add(progressName);
                }
            }

            final int doneImported = imported;
            final int doneSkipped = skipped;
            final int doneFailed = failed;
            final int doneSongs = songsAdded;
            final List<String> failures = failedNames;
            TaskRunner.runOnMain(() -> {
                dismissImportProgress();
                if (!isAdded()) {
                    return;
                }
                StringBuilder message = new StringBuilder("已导入 ")
                        .append(doneImported).append(" 个歌单，共 ")
                        .append(doneSongs).append(" 首");
                if (doneSkipped > 0) {
                    message.append("\n跳过已导入：").append(doneSkipped).append(" 个");
                }
                if (doneFailed > 0) {
                    message.append("\n失败：").append(doneFailed).append(" 个");
                    if (!failures.isEmpty()) {
                        int show = Math.min(3, failures.size());
                        message.append("（")
                                .append(TextUtils.join("、", failures.subList(0, show)))
                                .append(failures.size() > show ? " 等" : "")
                                .append("）");
                    }
                }
                new AlertDialog.Builder(requireContext())
                        .setTitle("导入完成")
                        .setMessage(message.toString())
                        .setPositiveButton("好", null)
                        .show();
                View v = getView();
                if (v != null) {
                    refreshPlaylists(v);
                }
            });
        });
    }

    /** 已经导入过同一平台的同一歌单时跳过，避免重复导入。 */
    private static boolean isSourceImported(LibraryStore store,
                                            MusicSourceEngine.AccountPlaylist playlist) {
        for (String name : store.getPlaylists()) {
            LibraryStore.PlaylistSource source = store.getPlaylistSource(name);
            if (source == null) {
                continue;
            }
            String raw = source.raw == null ? "" : source.raw;
            boolean sameType = playlist.source.equals(source.type);
            boolean sameRaw = rawContainsSongListId(raw, playlist.id);
            if (!sameType && !sameRaw) {
                continue;
            }
            if (sameRaw) {
                return true;
            }
            if (source.id > 0 && playlist.id.equals(String.valueOf(source.id))) {
                return true;
            }
        }
        return false;
    }

    /** 只在完整 ID 边界上匹配，避免歌单 123 误命中链接里的 12345。 */
    private static boolean rawContainsSongListId(String raw, String id) {
        if (raw == null || raw.isEmpty() || id == null || id.isEmpty()) {
            return false;
        }
        if (raw.equals(id)) {
            return true;
        }
        return Pattern.compile("(^|[^0-9])" + Pattern.quote(id) + "([^0-9]|$)")
                .matcher(raw)
                .find();
    }

    private static String uniquePlaylistName(LibraryStore store, String base) {
        String name = base;
        int suffix = 2;
        while (store.getPlaylists().contains(name)) {
            name = base + " (" + suffix + ")";
            suffix++;
        }
        return name;
    }

    private static long numericId(String value) {
        try {
            return Long.parseLong(value);
        } catch (Exception e) {
            return 0;
        }
    }

    private void updateImportProgress(String message) {
        if (!isAdded()) {
            return;
        }
        if (importProgressDialog == null) {
            importProgressDialog = new ProgressDialog(requireContext());
            importProgressDialog.setProgressStyle(ProgressDialog.STYLE_SPINNER);
            importProgressDialog.setCancelable(false);
            importProgressDialog.show();
        }
        importProgressDialog.setMessage(message);
    }

    private void dismissImportProgress() {
        if (importProgressDialog != null) {
            importProgressDialog.dismiss();
            importProgressDialog = null;
        }
    }

    @Override
    public void onDestroyView() {
        dismissImportProgress();
        super.onDestroyView();
    }

    private void doImportPlaylist(String raw, String token) {
        Toast.makeText(requireContext(), "正在导入歌单…", Toast.LENGTH_SHORT).show();
        TaskRunner.run(() -> {
            try {
                MusicSourceEngine.PlaylistInfo info = MusicSourceEngine.importPlaylist(raw, token);
                if (info.songs.isEmpty()) {
                    final String emptyMsg = info.note.isEmpty() ? "歌单为空或导入失败" : info.note;
                    TaskRunner.runOnMain(() ->
                            Toast.makeText(requireContext(), emptyMsg, Toast.LENGTH_SHORT).show());
                    return;
                }
                LibraryStore store = LibraryStore.get(requireContext());
                String base = info.name.isEmpty() ? "导入歌单" : info.name;
                String name = base;
                int suffix = 2;
                while (store.getPlaylists().contains(name)) {
                    name = base + " (" + suffix + ")";
                    suffix++;
                }
                // 一次性写入并保持平台返回的顺序（逐首 addSongToPlaylist 会把顺序倒过来）。
                store.createPlaylistWithSongs(name, info.songs);
                long id = 0;
                if ("netease".equals(info.source)) {
                    if (raw.matches("\\d+")) {
                        id = Long.parseLong(raw);
                    } else {
                        Matcher m = Pattern.compile("(?:[?&]id=|/playlist/)(\\d+)").matcher(raw);
                        if (m.find()) {
                            id = Long.parseLong(m.group(1));
                        }
                    }
                }
                store.savePlaylistSource(name, info.source, raw, id, token);
                final String tipText = info.note.isEmpty()
                        ? "已导入 " + info.songs.size() + " 首"
                        : "已导入 " + info.songs.size() + " 首（" + info.note + "）";
                TaskRunner.runOnMain(() -> {
                    Toast.makeText(requireContext(), tipText, Toast.LENGTH_LONG).show();
                    View v = getView();
                    if (v != null) {
                        refreshPlaylists(v);
                    }
                });
            } catch (Exception e) {
                final String msg = e.getMessage();
                TaskRunner.runOnMain(() ->
                        Toast.makeText(requireContext(),
                                msg == null || msg.isEmpty() ? "导入失败" : msg,
                                Toast.LENGTH_SHORT).show());
            }
        });
    }

    private int playlistRefreshSeq;

    /**
     * 后台解析歌单，再回主线程渲染。
     *
     * <p>本地歌单可能很大（实测单份 JSON 近 1 MB、上千首歌）。旧实现直接在
     * onResume 里解析，会阻塞主线程超过 5 秒导致 ANR（表现为启动后“闪退”）。</p>
     */
    private void refreshPlaylists(View v) {
        LinearLayout container = v.findViewById(R.id.mine_playlist_container);
        if (container == null) {
            return;
        }
        final int seq = ++playlistRefreshSeq;
        final LibraryStore store = LibraryStore.get(requireContext());
        TaskRunner.run(() -> {
            Map<String, List<Song>> snapshot = store.getPlaylistsSnapshot();
            List<String> names = new ArrayList<>(snapshot.keySet());
            List<String> covers = new ArrayList<>(names.size());
            for (String name : names) {
                String coverUrl = store.getPlaylistCover(name);
                if (coverUrl == null || coverUrl.isEmpty()) {
                    List<Song> songs = snapshot.get(name);
                    coverUrl = songs == null || songs.isEmpty() ? "" : songs.get(0).pic;
                }
                covers.add(coverUrl == null ? "" : coverUrl);
            }
            TaskRunner.runOnMain(() -> {
                if (seq != playlistRefreshSeq || !isAdded() || getView() != v) {
                    return;
                }
                renderPlaylists(v, container, names, covers);
            });
        });
    }

    private void renderPlaylists(View v, LinearLayout container,
                                 List<String> names, List<String> covers) {
        container.removeAllViews();
        int textColor = ContextCompat.getColor(requireContext(), R.color.text_primary);
        boolean first = true;
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            if (!first) {
                View divider = new View(requireContext());
                LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
                dividerLp.leftMargin = dp(20);
                dividerLp.rightMargin = dp(20);
                divider.setLayoutParams(dividerLp);
                divider.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.divider));
                container.addView(divider);
            }
            first = false;

            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(20), dp(10), dp(20), dp(10));
            TypedValue tv = new TypedValue();
            requireContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            row.setBackgroundResource(tv.resourceId);

            ShapeableImageView cover = new ShapeableImageView(requireContext());
            cover.setShapeAppearanceModel(
                    com.google.android.material.shape.ShapeAppearanceModel.builder()
                            .setAllCornerSizes(dp(8))
                            .build());
            cover.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            row.addView(cover);

            ImageLoader.load(cover, covers.get(i), R.drawable.ic_music_note);

            TextView text = new TextView(requireContext());
            text.setText(name);
            text.setTextColor(textColor);
            text.setTextSize(15);
            LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            textLp.leftMargin = dp(16);
            text.setLayoutParams(textLp);
            row.addView(text);

            row.setOnClickListener(x ->
                    startActivity(SongListActivity.playlistIntent(requireContext(), name)));
            row.setOnLongClickListener(x -> {
                new AlertDialog.Builder(requireContext())
                        .setTitle(name)
                        .setItems(new String[]{"重命名", "设置封面", "删除歌单"}, (d, which) -> {
                            if (which == 0) {
                                showRenamePlaylistDialog(name, v);
                            } else if (which == 1) {
                                pendingCoverPlaylist = name;
                                coverPicker.launch("image/*");
                            } else {
                                new AlertDialog.Builder(requireContext())
                                        .setTitle("删除歌单")
                                        .setMessage("确定删除歌单「" + name + "」吗？")
                                        .setPositiveButton("删除", (d2, w2) -> {
                                            LibraryStore.get(requireContext()).deletePlaylist(name);
                                            refreshPlaylists(v);
                                        })
                                        .setNegativeButton("取消", null)
                                        .show();
                            }
                        })
                        .show();
                return true;
            });
            container.addView(row);
        }
        v.post(() -> {
            if (isAdded() && getView() == v) {
                updateScrollSpacer(v);
            }
        });
    }

    /**
     * 歌单较少时补足底部留白，让页面仍可滚动，且「我喜欢的音乐」最多停在屏幕顶部。
     */
    private void updateScrollSpacer(View scrollView) {
        View spacer = scrollView.findViewById(R.id.mine_scroll_spacer);
        View favorite = scrollView.findViewById(R.id.mine_favorite);
        if (spacer == null || favorite == null || !(scrollView instanceof ViewGroup)) {
            return;
        }
        int viewport = scrollView.getHeight();
        if (viewport <= 0) {
            return;
        }
        View content = ((ViewGroup) scrollView).getChildAt(0);
        if (content == null) {
            return;
        }
        int favoriteTop = relativeTop(favorite, content);
        int baseContentHeight = content.getHeight() - spacer.getHeight();
        int spacerHeight = Math.max(0, favoriteTop + viewport - baseContentHeight);

        ViewGroup.LayoutParams lp = spacer.getLayoutParams();
        if (lp.height != spacerHeight) {
            lp.height = spacerHeight;
            spacer.setLayoutParams(lp);
        }
    }

    /** 计算 view 相对 ancestor 的顶部偏移。 */
    private static int relativeTop(View view, View ancestor) {
        int top = 0;
        View current = view;
        while (current != null && current != ancestor) {
            top += current.getTop();
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return top;
    }

    private int dp(int value) {
        return (int) (getResources().getDisplayMetrics().density * value);
    }
}
