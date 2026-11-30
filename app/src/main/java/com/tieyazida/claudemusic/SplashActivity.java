package com.tieyazida.claudemusic;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.tieyazida.claudemusic.databinding.ActivitySplashBinding;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.util.TaskRunner;

/**
 * 黑色全屏启动界面：中央展示品牌 Logo，底部展示软件名称。
 */
public class SplashActivity extends AppCompatActivity {

    private static final long SPLASH_DELAY_MS = 1100L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable goMain = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) {
                return;
            }
            startActivity(new Intent(SplashActivity.this, MainActivity.class));
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivitySplashBinding binding = ActivitySplashBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setupFullscreen();

        binding.splashLogo.setAlpha(0f);
        binding.splashLogo.setScaleX(0.92f);
        binding.splashLogo.setScaleY(0.92f);
        binding.splashLogo.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(420L)
                .start();
        binding.splashName.setAlpha(0f);
        binding.splashName.animate()
                .alpha(1f)
                .setStartDelay(220L)
                .setDuration(420L)
                .start();

        handler.postDelayed(goMain, SPLASH_DELAY_MS);
        // 趁启动页展示的时间在后台把本地数据（SharedPreferences）读进内存，
        // 否则主界面首次读取会被整份 XML 解析卡住数秒并触发 ANR。
        final Context app = getApplicationContext();
        TaskRunner.run(() -> LibraryStore.get(app).preload());
    }

    private void setupFullscreen() {
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(goMain);
        super.onDestroy();
    }
}
