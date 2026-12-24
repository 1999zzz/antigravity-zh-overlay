package io.antigravity.zhoverlay.android;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import io.antigravity.zhoverlay.R;

/**
 * 左侧通知栏静音常驻快捷控制卡片，内置「暂停/恢复」「切对照/切贴片」「开采集/关采集」三个独立按钮。
 */
public final class QuickControlNotification {
    public static final String CHANNEL_ID = "quick_control";
    public static final int NOTIF_ID = 1001;

    private static final int REQ_OPEN_APP = 200;
    private static final int REQ_PAUSE = 201;
    private static final int REQ_STYLE = 202;
    private static final int REQ_COLLECT = 203;

    private QuickControlNotification() {
    }

    public static boolean hasNotificationPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static void ensureChannel(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        NotificationChannel existing = nm.getNotificationChannel(CHANNEL_ID);
        if (existing != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "快捷开关控制条",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("在通知栏常驻静音开关，无需切换回助手即可暂停、切模式或采集漏词。");
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.enableLights(false);
        nm.createNotificationChannel(channel);
    }

    /**
     * 依据当前配置、通知权限与无障碍服务状态刷新或撤下常驻快捷卡片。
     */
    public static void sync(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        OverlayPrefs prefs = new OverlayPrefs(context);
        boolean serviceActive = AntigravityOverlayService.isServiceRunning()
                || OverlayPrefs.isAccessibilityServiceEnabled(context);

        if (!prefs.isNotificationControlEnabled()
                || !hasNotificationPermission(context)
                || !serviceActive) {
            nm.cancel(NOTIF_ID);
            return;
        }

        ensureChannel(context);

        OverlayPrefs.DisplayMode mode = prefs.getDisplayMode();
        boolean collecting = prefs.isCollectUnmatched();
        int unmatchedCount = GlossaryStore.getInstance(context).getCollector().size();

        String title = (mode == OverlayPrefs.DisplayMode.PAUSED)
                ? "反重力汉化 · 已暂停"
                : "反重力汉化 · 运行中（" + mode.getLabel() + "）";
        String body = collecting
                ? "漏词采集：开（已收 " + unmatchedCount + " 条） · 零网络离线"
                : "漏词采集：关 · 零网络离线";

        Intent openIntent = new Intent(context, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                context,
                REQ_OPEN_APP,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Action pauseAction = new Notification.Action.Builder(
                null,
                mode == OverlayPrefs.DisplayMode.PAUSED ? "恢复开启" : "暂停",
                broadcastPi(context, REQ_PAUSE, QuickControlReceiver.ACTION_TOGGLE_PAUSE))
                .build();

        Notification.Action styleAction = new Notification.Action.Builder(
                null,
                mode == OverlayPrefs.DisplayMode.PATCH ? "切对照" : "切贴片",
                broadcastPi(context, REQ_STYLE, QuickControlReceiver.ACTION_TOGGLE_STYLE))
                .build();

        Notification.Action collectAction = new Notification.Action.Builder(
                null,
                collecting ? "关采集" : "开采集",
                broadcastPi(context, REQ_COLLECT, QuickControlReceiver.ACTION_TOGGLE_COLLECT))
                .build();

        Notification notification = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tile_translate)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(contentPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(pauseAction)
                .addAction(styleAction)
                .addAction(collectAction)
                .build();

        try {
            nm.notify(NOTIF_ID, notification);
        } catch (SecurityException ignored) {
            // 用户可能刚在系统设置中撤回通知权限。
        }
    }

    public static void cancel(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.cancel(NOTIF_ID);
        }
    }

    private static PendingIntent broadcastPi(Context context, int requestCode, String action) {
        Intent intent = new Intent(context, QuickControlReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
