package io.antigravity.zhoverlay.android;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.widget.RemoteViews;

import io.antigravity.zhoverlay.R;

/**
 * 左侧通知栏静音常驻快捷控制卡片。
 * v1.4.0 起使用自定义大按钮：收起态整行「运行中 · 暂停汉化 / 已暂停 · 恢复汉化」，
 * 展开态「暂停/恢复」+「采集」；「切对照/切贴片」移至 App 内与控制中心磁贴。
 * 点击通知空白处打开主界面。
 */
public final class QuickControlNotification {
    public static final String CHANNEL_ID = "quick_control";
    public static final int NOTIF_ID = 1001;

    private static final int REQ_OPEN_APP = 200;
    private static final int REQ_PAUSE = 201;
    private static final int REQ_COLLECT = 203;
    private static final int FALLBACK_NORMAL_TEXT_COLOR = 0xFF1A1C1E;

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
        channel.setDescription("在通知栏常驻静音开关，无需切换回助手即可一键暂停或采集漏词。");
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

        boolean paused = mode == OverlayPrefs.DisplayMode.PAUSED;
        String title = paused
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
        PendingIntent pausePi = broadcastPi(context, REQ_PAUSE, QuickControlReceiver.ACTION_TOGGLE_PAUSE);
        PendingIntent collectPi = broadcastPi(context, REQ_COLLECT, QuickControlReceiver.ACTION_TOGGLE_COLLECT);
        String collapsedPauseLabel = paused ? "已暂停 · 恢复汉化" : "运行中 · 暂停汉化";
        String expandedPauseLabel = paused ? "恢复汉化" : "暂停汉化";
        int normalTextColor = resolveNormalTextColor(context);

        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tile_translate)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(contentPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC);

        try {
            // v1.4.0：系统 Action 在收起态不显示且按钮过小，改为自定义大按钮。
            // 收起态不展示 setContentTitle，因此由整行按钮自带运行/暂停状态。
            RemoteViews collapsed = new RemoteViews(context.getPackageName(), R.layout.notif_quick_collapsed);
            bindPauseButton(collapsed, collapsedPauseLabel, paused, normalTextColor, pausePi);

            RemoteViews expanded = new RemoteViews(context.getPackageName(), R.layout.notif_quick_expanded);
            expanded.setTextViewText(R.id.txt_status, (paused ? "已暂停 · " : "运行中（" + mode.getLabel() + "） · ") + body);
            bindPauseButton(expanded, expandedPauseLabel, paused, normalTextColor, pausePi);
            bindButton(expanded, R.id.btn_collect,
                    collecting ? "关闭采集（" + unmatchedCount + "）" : "开启采集",
                    collecting, normalTextColor, collectPi);

            Notification customNotification = builder
                    .setStyle(new Notification.DecoratedCustomViewStyle())
                    .setCustomContentView(collapsed)
                    .setCustomBigContentView(expanded)
                    .build();
            nm.notify(NOTIF_ID, customNotification);
        } catch (SecurityException ignored) {
            // 用户可能刚在系统设置中撤回通知权限，直接退出不再重试。
        } catch (RuntimeException e) {
            // 兜底：无论自定义视图在构建还是 nm.notify 阶段被 ROM 拒收，均退回系统样式保持常驻。
            Notification fallback = builder
                    .setStyle(null)
                    .setCustomContentView(null)
                    .setCustomBigContentView(null)
                    .setActions(new Notification.Action.Builder(null, expandedPauseLabel, pausePi).build())
                    .build();
            try {
                nm.notify(NOTIF_ID, fallback);
            } catch (RuntimeException ignored) {
                // 静默忽略，不影响无障碍汉化主服务。
            }
        }
    }

    private static int resolveNormalTextColor(Context context) {
        try {
            return context.getColor(android.R.color.system_accent1_900);
        } catch (RuntimeException ignored) {
            return FALLBACK_NORMAL_TEXT_COLOR;
        }
    }

    private static void bindPauseButton(
            RemoteViews views, String label, boolean paused, int normalTextColor, PendingIntent pi) {
        // 已暂停时高亮「恢复汉化」，提示当前未在翻译。
        bindButton(views, R.id.btn_pause, label, paused, normalTextColor, pi);
    }

    private static void bindButton(
            RemoteViews views, int viewId, String label, boolean highlighted, int normalTextColor, PendingIntent pi) {
        views.setTextViewText(viewId, label);
        views.setInt(viewId, "setBackgroundResource",
                highlighted ? R.drawable.notif_btn_bg_active : R.drawable.notif_btn_bg);
        views.setTextColor(viewId, highlighted ? Color.WHITE : normalTextColor);
        views.setOnClickPendingIntent(viewId, pi);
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
