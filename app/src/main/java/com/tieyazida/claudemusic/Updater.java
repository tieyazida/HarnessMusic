package com.tieyazida.claudemusic;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.tieyazida.claudemusic.util.TaskRunner;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 版本更新：从 GitHub Releases 拉取最新版本，支持启动时静默检查与设置里手动检查，
 * 下载 APK 后交给系统安装器覆盖安装（包名与签名一致，可直接升级）。
 */
public final class Updater {

    /** 最新 release 接口；仓库公开，无需鉴权。 */
    private static final String API_LATEST =
            "https://api.github.com/repos/tieyazida/HarnessMusic/releases/latest";
    /** release 页面兜底地址。 */
    private static final String PAGE_LATEST =
            "https://github.com/tieyazida/HarnessMusic/releases/latest";
    /**
     * 加速前缀：国内直连 github 经常超时，按顺序换源，全部失败再回落到原始地址。
     * 用法就是「前缀 + 原始 URL」。
     */
    private static final String[] MIRRORS = {
            "https://gh-proxy.org/",
            "https://v6.gh-proxy.org/",
            "https://v4.gh-proxy.org/",
            "https://cdn.gh-proxy.org/",
            "https://axisnow.gh-proxy.org/",
            "https://ghfast.top/",
    };

    private static boolean checking;

    private Updater() {
    }

    /** 启动时检查：每次进入软件都查一次，失败静默，不打扰使用。 */
    public static void checkOnLaunch(final Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        fetch(activity, true);
    }

    /** 设置里手动检查：不做节流，结果一定有反馈。 */
    public static void checkManually(final Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        Toast.makeText(activity, R.string.update_checking, Toast.LENGTH_SHORT).show();
        fetch(activity, false);
    }

    private static void fetch(final Activity activity, final boolean silent) {
        if (checking) {
            return;
        }
        checking = true;
        final String current = currentVersion(activity);
        TaskRunner.run(() -> {
            ReleaseInfo info = null;
            Exception error = null;
            try {
                info = requestLatest();
            } catch (Exception e) {
                error = e;
            }
            final ReleaseInfo result = info;
            final Exception failure = error;
            TaskRunner.runOnMain(() -> {
                checking = false;
                if (activity.isFinishing()) {
                    return;
                }
                if (failure != null || result == null) {
                    if (!silent) {
                        Toast.makeText(activity, R.string.update_failed, Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
                if (compareVersion(result.version, current) <= 0) {
                    if (!silent) {
                        Toast.makeText(activity, R.string.update_latest, Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
                if (TextUtils.isEmpty(result.apkUrl)) {
                    if (!silent) {
                        Toast.makeText(activity, R.string.update_no_apk, Toast.LENGTH_SHORT).show();
                    }
                    return;
                }
                showUpdateDialog(activity, result, current);
            });
        });
    }

    /** 版本号比较：逐段按数字比较，缺位当 0。 */
    private static int compareVersion(String a, String b) {
        String[] left = (a == null ? "" : a).trim().replaceFirst("^[vV]", "").split("\\.");
        String[] right = (b == null ? "" : b).trim().replaceFirst("^[vV]", "").split("\\.");
        int size = Math.max(left.length, right.length);
        for (int i = 0; i < size; i++) {
            int x = parsePart(left, i);
            int y = parsePart(right, i);
            if (x != y) {
                return x > y ? 1 : -1;
            }
        }
        return 0;
    }

    private static int parsePart(String[] parts, int index) {
        if (index >= parts.length) {
            return 0;
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < parts[index].length(); i++) {
            char c = parts[index].charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else {
                break;
            }
        }
        if (digits.length() == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String currentVersion(Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    /** 拉取并解析最新 release：先直连，失败再依次走加速源。 */
    private static ReleaseInfo requestLatest() throws Exception {
        Exception last = null;
        for (String url : candidates(API_LATEST, true)) {
            try {
                return requestLatestOnce(url);
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new IllegalStateException("no mirror");
    }

    /**
     * 拼出候选地址列表。
     * directFirst=true 时先直连（查版本号用，直连最快且缓存友好），
     * 否则加速源优先、直连兜底（下 APK 用，大文件直连最容易断）。
     */
    private static String[] candidates(String original, boolean directFirst) {
        int n = MIRRORS.length;
        String[] out = new String[n + 1];
        int k = 0;
        if (directFirst) {
            out[k++] = original;
        }
        for (String mirror : MIRRORS) {
            out[k++] = mirror + original;
        }
        if (!directFirst) {
            out[k] = original;
        }
        return out;
    }

    private static ReleaseInfo requestLatestOnce(String apiUrl) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(apiUrl).openConnection();
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(8000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "HarnessMusic-Android");
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code);
            }
            StringBuilder sb = new StringBuilder();
            try (InputStream in = conn.getInputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    sb.append(new String(buffer, 0, n, "UTF-8"));
                }
            }
            JSONObject json = new JSONObject(sb.toString());
            ReleaseInfo info = new ReleaseInfo();
            info.version = json.optString("tag_name", "");
            info.notes = json.optString("body", "");
            info.pageUrl = json.optString("html_url", "");
            long size = 0L;
            JSONArray assets = json.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) {
                        continue;
                    }
                    String name = asset.optString("name", "");
                    if (name.toLowerCase().endsWith(".apk")) {
                        info.apkUrl = asset.optString("browser_download_url", "");
                        size = asset.optLong("size", 0L);
                        break;
                    }
                }
            }
            info.size = size;
            return info;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 更新提示弹窗：版本号 + 更新说明 + 稍后 / 立即更新。 */
    private static void showUpdateDialog(final Activity activity, final ReleaseInfo info,
                                         String current) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_love_panel);
        int pad = dp(activity, 20);
        box.setPadding(pad, dp(activity, 22), pad, dp(activity, 14));

        TextView title = new TextView(activity);
        title.setText(activity.getString(R.string.update_found, info.version));
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(title);

        TextView subtitle = new TextView(activity);
        subtitle.setText(activity.getString(R.string.update_current, current));
        subtitle.setTextColor(ContextCompat.getColor(activity, R.color.text_secondary));
        subtitle.setTextSize(12);
        subtitle.setPadding(0, dp(activity, 6), 0, 0);
        box.addView(subtitle);

        if (!TextUtils.isEmpty(info.notes)) {
            ScrollView scroll = new ScrollView(activity);
            LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            scrollLp.topMargin = dp(activity, 12);
            scroll.setLayoutParams(scrollLp);

            TextView notes = new TextView(activity);
            notes.setText(info.notes.trim());
            notes.setTextColor(ContextCompat.getColor(activity, R.color.text_primary));
            notes.setTextSize(13);
            notes.setLineSpacing(dp(activity, 3), 1f);
            scroll.addView(notes);
            box.addView(scroll);
        }

        // 立即更新：整行红色胶囊
        TextView now = capsule(activity, activity.getString(R.string.update_now), true);
        LinearLayout.LayoutParams nowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44));
        nowLp.topMargin = dp(activity, 20);
        now.setLayoutParams(nowLp);
        now.setOnClickListener(v -> {
            dialog.dismiss();
            startDownload(activity, info);
        });
        box.addView(now);

        // 次要操作并排：稍后 / 去网页下载（加速源抽风时的退路）
        LinearLayout secondary = new LinearLayout(activity);
        secondary.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams secondaryLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        secondaryLp.topMargin = dp(activity, 10);
        secondary.setLayoutParams(secondaryLp);

        TextView later = capsule(activity, activity.getString(R.string.update_later), false);
        LinearLayout.LayoutParams laterLp = new LinearLayout.LayoutParams(0, dp(activity, 42), 1f);
        laterLp.rightMargin = dp(activity, 10);
        later.setLayoutParams(laterLp);
        later.setOnClickListener(v -> dialog.dismiss());
        secondary.addView(later);

        TextView web = capsule(activity, activity.getString(R.string.update_open_web), false);
        web.setLayoutParams(new LinearLayout.LayoutParams(0, dp(activity, 42), 1f));
        web.setOnClickListener(v -> {
            dialog.dismiss();
            openPage(activity, info.pageUrl);
        });
        secondary.addView(web);
        box.addView(secondary);

        dialog.setContentView(box);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.CENTER);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.55f);
            int width = Math.min(Math.round(activity.getResources()
                    .getDisplayMetrics().widthPixels * 0.88f), dp(activity, 380));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        Window shown = dialog.getWindow();
        if (shown != null) {
            int width = Math.min(Math.round(activity.getResources()
                    .getDisplayMetrics().widthPixels * 0.88f), dp(activity, 380));
            shown.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /** 下载 APK：带进度弹窗，完成后交给系统安装器。 */
    private static void startDownload(final Activity activity, final ReleaseInfo info) {
        final Dialog progressDialog = new Dialog(activity);
        progressDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_love_panel);
        int pad = dp(activity, 20);
        box.setPadding(pad, dp(activity, 20), pad, dp(activity, 18));

        final TextView label = new TextView(activity);
        label.setTextColor(Color.WHITE);
        label.setTextSize(14);
        label.setText(activity.getString(R.string.update_downloading, 0));
        box.addView(label);

        final ProgressBar bar = new ProgressBar(activity, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 6));
        barLp.topMargin = dp(activity, 14);
        bar.setLayoutParams(barLp);
        box.addView(bar);

        final File dir = new File(activity.getCacheDir(), "update");
        if (!dir.exists() && !dir.mkdirs()) {
            Toast.makeText(activity, R.string.update_download_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        final TextView pathLabel = new TextView(activity);
        pathLabel.setTextColor(ContextCompat.getColor(activity, R.color.text_hint));
        pathLabel.setTextSize(10);
        pathLabel.setPadding(0, dp(activity, 10), 0, 0);
        pathLabel.setText(activity.getString(R.string.update_download_path,
                dir.getAbsolutePath()));
        box.addView(pathLabel);

        final TextView cacheTip = new TextView(activity);
        cacheTip.setTextColor(ContextCompat.getColor(activity, R.color.text_hint));
        cacheTip.setTextSize(10);
        cacheTip.setPadding(0, dp(activity, 4), 0, 0);
        cacheTip.setText(R.string.update_cache_tip);
        box.addView(cacheTip);

        progressDialog.setContentView(box);
        progressDialog.setCancelable(false);
        Window window = progressDialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.CENTER);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.55f);
            window.setLayout(Math.min(Math.round(activity.getResources()
                    .getDisplayMetrics().widthPixels * 0.8f), dp(activity, 320)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        progressDialog.show();

        final File apk = new File(dir, "HarnessMusic-" + info.version + ".apk");
        TaskRunner.run(() -> {
            Exception error = null;
            try {
                downloadWithFallback(info.apkUrl, apk, percent -> TaskRunner.runOnMain(() -> {
                    if (progressDialog.isShowing()) {
                        bar.setProgress(percent);
                        label.setText(activity.getString(R.string.update_downloading, percent));
                    }
                }));
            } catch (Exception e) {
                error = e;
            }
            final Exception failure = error;
            TaskRunner.runOnMain(() -> {
                if (progressDialog.isShowing()) {
                    progressDialog.dismiss();
                }
                if (activity.isFinishing()) {
                    return;
                }
                if (failure != null) {
                    showFallbackDialog(activity, info);
                    return;
                }
                install(activity, apk);
            });
        });
    }

    private interface Progress {
        void onProgress(int percent);
    }

    /** 依次尝试加速源，全部失败再直连原始地址。 */
    private static void downloadWithFallback(String url, File target, Progress progress)
            throws Exception {
        Exception last = null;
        for (String candidate : candidates(url, false)) {
            try {
                download(candidate, target, progress);
                return;
            } catch (Exception e) {
                last = e;
                progress.onProgress(0);
            }
        }
        throw last != null ? last : new IllegalStateException("no mirror");
    }

    /** 手动跟随跳转下载（GitHub 会 302 到 objects.githubusercontent.com）。 */
    private static void download(String url, File target, Progress progress) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(12000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "HarnessMusic-Android");
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code);
            }
            long total = conn.getContentLengthLong();
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[16384];
                long done = 0L;
                int lastPercent = -1;
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                    done += n;
                    if (total > 0) {
                        int percent = (int) (done * 100L / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            progress.onProgress(percent);
                        }
                    }
                }
                out.flush();
                // 代理返回错误页时长度会对不上，视为这次源失败，换下一个。
                if (total > 0 && done != total) {
                    throw new IllegalStateException("truncated " + done + "/" + total);
                }
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 胶囊按钮：primary=true 时是实心红，否则是半透明灰。 */
    private static TextView capsule(Context context, String text, boolean primary) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(14);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setIncludeFontPadding(false);
        view.setTextColor(Color.WHITE);
        view.setBackgroundResource(primary
                ? R.drawable.bg_update_capsule : R.drawable.bg_update_ghost);
        view.setTypeface(null, primary ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        view.setPadding(dp(context, 16), 0, dp(context, 16), 0);
        return view;
    }

    /** 自动下载失败时的退路：说明情况，并给一个「用浏览器下载」的按钮。 */
    private static void showFallbackDialog(final Activity activity, final ReleaseInfo info) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.bg_love_panel);
        int pad = dp(activity, 20);
        box.setPadding(pad, dp(activity, 22), pad, dp(activity, 14));

        TextView title = new TextView(activity);
        title.setText(R.string.update_download_failed);
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(title);

        TextView hint = new TextView(activity);
        hint.setText(R.string.update_download_failed_hint);
        hint.setTextColor(ContextCompat.getColor(activity, R.color.text_secondary));
        hint.setTextSize(12);
        hint.setPadding(0, dp(activity, 8), 0, 0);
        box.addView(hint);

        TextView web = capsule(activity, activity.getString(R.string.update_open_web), true);
        LinearLayout.LayoutParams webLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44));
        webLp.topMargin = dp(activity, 18);
        web.setLayoutParams(webLp);
        web.setOnClickListener(v -> {
            dialog.dismiss();
            openPage(activity, info.pageUrl);
        });
        box.addView(web);

        TextView cancel = capsule(activity, activity.getString(R.string.update_later), false);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 42));
        cancelLp.topMargin = dp(activity, 10);
        cancel.setLayoutParams(cancelLp);
        cancel.setOnClickListener(v -> dialog.dismiss());
        box.addView(cancel);

        dialog.setContentView(box);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.CENTER);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.55f);
            window.setLayout(Math.min(Math.round(activity.getResources()
                    .getDisplayMetrics().widthPixels * 0.88f), dp(activity, 380)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    /** 打开 release 页面（浏览器里能直接下 APK，作为自动下载失败时的退路）。 */
    private static void openPage(Activity activity, String url) {
        String target = TextUtils.isEmpty(url) ? PAGE_LATEST : url;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, R.string.update_download_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /** 交给系统安装器；未授予「安装未知应用」时先跳到授权页。 */
    private static void install(Activity activity, File apk) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PackageManager pm = activity.getPackageManager();
                if (!pm.canRequestPackageInstalls()) {
                    Intent settings = new Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.getPackageName()));
                    activity.startActivity(settings);
                    Toast.makeText(activity, R.string.update_need_install_permission,
                            Toast.LENGTH_LONG).show();
                    return;
                }
            }
            Uri uri = FileProvider.getUriForFile(activity,
                    activity.getPackageName() + ".fileprovider", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, R.string.update_download_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    private static final class ReleaseInfo {
        String version = "";
        String notes = "";
        String pageUrl = "";
        String apkUrl = "";
        long size;
    }
}
