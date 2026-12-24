package io.antigravity.zhoverlay.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 处理通知栏快捷卡片三个按钮的本地广播（exported=false，不跳回 App 秒生效）。
 */
public final class QuickControlReceiver extends BroadcastReceiver {
    public static final String ACTION_TOGGLE_PAUSE = "io.antigravity.zhoverlay.action.TOGGLE_PAUSE";
    public static final String ACTION_TOGGLE_STYLE = "io.antigravity.zhoverlay.action.TOGGLE_STYLE";
    public static final String ACTION_TOGGLE_COLLECT = "io.antigravity.zhoverlay.action.TOGGLE_COLLECT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) {
            return;
        }
        OverlayPrefs prefs = new OverlayPrefs(context);
        String action = intent.getAction();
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
