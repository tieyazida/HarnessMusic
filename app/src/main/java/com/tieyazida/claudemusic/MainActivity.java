package com.tieyazida.claudemusic;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import com.tieyazida.claudemusic.databinding.ActivityMainBinding;
import com.tieyazida.claudemusic.player.AccountStore;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.ImageLoader;
import com.tieyazida.claudemusic.util.TaskRunner;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private Fragment homeFragment;
    private Fragment podcastFragment;
    private Fragment mineFragment;
    private int statusBarInset;

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setupEdgeToEdge();

        PlayerManager.init(getApplicationContext());
        ImageLoader.init(getApplicationContext());
        // 初始化账号存储，并把酷狗 Cookie 同步给 API 层（歌单全量请求需要）。
        AccountStore.get(this);
        requestNotificationPermission();
        // 先在主线程创建播放器（MediaPlayer 的回调依赖主线程 Looper）。
        PlayerManager.get();
        // 本地音乐库的 SharedPreferences 可能超过 1 MB，主线程首次读取会阻塞数秒并
        // 触发「应用无响应」（表现就是启动后闪退）。音质与上次播放队列改到后台读取/解析，
        // 完成后回主线程应用。
        loadLocalStateAsync();

        homeFragment = new HomeFragment();
        podcastFragment = new PodcastFragment();
        mineFragment = new MineFragment();

        binding.bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_discover) {
                switchFragment(homeFragment);
            } else if (id == R.id.nav_podcast) {
                switchFragment(podcastFragment);
            } else if (id == R.id.nav_mine) {
                switchFragment(mineFragment);
            }
            applyContentTopInset(id);
            return true;
        });
        // 进入软件默认展示「我的」。
        binding.bottomNav.setSelectedItemId(R.id.nav_mine);

        // 启动时静默检查更新（内部有 6 小时节流，失败不打扰用户）。
        Updater.checkOnLaunch(this);
        // 后台预热已启用的 LX 自定义音源脚本，避免首次播放时才初始化。
        com.tieyazida.claudemusic.api.LxSourceManager.warmUp(getApplicationContext());
    }

    /** 后台读取音质设置与上次播放队列，避免启动时阻塞主线程。 */
    private void loadLocalStateAsync() {
        final Context app = getApplicationContext();
        TaskRunner.run(() -> {
            LibraryStore store = LibraryStore.get(app);
            final String quality = store.getQuality();
            final LibraryStore.Session session = store.restoreSession();
            TaskRunner.runOnMain(() -> {
                PlayerManager manager = PlayerManager.get();
                manager.setQuality(quality);
                manager.applyRestoredSession(session);
                // 恢复上次队列后立刻补起前台服务，确保通知栏媒体通知回来。
                if (manager.hasSession()) {
                    manager.startPlaybackService();
                }
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        PlayerManager manager = PlayerManager.get();
        if (manager.hasSession()) {
            manager.startPlaybackService();
        }
    }

    private void setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainRoot, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            statusBarInset = bars.top;
            view.setPadding(view.getPaddingLeft(), 0, view.getPaddingRight(), bars.bottom);
            applyContentTopInset(binding.bottomNav.getSelectedItemId());
            return insets;
        });
    }

    /** 我的页让头像背景顶到状态栏；其他页面给状态栏留出空间。 */
    private void applyContentTopInset(int selectedItemId) {
        if (binding == null) {
            return;
        }
        boolean mine = selectedItemId == R.id.nav_mine;
        binding.fragmentContainer.setPadding(0, mine ? 0 : statusBarInset, 0, 0);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private void switchFragment(Fragment target) {
        FragmentTransaction ft = getSupportFragmentManager().beginTransaction();
        if (!target.isAdded()) {
            ft.add(R.id.fragment_container, target);
        }
        ft.hide(homeFragment).hide(podcastFragment).hide(mineFragment);
        ft.show(target);
        ft.commit();
    }
}
