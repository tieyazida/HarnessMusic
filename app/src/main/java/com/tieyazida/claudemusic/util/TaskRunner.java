package com.tieyazida.claudemusic.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 简单线程调度：后台任务 + 主线程回抛。
 */
public final class TaskRunner {
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private TaskRunner() {
    }

    public static void run(Runnable r) {
        EXECUTOR.execute(r);
    }

    public static void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            MAIN.post(r);
        }
    }
}
