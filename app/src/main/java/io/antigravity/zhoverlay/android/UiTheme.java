package io.antigravity.zhoverlay.android;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;

/**
 * 「建筑纸墨极简风（Porcelain & Ink）」设计令牌与排版尺度。
 * 严格遵循 gemini-frontend-design 规范：
 * - 单一墨黑/瓷白主强调色，状态色仅用于真实服务运行/告警状态；
 * - 1 个展示大标题（24sp）+ 3 档正文字号（16sp / 14sp / 13sp），全应用禁用 <13sp 小字。
 */
public final class UiTheme {
    public static final float SP_DISPLAY = 24f;
    public static final float SP_HEADING = 16f;
    public static final float SP_BODY = 14f;
    public static final float SP_CAPTION = 13f;

    public final boolean isDark;
    public final float density;

    public final int bgCanvas;
    public final int bgSurface;
    public final int bgMuted;
    public final int hairline;
    public final int textPrimary;
    public final int textSecondary;
    public final int inkAccent;
    public final int inkAccentText;
    public final int rippleOnSurface;
    public final int rippleOnAccent;

    public final int okBg;
    public final int okFg;
    public final int okDot;
    public final int warnBg;
    public final int warnFg;
    public final int warnDot;

    public static UiTheme from(Context context) {
        int nightFlags = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        boolean dark = (nightFlags == Configuration.UI_MODE_NIGHT_YES);
        return new UiTheme(dark, context.getResources().getDisplayMetrics().density);
    }

    private UiTheme(boolean isDark, float density) {
        this.isDark = isDark;
        this.density = density;
        if (isDark) {
            bgCanvas = Color.parseColor("#0E0F10");
            bgSurface = Color.parseColor("#161719");
            bgMuted = Color.parseColor("#212326");
            hairline = Color.parseColor("#282A2E");
            textPrimary = Color.parseColor("#F2F2EE");
            textSecondary = Color.parseColor("#9B9CA0");
            inkAccent = Color.parseColor("#F2F2EE");
            inkAccentText = Color.parseColor("#111214");
            rippleOnSurface = Color.parseColor("#22FFFFFF");
            rippleOnAccent = Color.parseColor("#26000000");

            okBg = Color.parseColor("#12231B");
            okFg = Color.parseColor("#52D196");
            okDot = Color.parseColor("#34D399");
            warnBg = Color.parseColor("#261C0F");
            warnFg = Color.parseColor("#F0B45A");
            warnDot = Color.parseColor("#F59E0B");
        } else {
            bgCanvas = Color.parseColor("#F7F7F5");
            bgSurface = Color.parseColor("#FFFFFF");
            bgMuted = Color.parseColor("#EFEFED");
            hairline = Color.parseColor("#E4E4E0");
            textPrimary = Color.parseColor("#141413");
            textSecondary = Color.parseColor("#595956");
            inkAccent = Color.parseColor("#141413");
            inkAccentText = Color.parseColor("#FFFFFF");
            rippleOnSurface = Color.parseColor("#14000000");
            rippleOnAccent = Color.parseColor("#2EFFFFFF");

            okBg = Color.parseColor("#EBF5EE");
            okFg = Color.parseColor("#146C43");
            okDot = Color.parseColor("#16A34A");
            warnBg = Color.parseColor("#FDF4E7");
            warnFg = Color.parseColor("#9A5B13");
            warnDot = Color.parseColor("#D97706");
        }
    }

    public int dp(int value) {
        return Math.round(value * density);
    }

    /**
     * 同步系统状态栏与导航栏图标明暗对比，适配 Edge-to-Edge。
     * 必须通过 peekDecorView() 避免在 setContentView 前提前触发 DecorView 初始化。
     */
    public void applySystemBarAppearance(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            View decor = window.peekDecorView();
            if (decor == null) {
                return;
            }
            WindowInsetsController controller = decor.getWindowInsetsController();
            if (controller == null) {
                controller = window.getInsetsController();
            }
            if (controller == null) {
                return;
            }
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            controller.setSystemBarsAppearance(isDark ? 0 : mask, mask);
        } catch (Throwable ignored) {
            // 部分定制 ROM 在窗口切换瞬间可能抛异常，静默忽略以保障主界面稳定启动。
        }
    }
}
