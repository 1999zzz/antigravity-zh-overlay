package io.antigravity.zhoverlay.android;

import android.app.Application;

/**
 * 轻量 Application 入口：仅负责尽早注册全局未捕获异常处理器。
 * 刻意不在此处加载任何视图、矢量资源、字体或词库，避免进程冷启动阶段出错。
 */
public final class OverlayApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        try {
            CrashDiagnostics.installGlobalHandler(this);
        } catch (Throwable ignored) {
            // 兜底保护，确保进程入口自身绝不崩溃。
        }
    }
}
