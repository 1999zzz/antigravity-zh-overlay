package io.antigravity.zhoverlay.android;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.provider.Settings;
import android.text.TextUtils;

/**
 * 本地偏好设置管理（全部存储于应用私有 SharedPreferences，零网络同步）。
 */
public final class OverlayPrefs {
    public static final String TARGET_PACKAGE = "com.google.android.apps.antigravity";

    private static final String PREF_NAME = "antigravity_zh_overlay_prefs";
    private static final String KEY_DISPLAY_MODE = "display_mode";
    private static final String KEY_LAST_ACTIVE_MODE = "last_active_mode";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_COLLECT_UNMATCHED = "collect_unmatched";
    private static final String KEY_NOTIFICATION_CONTROL = "notification_control";
    private static final String KEY_FONT_SCALE = "font_scale";

    public enum FontScale {
        COMPACT("紧凑", 0.88f),
        NORMAL("标准", 1.00f),
        LARGE("偏大", 1.12f);

        private final String label;
        private final float factor;

        FontScale(String label, float factor) {
            this.label = label;
            this.factor = factor;
        }

        public String getLabel() {
            return label;
        }

        public float getFactor() {
            return factor;
        }

        public static FontScale fromName(String name) {
            if (name == null) {
                return NORMAL;
            }
            for (FontScale scale : values()) {
                if (scale.name().equals(name)) {
                    return scale;
                }
            }
            return NORMAL;
        }
    }

    public enum DisplayMode {
        PATCH("原地覆盖"),
        TAG("对照标签"),
        PAUSED("已暂停");

        private final String label;

        DisplayMode(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        public DisplayMode next() {
            switch (this) {
                case PATCH:
                    return TAG;
                case TAG:
                    return PAUSED;
                case PAUSED:
                default:
                    return PATCH;
            }
        }

        public static DisplayMode fromName(String name) {
            if (name == null) {
                return PATCH;
            }
            for (DisplayMode mode : values()) {
                if (mode.name().equals(name)) {
                    return mode;
                }
            }
            return PATCH;
        }
    }

    public enum ThemeMode {
        AUTO("跟随系统"),
        DARK("强制深色"),
        LIGHT("强制浅色");

        private final String label;

        ThemeMode(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        public static ThemeMode fromName(String name) {
            if (name == null) {
                return AUTO;
            }
            for (ThemeMode mode : values()) {
                if (mode.name().equals(name)) {
                    return mode;
                }
            }
            return AUTO;
        }
    }

    private final SharedPreferences prefs;

    public OverlayPrefs(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public FontScale getFontScale() {
        return FontScale.fromName(prefs.getString(KEY_FONT_SCALE, FontScale.NORMAL.name()));
    }

    public void setFontScale(FontScale scale) {
        prefs.edit().putString(KEY_FONT_SCALE, scale.name()).apply();
    }

    public DisplayMode getDisplayMode() {
        return DisplayMode.fromName(prefs.getString(KEY_DISPLAY_MODE, DisplayMode.PATCH.name()));
    }

    public void setDisplayMode(DisplayMode mode) {
        SharedPreferences.Editor editor = prefs.edit().putString(KEY_DISPLAY_MODE, mode.name());
        if (mode != DisplayMode.PAUSED) {
            editor.putString(KEY_LAST_ACTIVE_MODE, mode.name());
        }
        editor.apply();
    }

    public DisplayMode getLastActiveMode() {
        DisplayMode mode = DisplayMode.fromName(
                prefs.getString(KEY_LAST_ACTIVE_MODE, DisplayMode.PATCH.name()));
        return (mode == DisplayMode.PAUSED) ? DisplayMode.PATCH : mode;
    }

    /**
     * 一键切换「暂停 ↔ 上次开启模式」，供通知栏卡片与控制中心磁贴共用。
     */
    public DisplayMode togglePause() {
        DisplayMode next = (getDisplayMode() == DisplayMode.PAUSED)
                ? getLastActiveMode()
                : DisplayMode.PAUSED;
        setDisplayMode(next);
        return next;
    }

    /**
     * 一键切换「原地覆盖 ↔ 对照标签」（若当前暂停则直接切并恢复显示）。
     */
    public DisplayMode toggleStyle() {
        DisplayMode next = (getDisplayMode() == DisplayMode.PATCH)
                ? DisplayMode.TAG
                : DisplayMode.PATCH;
        setDisplayMode(next);
        return next;
    }

    public ThemeMode getThemeMode() {
        return ThemeMode.fromName(prefs.getString(KEY_THEME_MODE, ThemeMode.AUTO.name()));
    }

    public void setThemeMode(ThemeMode mode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name()).apply();
    }

    public boolean isCollectUnmatched() {
        return prefs.getBoolean(KEY_COLLECT_UNMATCHED, false);
    }

    public void setCollectUnmatched(boolean enabled) {
        prefs.edit().putBoolean(KEY_COLLECT_UNMATCHED, enabled).apply();
    }

    public boolean isNotificationControlEnabled() {
        return prefs.getBoolean(KEY_NOTIFICATION_CONTROL, true);
    }

    public void setNotificationControlEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_NOTIFICATION_CONTROL, enabled).apply();
    }

    public boolean resolveDarkTheme(Context context) {
        ThemeMode mode = getThemeMode();
        if (mode == ThemeMode.DARK) {
            return true;
        }
        if (mode == ThemeMode.LIGHT) {
            return false;
        }
        int nightFlags = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return nightFlags == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * 通过系统 Settings.Secure 检查本应用无障碍服务是否已启用。
     */
    public static boolean isAccessibilityServiceEnabled(Context context) {
        try {
            int enabled = Settings.Secure.getInt(
                    context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0);
            if (enabled != 1) {
                return false;
            }
            String settingValue = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (TextUtils.isEmpty(settingValue)) {
                return false;
            }
            ComponentName expected = new ComponentName(context, AntigravityOverlayService.class);
            String fullName = expected.flattenToString();
            String shortName = expected.flattenToShortString();
            for (String item : settingValue.split(":")) {
                if (fullName.equalsIgnoreCase(item) || shortName.equalsIgnoreCase(item)) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            return false;
        }
        return false;
    }
}
