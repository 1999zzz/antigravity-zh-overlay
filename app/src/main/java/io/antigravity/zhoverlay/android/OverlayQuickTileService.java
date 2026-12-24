package io.antigravity.zhoverlay.android;

import android.content.ComponentName;
import android.content.Context;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * 系统控制中心快捷磁贴：二态一键切换「开启 ↔ 已暂停」，并同步通知栏控制卡片。
 */
public final class OverlayQuickTileService extends TileService {
    public static void requestRefresh(Context context) {
        try {
            TileService.requestListeningState(
                    context.getApplicationContext(),
                    new ComponentName(context, OverlayQuickTileService.class));
        } catch (RuntimeException ignored) {
            // 部分定制 ROM 在后台调用时可能忽略或抛异常，不影响主流程。
        }
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTileState();
    }

    @Override
    public void onClick() {
        super.onClick();
        OverlayPrefs prefs = new OverlayPrefs(this);
        prefs.togglePause();
        AntigravityOverlayService.notifyConfigChanged();
        QuickControlNotification.sync(this);
        updateTileState();
    }

    private void updateTileState() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        OverlayPrefs prefs = new OverlayPrefs(this);
        OverlayPrefs.DisplayMode mode = prefs.getDisplayMode();
        boolean serviceEnabled = OverlayPrefs.isAccessibilityServiceEnabled(this)
                || AntigravityOverlayService.isServiceRunning();

        if (!serviceEnabled) {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setSubtitle("未开无障碍");
        } else if (mode == OverlayPrefs.DisplayMode.PAUSED) {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setSubtitle(mode.getLabel());
        } else {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setSubtitle(mode.getLabel());
        }
        tile.updateTile();
    }
}
