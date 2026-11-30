package com.tieyazida.claudemusic;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.imageview.ShapeableImageView;
import com.tieyazida.claudemusic.api.LoginManager;
import com.tieyazida.claudemusic.api.QQMusicLoginApi;
import com.tieyazida.claudemusic.model.LoginResult;
import com.tieyazida.claudemusic.model.LoginSession;
import com.tieyazida.claudemusic.model.UserProfile;
import com.tieyazida.claudemusic.player.AccountStore;
import com.tieyazida.claudemusic.util.ImageLoader;
import com.tieyazida.claudemusic.util.QrCodeUtil;
import com.tieyazida.claudemusic.util.TaskRunner;

/**
 * 登录页：网易云 / QQ 音乐 / 酷狗。二维码登录之外，QQ 音乐还支持
 * 手机号验证码和 QQ 网页授权两种免扫码方式。
 * 登录成功后保存 Cookie，并回填「我的」页头像与昵称。
 */
public class LoginActivity extends AppCompatActivity {
    private static final long POLL_INTERVAL_MS = 2000L;

    private AccountStore accountStore;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollRunnable = this::poll;

    private String source = LoginManager.NETEASE;
    private LoginSession session;
    private boolean polling;
    private boolean loading;
    private boolean pollInFlight;
    private boolean forceQr;
    private boolean destroyed;

    private TextView tabNetease;
    private TextView tabQqmusic;
    private TextView tabKugou;
    private View qrPanel;
    private View accountPanel;
    private ImageView qrImage;
    private ProgressBar qrProgress;
    private TextView qrStatus;
    private TextView qrTip;
    private TextView qrRefresh;
    private ShapeableImageView accountAvatar;
    private TextView accountNickname;
    private TextView accountSub;
    private TextView accountVip;
    private TextView relogin;
    private TextView logout;

    private View qqAltPanel;
    private EditText phoneInput;
    private EditText phoneCodeInput;
    private TextView phoneSendCode;
    private TextView phoneSubmit;
    private TextView phoneStatus;
    private TextView webLogin;
    private int codeCountdown;
    private final Runnable countdownRunnable = this::tickCountdown;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        accountStore = AccountStore.get(this);

        tabNetease = findViewById(R.id.login_tab_netease);
        tabQqmusic = findViewById(R.id.login_tab_qqmusic);
        tabKugou = findViewById(R.id.login_tab_kugou);
        qrPanel = findViewById(R.id.login_qr_panel);
        accountPanel = findViewById(R.id.login_account_panel);
        qrImage = findViewById(R.id.login_qr_image);
        qrProgress = findViewById(R.id.login_qr_progress);
        qrStatus = findViewById(R.id.login_qr_status);
        qrTip = findViewById(R.id.login_qr_tip);
        qrRefresh = findViewById(R.id.login_qr_refresh);
        accountAvatar = findViewById(R.id.login_account_avatar);
        accountNickname = findViewById(R.id.login_account_nickname);
        accountSub = findViewById(R.id.login_account_sub);
        accountVip = findViewById(R.id.login_account_vip);
        relogin = findViewById(R.id.login_relogin);
        logout = findViewById(R.id.login_logout);
        qqAltPanel = findViewById(R.id.login_qq_alt);
        phoneInput = findViewById(R.id.login_phone_input);
        phoneCodeInput = findViewById(R.id.login_phone_code_input);
        phoneSendCode = findViewById(R.id.login_send_code);
        phoneSubmit = findViewById(R.id.login_phone_submit);
        phoneStatus = findViewById(R.id.login_phone_status);
        webLogin = findViewById(R.id.login_web_login);

        findViewById(R.id.login_back).setOnClickListener(v -> finish());
        tabNetease.setOnClickListener(v -> switchSource(LoginManager.NETEASE));
        tabQqmusic.setOnClickListener(v -> switchSource(LoginManager.QQMUSIC));
        tabKugou.setOnClickListener(v -> switchSource(LoginManager.KUGOU));
        qrRefresh.setOnClickListener(v -> startLogin());
        relogin.setOnClickListener(v -> startLogin());
        logout.setOnClickListener(v -> confirmLogout());
        phoneSendCode.setOnClickListener(v -> sendPhoneCode());
        phoneSubmit.setOnClickListener(v -> submitPhoneLogin());
        webLogin.setOnClickListener(v -> startWebLogin());

        String initial = getIntent().getStringExtra("source");
        if (LoginManager.KUGOU.equals(initial)) {
            source = LoginManager.KUGOU;
        } else if (LoginManager.QQMUSIC.equals(initial)) {
            source = LoginManager.QQMUSIC;
        }
        updateTabs();
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (destroyed) {
            return;
        }
        // 从官方网页登录页返回时，账号可能已经写入，优先展示登录态。
        if (accountStore.get(source) != null) {
            forceQr = false;
        }
        render();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacks(countdownRunnable);
        stopPolling();
        super.onDestroy();
    }

    private void switchSource(String next) {
        if (next == null || next.equals(source)) {
            return;
        }
        stopPolling();
        source = next;
        session = null;
        loading = false;
        forceQr = false;
        codeCountdown = 0;
        handler.removeCallbacks(countdownRunnable);
        restoreSendCode();
        setPhoneStatus("", false);
        updateTabs();
        render();
    }

    private void render() {
        AccountStore.Account account = accountStore.get(source);
        if (account != null && !forceQr) {
            stopPolling();
            showAccount(account);
            return;
        }
        showQrPanel();
        if (session == null && !loading) {
            startLogin();
        }
    }

    private void updateTabs() {
        tabNetease.setSelected(LoginManager.NETEASE.equals(source));
        tabQqmusic.setSelected(LoginManager.QQMUSIC.equals(source));
        tabKugou.setSelected(LoginManager.KUGOU.equals(source));
    }

    private void showQrPanel() {
        qrPanel.setVisibility(View.VISIBLE);
        accountPanel.setVisibility(View.GONE);
        qrTip.setText(tipFor(source));
        boolean qq = LoginManager.QQMUSIC.equals(source);
        qqAltPanel.setVisibility(qq ? View.VISIBLE : View.GONE);
        if (qq) {
            restoreSendCode();
        }
    }

    private void showAccount(AccountStore.Account account) {
        if (account == null) {
            return;
        }
        qrPanel.setVisibility(View.GONE);
        accountPanel.setVisibility(View.VISIBLE);
        qqAltPanel.setVisibility(View.GONE);
        ImageLoader.load(accountAvatar, account.avatar, R.drawable.ic_mine_white);
        accountNickname.setText(account.displayName());
        String sub = account.platformName() + " · 已登录";
        if (account.userId != null && !account.userId.isEmpty()) {
            sub += " · ID " + account.userId;
        }
        accountSub.setText(sub);
        accountVip.setText(account.vip ? "会员账号" : "普通账号");
        accountVip.setTextColor(ContextCompat.getColor(this,
                account.vip ? R.color.netease_red : R.color.text_hint));
        showQrStatus("", false);
    }

    private void startLogin() {
        stopPolling();
        forceQr = true;
        showQrPanel();
        final String requestSource = source;
        session = null;
        loading = true;
        qrImage.setImageDrawable(null);
        qrProgress.setVisibility(View.VISIBLE);
        qrRefresh.setVisibility(View.GONE);
        qrTip.setText(tipFor(requestSource));
        showQrStatus("正在获取二维码…", false);

        TaskRunner.run(() -> {
            try {
                LoginSession created = LoginManager.create(requestSource);
                Bitmap bitmap = null;
                if (created.imageUrl == null || created.imageUrl.isEmpty()) {
                    bitmap = QrCodeUtil.encode(created.url, 720);
                    if (bitmap == null) {
                        throw new Exception("二维码生成失败");
                    }
                }
                final Bitmap qrBitmap = bitmap;
                TaskRunner.runOnMain(() -> {
                    if (destroyed || !requestSource.equals(source)) {
                        return;
                    }
                    loading = false;
                    session = created;
                    if (created.imageUrl != null && !created.imageUrl.isEmpty()) {
                        qrImage.setImageDrawable(null);
                        ImageLoader.load(qrImage, created.imageUrl, 0);
                    } else {
                        qrImage.setImageBitmap(qrBitmap);
                    }
                    qrProgress.setVisibility(View.GONE);
                    qrRefresh.setVisibility(View.VISIBLE);
                    showQrStatus("等待扫码…", false);
                    startPolling();
                });
            } catch (Exception e) {
                final String message = e.getMessage() == null || e.getMessage().isEmpty()
                        ? "二维码获取失败" : e.getMessage();
                TaskRunner.runOnMain(() -> {
                    if (destroyed || !requestSource.equals(source)) {
                        return;
                    }
                    loading = false;
                    qrProgress.setVisibility(View.GONE);
                    qrRefresh.setVisibility(View.VISIBLE);
                    showQrStatus(message, true);
                });
            }
        });
    }

    private void startPolling() {
        if (session == null) {
            return;
        }
        polling = true;
        pollInFlight = false;
        handler.removeCallbacks(pollRunnable);
        handler.postDelayed(pollRunnable, 1500L);
    }

    private void stopPolling() {
        polling = false;
        pollInFlight = false;
        handler.removeCallbacks(pollRunnable);
    }

    private void poll() {
        if (!polling || destroyed || pollInFlight) {
            return;
        }
        final LoginSession active = session;
        if (active == null) {
            return;
        }
        if (active.isExpired()) {
            stopPolling();
            showQrStatus("二维码已过期，请刷新", true);
            qrRefresh.setVisibility(View.VISIBLE);
            return;
        }
        final String activeSource = source;
        pollInFlight = true;
        TaskRunner.run(() -> {
            LoginResult result = null;
            Exception error = null;
            try {
                result = LoginManager.check(activeSource, active.key);
            } catch (Exception e) {
                error = e;
            }
            final LoginResult checked = result;
            final Exception failure = error;
            TaskRunner.runOnMain(() -> {
                pollInFlight = false;
                if (destroyed || !polling || session != active || !activeSource.equals(source)) {
                    return;
                }
                if (failure != null) {
                    showQrStatus("网络异常，正在重试…", true);
                    scheduleNextPoll(3000L);
                    return;
                }
                if (checked == null) {
                    showQrStatus("登录状态未知，正在重试…", true);
                    scheduleNextPoll(3000L);
                    return;
                }
                handleResult(checked);
            });
        });
    }

    private void handleResult(LoginResult result) {
        switch (result.status) {
            case WAITING:
                showQrStatus("等待扫码…", false);
                scheduleNextPoll(POLL_INTERVAL_MS);
                break;
            case SCANNED:
                showQrStatus("已扫码，请在手机上确认", false);
                scheduleNextPoll(POLL_INTERVAL_MS);
                break;
            case EXPIRED:
                stopPolling();
                showQrStatus("二维码已过期，请刷新", true);
                qrRefresh.setVisibility(View.VISIBLE);
                break;
            case SUCCESS:
                stopPolling();
                handleSuccess(result);
                break;
            case FAILED:
            default:
                stopPolling();
                showQrStatus(result.message.isEmpty() ? "登录失败，请刷新重试" : result.message, true);
                qrRefresh.setVisibility(View.VISIBLE);
                break;
        }
    }

    private void scheduleNextPoll(long delayMs) {
        if (!polling || destroyed) {
            return;
        }
        handler.removeCallbacks(pollRunnable);
        handler.postDelayed(pollRunnable, Math.max(500L, delayMs));
    }

    private void handleSuccess(LoginResult result) {
        final String successSource = result.source;
        AccountStore.Account account = accountStore.save(result, null);
        if (account == null) {
            showQrStatus("登录状态保存失败", true);
            qrRefresh.setVisibility(View.VISIBLE);
            return;
        }
        forceQr = false;
        session = null;
        if (successSource.equals(source)) {
            showAccount(account);
        }
        Toast.makeText(this, "登录成功", Toast.LENGTH_SHORT).show();

        // 资料拉取放后台，失败也不影响已保存的 Cookie。
        TaskRunner.run(() -> {
            try {
                UserProfile profile = LoginManager.fetchProfile(successSource, result);
                if (profile == null) {
                    return;
                }
                AccountStore.Account updated = accountStore.save(result, profile);
                TaskRunner.runOnMain(() -> {
                    if (!destroyed && updated != null && successSource.equals(source)
                            && !forceQr) {
                        showAccount(updated);
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    // ------------------------------------------------------------ QQ 音乐免扫码登录

    private void sendPhoneCode() {
        final String phone = phoneInput.getText().toString().trim();
        if (!validPhone(phone)) {
            setPhoneStatus(getString(R.string.login_phone_invalid), true);
            return;
        }
        phoneSendCode.setEnabled(false);
        phoneSendCode.setText(R.string.login_phone_sending);
        setPhoneStatus("", false);
        TaskRunner.run(() -> {
            QQMusicLoginApi.PhoneCodeResult sent = null;
            Exception error = null;
            try {
                sent = QQMusicLoginApi.sendPhoneAuthCode(phone);
            } catch (Exception e) {
                error = e;
            }
            final QQMusicLoginApi.PhoneCodeResult result = sent;
            final Exception failure = error;
            TaskRunner.runOnMain(() -> {
                if (destroyed || !LoginManager.QQMUSIC.equals(source)) {
                    return;
                }
                if (failure != null) {
                    restoreSendCode();
                    setPhoneStatus(messageOf(failure, "验证码发送失败"), true);
                    return;
                }
                if (result == null) {
                    restoreSendCode();
                    setPhoneStatus("验证码发送失败", true);
                    return;
                }
                if (result.captcha) {
                    restoreSendCode();
                    setPhoneStatus(result.message, true);
                    showSecurityVerify(result.securityUrl);
                    return;
                }
                if (!result.sent) {
                    restoreSendCode();
                    setPhoneStatus(result.message, true);
                    return;
                }
                Toast.makeText(LoginActivity.this, R.string.login_phone_sent,
                        Toast.LENGTH_SHORT).show();
                setPhoneStatus(result.message, false);
                startCodeCountdown();
            });
        });
    }

    private void submitPhoneLogin() {
        final String phone = phoneInput.getText().toString().trim();
        final String code = phoneCodeInput.getText().toString().trim();
        if (!validPhone(phone)) {
            setPhoneStatus(getString(R.string.login_phone_invalid), true);
            return;
        }
        if (!code.matches("\\d{6}")) {
            setPhoneStatus(getString(R.string.login_phone_code_invalid), true);
            return;
        }
        phoneSubmit.setEnabled(false);
        phoneSubmit.setText(R.string.login_phone_logging);
        setPhoneStatus("", false);
        TaskRunner.run(() -> {
            LoginResult logged = null;
            Exception error = null;
            try {
                logged = QQMusicLoginApi.phoneLogin(phone, code);
            } catch (Exception e) {
                error = e;
            }
            final LoginResult result = logged;
            final Exception failure = error;
            TaskRunner.runOnMain(() -> {
                if (destroyed) {
                    return;
                }
                phoneSubmit.setEnabled(true);
                phoneSubmit.setText(R.string.login_phone_submit);
                if (!LoginManager.QQMUSIC.equals(source)) {
                    return;
                }
                if (failure != null) {
                    setPhoneStatus(messageOf(failure, "登录失败"), true);
                    return;
                }
                if (result == null || !result.isSuccess()) {
                    setPhoneStatus(result == null || result.message.isEmpty()
                            ? "登录失败" : result.message, true);
                    return;
                }
                setPhoneStatus("", false);
                phoneCodeInput.setText("");
                handleSuccess(result);
            });
        });
    }

    private void startWebLogin() {
        startActivity(new Intent(this, QQWebLoginActivity.class));
    }

    private void showSecurityVerify(String url) {
        if (url == null || url.isEmpty()) {
            Toast.makeText(this, "请稍后重试", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.login_qq_web_captcha_title)
                .setMessage(R.string.login_qq_web_captcha_message)
                .setPositiveButton(R.string.login_qq_web_captcha_open, (dialog, which) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception e) {
                        Toast.makeText(LoginActivity.this, "无法打开浏览器",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.login_qq_web_captcha_cancel, null)
                .show();
    }

    private void startCodeCountdown() {
        codeCountdown = 60;
        handler.removeCallbacks(countdownRunnable);
        phoneSendCode.setEnabled(false);
        tickCountdown();
    }

    private void tickCountdown() {
        if (destroyed) {
            return;
        }
        if (codeCountdown <= 0) {
            restoreSendCode();
            return;
        }
        phoneSendCode.setText(getString(R.string.login_send_code_retry, codeCountdown));
        codeCountdown--;
        handler.postDelayed(countdownRunnable, 1000L);
    }

    private void restoreSendCode() {
        if (codeCountdown > 0) {
            return;
        }
        phoneSendCode.setEnabled(true);
        phoneSendCode.setText(R.string.login_send_code);
    }

    private void setPhoneStatus(String text, boolean error) {
        if (phoneStatus == null) {
            return;
        }
        phoneStatus.setText(text);
        phoneStatus.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
        phoneStatus.setTextColor(ContextCompat.getColor(this,
                error ? R.color.netease_red : R.color.text_secondary));
    }

    private static boolean validPhone(String phone) {
        if (phone == null) {
            return false;
        }
        String digits = phone.replaceAll("[^0-9]", "");
        return digits.length() >= 5 && digits.length() <= 15;
    }

    private static String messageOf(Exception error, String fallback) {
        if (error == null) {
            return fallback;
        }
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? fallback : message.trim();
    }

    private void confirmLogout() {
        AccountStore.Account account = accountStore.get(source);
        if (account == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("退出登录")
                .setMessage("确定退出「" + account.displayName() + "」吗？")
                .setPositiveButton("退出", (dialog, which) -> {
                    accountStore.logout(source);
                    session = null;
                    forceQr = false;
                    stopPolling();
                    updateTabs();
                    showQrPanel();
                    startLogin();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showQrStatus(String text, boolean error) {
        qrStatus.setText(text);
        qrStatus.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
        qrStatus.setTextColor(ContextCompat.getColor(this,
                error ? R.color.netease_red : R.color.text_primary));
    }

    private String tipFor(String platform) {
        if (LoginManager.KUGOU.equals(platform)) {
            return "打开酷狗音乐 App，扫一扫登录";
        }
        if (LoginManager.QQMUSIC.equals(platform)) {
            return getString(R.string.login_qr_tip_qqmusic);
        }
        return "打开网易云音乐 App，扫一扫登录";
    }
}
