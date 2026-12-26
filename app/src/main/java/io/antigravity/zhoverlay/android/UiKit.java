package io.antigravity.zhoverlay.android;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import io.antigravity.zhoverlay.R;

/**
 * 原生 Android 14/15 极简 UI 组件工厂（自带 RippleDrawable 触控水波纹、统一圆角与 1px 细分割线）。
 */
public final class UiKit {
    private static Typeface cachedMediumTypeface;
    private static Typeface cachedRegularTypeface;

    /**
     * 懒加载中等字重字体，规避定制 ROM 上静态类初始化阶段异常。
     */
    public static Typeface mediumTypeface() {
        if (cachedMediumTypeface == null) {
            try {
                Typeface tf = Typeface.create("sans-serif-medium", Typeface.NORMAL);
                cachedMediumTypeface = (tf != null) ? tf : Typeface.DEFAULT;
            } catch (Throwable ignored) {
                cachedMediumTypeface = Typeface.DEFAULT;
            }
        }
        return cachedMediumTypeface;
    }

    /**
     * 懒加载常规字重字体，规避定制 ROM 上静态类初始化阶段异常。
     */
    public static Typeface regularTypeface() {
        if (cachedRegularTypeface == null) {
            try {
                Typeface tf = Typeface.create("sans-serif", Typeface.NORMAL);
                cachedRegularTypeface = (tf != null) ? tf : Typeface.DEFAULT;
            } catch (Throwable ignored) {
                cachedRegularTypeface = Typeface.DEFAULT;
            }
        }
        return cachedRegularTypeface;
    }

    /**
     * 安全加载图标资源，避免个别定制系统矢量解析异常导致整页闪退。
     */
    public static void safeSetImageResource(ImageView view, int resId) {
        if (view == null) {
            return;
        }
        try {
            view.setImageResource(resId);
        } catch (Throwable ignored) {
            view.setImageDrawable(null);
        }
    }

    /**
     * 统一分段控制器句柄，用于在不重建布局的情况下切换选中态。
     */
    public static final class SegmentedControl {
        public final LinearLayout view;
        private final List<TextView> items;
        private final UiTheme theme;

        SegmentedControl(LinearLayout view, List<TextView> items, UiTheme theme) {
            this.view = view;
            this.items = items;
            this.theme = theme;
        }

        public void setActiveIndex(int activeIndex) {
            int pillRadius = theme.dp(9);
            int strokePx = Math.max(1, Math.round(theme.density));
            for (int i = 0; i < items.size(); i++) {
                TextView tv = items.get(i);
                boolean active = (i == activeIndex);
                if (active) {
                    tv.setTextColor(theme.textPrimary);
                    tv.setTypeface(mediumTypeface());
                    tv.setBackground(rippleRounded(
                            theme.bgSurface,
                            theme.rippleOnSurface,
                            pillRadius,
                            theme.hairline,
                            strokePx));
                } else {
                    tv.setTextColor(theme.textSecondary);
                    tv.setTypeface(regularTypeface());
                    tv.setBackground(rippleRounded(
                            Color.TRANSPARENT,
                            theme.rippleOnSurface,
                            pillRadius,
                            Color.TRANSPARENT,
                            0));
                }
            }
        }
    }

    private UiKit() {
    }

    public static GradientDrawable roundedShape(int fillColor, int radiusPx, int strokeColor, int strokePx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        if (strokePx > 0 && strokeColor != Color.TRANSPARENT) {
            gd.setStroke(strokePx, strokeColor);
        }
        return gd;
    }

    public static Drawable rippleRounded(
            int fillColor,
            int rippleColor,
            int radiusPx,
            int strokeColor,
            int strokePx) {
        GradientDrawable content = roundedShape(fillColor, radiusPx, strokeColor, strokePx);
        try {
            GradientDrawable mask = roundedShape(Color.WHITE, radiusPx, Color.TRANSPARENT, 0);
            return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
        } catch (Throwable ignored) {
            return content;
        }
    }

    public static TextView text(
            Context context,
            String value,
            float sizeSp,
            int color,
            boolean medium,
            boolean tabularNums) {
        TextView tv = new TextView(context);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        tv.setTypeface(medium ? mediumTypeface() : regularTypeface());
        if (tabularNums) {
            try {
                tv.setFontFeatureSettings("tnum");
            } catch (Throwable ignored) {
                // 个别系统字体不支持 OpenType tnum 特性时静默降级。
            }
        }
        return tv;
    }

    public static TextView displayTitle(Context context, UiTheme theme, String value) {
        TextView tv = new TextView(context);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, UiTheme.SP_DISPLAY);
        tv.setTextColor(theme.textPrimary);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0f);
        return tv;
    }

    public static LinearLayout surfacePanel(Context context, UiTheme theme) {
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        int strokePx = Math.max(1, Math.round(theme.density));
        panel.setBackground(roundedShape(theme.bgSurface, theme.dp(16), theme.hairline, strokePx));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = theme.dp(16);
        panel.setLayoutParams(lp);
        return panel;
    }

    public static View hairline(Context context, UiTheme theme, int horizontalMarginDp) {
        View v = new View(context);
        v.setBackgroundColor(theme.hairline);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(theme.density)));
        int m = theme.dp(horizontalMarginDp);
        lp.leftMargin = m;
        lp.rightMargin = m;
        v.setLayoutParams(lp);
        return v;
    }

    public static TextView primaryButton(Context context, UiTheme theme, String label) {
        TextView btn = text(context, label, UiTheme.SP_BODY, theme.inkAccentText, true, true);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(theme.dp(48));
        btn.setPadding(theme.dp(18), theme.dp(12), theme.dp(18), theme.dp(12));
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setBackground(rippleRounded(
                theme.inkAccent,
                theme.rippleOnAccent,
                theme.dp(12),
                Color.TRANSPARENT,
                0));
        return btn;
    }

    public static TextView ghostTextButton(Context context, UiTheme theme, String label) {
        TextView btn = text(context, label, UiTheme.SP_BODY, theme.textSecondary, true, true);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(theme.dp(44));
        btn.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setBackground(rippleRounded(
                Color.TRANSPARENT,
                theme.rippleOnSurface,
                theme.dp(10),
                Color.TRANSPARENT,
                0));
        return btn;
    }

    public static ImageView iconButton(
            Context context,
            UiTheme theme,
            int drawableRes,
            String contentDesc) {
        ImageView iv = new ImageView(context);
        safeSetImageResource(iv, drawableRes);
        iv.setColorFilter(theme.textPrimary);
        iv.setContentDescription(contentDesc);
        int size = theme.dp(44);
        int pad = theme.dp(10);
        iv.setPadding(pad, pad, pad, pad);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setClickable(true);
        iv.setFocusable(true);
        iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        iv.setBackground(rippleRounded(
                Color.TRANSPARENT,
                theme.rippleOnSurface,
                size / 2,
                Color.TRANSPARENT,
                0));
        return iv;
    }

    public static SegmentedControl segmentedControl(
            Context context,
            UiTheme theme,
            List<String> labels,
            int activeIndex,
            IntConsumer onSelect) {
        LinearLayout track = new LinearLayout(context);
        track.setOrientation(LinearLayout.HORIZONTAL);
        int pad = theme.dp(3);
        track.setPadding(pad, pad, pad, pad);
        track.setBackground(roundedShape(theme.bgMuted, theme.dp(12), Color.TRANSPARENT, 0));

        List<TextView> items = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            final int idx = i;
            TextView tv = text(context, labels.get(i), UiTheme.SP_BODY, theme.textSecondary, false, false);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setMinHeight(theme.dp(38));
            tv.setPadding(theme.dp(4), theme.dp(6), theme.dp(4), theme.dp(6));
            tv.setClickable(true);
            tv.setFocusable(true);
            tv.setOnClickListener(v -> onSelect.accept(idx));
            track.addView(tv, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            items.add(tv);
        }
        SegmentedControl control = new SegmentedControl(track, items, theme);
        control.setActiveIndex(activeIndex);
        return control;
    }

    public static LinearLayout settingSwitchRow(
            Context context,
            UiTheme theme,
            String title,
            String desc,
            Switch sw) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(68));
        row.setPadding(theme.dp(18), theme.dp(14), theme.dp(14), theme.dp(14));

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(text(context, title, UiTheme.SP_BODY, theme.textPrimary, true, false));
        TextView descView = text(context, desc, UiTheme.SP_CAPTION, theme.textSecondary, false, false);
        descView.setLineSpacing(theme.dp(2), 1.0f);
        descView.setPadding(0, theme.dp(3), theme.dp(12), 0);
        textCol.addView(descView);

        row.addView(textCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sw);
        return row;
    }

    public static LinearLayout settingActionRow(
            Context context,
            UiTheme theme,
            String title,
            String desc,
            Runnable onClick) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(theme.dp(68));
        row.setPadding(theme.dp(18), theme.dp(14), theme.dp(14), theme.dp(14));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(rippleRounded(
                Color.TRANSPARENT,
                theme.rippleOnSurface,
                theme.dp(16),
                Color.TRANSPARENT,
                0));
        row.setOnClickListener(v -> onClick.run());

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.addView(text(context, title, UiTheme.SP_BODY, theme.textPrimary, true, false));
        TextView descView = text(context, desc, UiTheme.SP_CAPTION, theme.textSecondary, false, false);
        descView.setLineSpacing(theme.dp(2), 1.0f);
        descView.setPadding(0, theme.dp(3), theme.dp(12), 0);
        textCol.addView(descView);

        ImageView chevron = new ImageView(context);
        safeSetImageResource(chevron, R.drawable.ic_chevron_right);
        chevron.setColorFilter(theme.textSecondary);
        int iconSize = theme.dp(20);
        row.addView(textCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(chevron, new LinearLayout.LayoutParams(iconSize, iconSize));
        return row;
    }

    public static View statusDot(Context context, UiTheme theme, int color) {
        View dot = new View(context);
        int size = theme.dp(9);
        dot.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        dot.setBackground(roundedShape(color, size / 2, Color.TRANSPARENT, 0));
        return dot;
    }
}
