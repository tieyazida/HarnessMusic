package com.tieyazida.claudemusic;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.tieyazida.claudemusic.api.QQMusicLoginApi;
import com.tieyazida.claudemusic.model.LoginResult;
import com.tieyazida.claudemusic.model.UserProfile;
import com.tieyazida.claudemusic.player.AccountStore;
import com.tieyazida.claudemusic.util.TaskRunner;

/**
 * QQ 网页登录：在 App 内打开 QQ 互联授权页，用户用 QQ 帐号登录后
 * 拦截 y.qq.com 回调里的 code，换取 qm_keyst 并直接保存账号。
 *
 * <p>这样不需要另一台设备扫码，也不需要把本 App 注册到 QQ 互联
 * （授权发生在 QQ 音乐自己的 appid 下）。</p>
 */
public class QQWebLoginActivity extends AppCompatActivity {
    private WebView webView;
    private ProgressBar progress;
    private boolean handled;
    private boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_qq_web_login);

        progress = findViewById(R.id.web_login_progress);
        findViewById(R.id.web_login_back).setOnClickListener(v -> handleBack());

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);

        webView = findViewById(R.id.web_login_webview);
        cookieManager.setAcceptThirdPartyCookies(webView, true);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUserAgentString(QQMusicLoginApi.DESKTOP_UA);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request == null || request.getUrl() == null
                        ? null : request.getUrl().toString());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (handleUrl(url)) {
                    view.stopLoading();
                } else if (!destroyed) {
                    progress.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (destroyed || handled) {
                    return;
                }
                progress.setVisibility(View.GONE);
                // 兜底：页面自己完成登录后，直接读 y.qq.com 的 Cookie。
                if (url != null && url.contains("y.qq.com")) {
                    LoginResult result = QQMusicLoginApi.fromCookie(
                            CookieManager.getInstance().getCookie("https://y.qq.com"));
                    if (result != null) {
                        handled = true;
                        finishWithResult(result);
                    }
                }
            }
        });
        webView.loadUrl(QQMusicLoginApi.qqWebAuthUrl());
    }

    /** 拦截回调；返回 true 表示这个地址由我们处理，不再交给 WebView 加载。 */
    private boolean handleUrl(String url) {
        if (url == null || url.isEmpty() || handled || destroyed) {
            return false;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            // mqqapi:// / weixin:// 等客户端唤起无法把结果回传给本 WebView，避免死路。
            Toast.makeText(this, "请点页面里的「使用账号密码登录」", Toast.LENGTH_SHORT).show();
            return true;
        }
        if (!url.contains("wx_redirect.html")) {
            return false;
        }
        Uri uri = Uri.parse(url);
        if (!"1".equals(uri.getQueryParameter("login_type"))
                && !"2".equals(uri.getQueryParameter("login_type"))) {
            return false;
        }
        String error = uri.getQueryParameter("error");
        if (error != null && !error.isEmpty()) {
            handled = true;
            failAndRetry("QQ 授权被拒绝：" + error);
            return true;
        }
        String code = uri.getQueryParameter("code");
        if (code == null || code.isEmpty()) {
            String fragment = uri.getFragment();
            if (fragment != null && fragment.contains("code=")) {
                code = Uri.parse("https://claudemusic.local/?" + fragment)
                        .getQueryParameter("code");
            }
        }
        if (code == null || code.isEmpty()) {
            return false;
        }
        intercept(uri.getQueryParameter("login_type"), code);
        return true;
    }

    private void intercept(String loginType, String code) {
        handled = true;
        progress.setVisibility(View.VISIBLE);
        TaskRunner.run(() -> {
            LoginResult result = null;
            Exception error = null;
            try {
                result = "2".equals(loginType)
                        ? QQMusicLoginApi.wechatWebLogin(code)
                        : QQMusicLoginApi.qqWebLogin(code);
            } catch (Exception e) {
                error = e;
            }
            final LoginResult done = result;
            final Exception failure = error;
            TaskRunner.runOnMain(() -> {
                if (destroyed) {
                    return;
                }
                if (failure != null) {
                    failAndRetry(messageOf(failure, "登录失败"));
                    return;
                }
                if (done == null || !done.isSuccess()) {
                    failAndRetry(done == null || done.message.isEmpty() ? "登录失败" : done.message);
                    return;
                }
                finishWithResult(done);
            });
        });
    }

    private void finishWithResult(final LoginResult result) {
        final AccountStore store = AccountStore.get(this);
        // 先保存 Cookie，资料拉取失败或超时都不会影响登录态。
        AccountStore.Account saved = store.save(result, null);
        if (saved == null) {
            failAndRetry("登录状态保存失败");
            return;
        }
        progress.setVisibility(View.VISIBLE);
        TaskRunner.run(() -> {
            UserProfile profile = null;
            try {
                profile = QQMusicLoginApi.fetchProfile(result);
            } catch (Exception ignored) {
            }
            final AccountStore.Account account = profile == null
                    ? saved : store.save(result, profile);
            TaskRunner.runOnMain(() -> {
                if (destroyed) {
                    return;
                }
                if (account == null) {
                    failAndRetry("登录状态保存失败");
                    return;
                }
                Toast.makeText(this, "登录成功", Toast.LENGTH_SHORT).show();
                setResult(RESULT_OK);
                finish();
            });
        });
    }

    private void failAndRetry(String message) {
        handled = false;
        progress.setVisibility(View.GONE);
        if (destroyed || isFinishing()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.login_qq_web_failed)
                .setMessage(message == null || message.isEmpty() ? "登录失败" : message)
                .setPositiveButton(R.string.login_qq_web_retry, (dialog, which) -> reloadAuth())
                .setNegativeButton(R.string.login_qq_web_close, (dialog, which) -> finish())
                .show();
    }

    private void reloadAuth() {
        handled = false;
        progress.setVisibility(View.VISIBLE);
        if (webView != null) {
            webView.loadUrl(QQMusicLoginApi.qqWebAuthUrl());
        }
    }

    private static String messageOf(Exception error, String fallback) {
        if (error == null) {
            return fallback;
        }
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? fallback : message.trim();
    }

    private void handleBack() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            finish();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        handleBack();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
