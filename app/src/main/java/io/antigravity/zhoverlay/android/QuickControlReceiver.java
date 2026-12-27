package io.antigravity.zhoverlay.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import io.antigravity.zhoverlay.core.ToggleDebouncer;

/**
 * 处理通知栏快捷卡片按钮的本地广播（exported=false，不跳回 App 秒生效）。
 * v1.4.0：按钮变大后加入 500ms 防抖，避免连点导致「开了又关」；
 * ACTION_TOGGLE_STYLE 仅为兼容旧版通知残留的 PendingIntent 而保留。
 */
public final class QuickControlReceiver extends BroadcastReceiver {
    public static final String ACTION_TOGGLE_PAUSE = "io.antigravity.zhoverlay.action.TOGGLE_PAUSE";
    public static final String ACTION_TOGGLE_STYLE = "io.antigravity.zhoverlay.action.TOGGLE_STYLE";
    public static final String ACTION_TOGGLE_COLLECT = "io.antigravity.zhoverlay.action.TOGGLE_COLLECT";

    private static final ToggleDebouncer DEBOUNCER = new ToggleDebouncer(500L);

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        if (!DEBOUNCER.tryAcquire(action, SystemClock.elapsedRealtime())) {
            return;
        }
        OverlayPrefs prefs = new OverlayPrefs(context);
        if (ACTION_TOGGLE_PAUSE.equals(action)) {
            prefs.togglePause();
        } else if (ACTION_TOGGLE_STYLE.equals(action)) {
            prefs.toggleStyle();
        } else if (ACTION_TOGGLE_COLLECT.equals(action)) {
            prefs.setCollectUnmatched(!prefs.isCollectUnmatched());
        } else {
            return;
        }
        AntigravityOverlayService.notifyConfigChanged();
        QuickControlNotification.sync(context);
        OverlayQuickTileService.requestRefresh(context);
    }
}
