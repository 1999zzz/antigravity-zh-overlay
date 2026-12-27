package io.antigravity.zhoverlay.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * 单画布高性能透明穿透浮层视图。
 * v1.1.0 无缝原生贴片：100% 纯不透明底色、无灰色外框、四周略扩盖死原英文、左对齐排版。
 */
public final class OverlayCanvasView extends View {
    public static final class OverlayItem {
        public final Rect bounds;
        public final String zhText;
        public final String enText;
        public final boolean isMultiLine;
        public final boolean isHint;
        public final boolean isSubtitle;

        public OverlayItem(
                Rect bounds,
                String zhText,
                String enText,
                boolean isMultiLine,
                boolean isHint,
                boolean isSubtitle) {
            this.bounds = new Rect(bounds);
            this.zhText = zhText;
            this.enText = enText;
            this.isMultiLine = isMultiLine;
            this.isHint = isHint;
            this.isSubtitle = isSubtitle;
        }
    }

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tempRect = new RectF();

    private final float density;
    private final float expandHPx;
    private final float expandVPx;
    private final float maxCornerPx;
    private final float patchTextPadPx;
    private final float tagPadHPx;
    private final float tagPadVPx;
    private final float tagMarginPx;
    private final float minPatchTextPx;
    private final float maxPatchTextPx;
    private final float tagTextPx;

    private List<OverlayItem> items = new ArrayList<>();
    private OverlayPrefs.DisplayMode displayMode = OverlayPrefs.DisplayMode.PATCH;
    private boolean darkTheme = true;
    private float fontScale = 1.0f;

    public OverlayCanvasView(Context context) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        this.expandHPx = 4f * density;
        this.expandVPx = 1.5f * density;
        this.maxCornerPx = 7f * density;
        this.patchTextPadPx = 2f * density;
        this.tagPadHPx = 6f * density;
        this.tagPadVPx = 2.5f * density;
        this.tagMarginPx = 2f * density;
        this.minPatchTextPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 9.5f, context.getResources().getDisplayMetrics());
        this.maxPatchTextPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 15.0f, context.getResources().getDisplayMetrics());
        this.tagTextPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, 10.5f, context.getResources().getDisplayMetrics());

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Math.max(1f, 0.75f * density));
        fillPaint.setStyle(Paint.Style.FILL);
        setWillNotDraw(false);
    }

    public void setFrame(List<OverlayItem> newItems, OverlayPrefs.DisplayMode mode, boolean isDark) {
        setFrame(newItems, mode, isDark, 1.0f);
    }

    public void setFrame(
            List<OverlayItem> newItems,
            OverlayPrefs.DisplayMode mode,
            boolean isDark,
            float fontScale) {
        this.items = (newItems == null) ? new ArrayList<>() : new ArrayList<>(newItems);
        this.displayMode = (mode == null) ? OverlayPrefs.DisplayMode.PATCH : mode;
        this.darkTheme = isDark;
        this.fontScale = Math.max(0.80f, Math.min(1.25f, fontScale));
        invalidate();
    }

    public void clear() {
        if (!items.isEmpty()) {
            items = new ArrayList<>();
            invalidate();
        }
    }

    /** 当前帧是否有可见贴片（暂停模式视为无内容），用于驱动前台复检心跳。 */
    public boolean hasContent() {
        return !items.isEmpty() && displayMode != OverlayPrefs.DisplayMode.PAUSED;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (items.isEmpty() || displayMode == OverlayPrefs.DisplayMode.PAUSED) {
            return;
        }
        int viewW = getWidth();
        int viewH = getHeight();
        if (viewW <= 0 || viewH <= 0) {
            return;
        }
        if (displayMode == OverlayPrefs.DisplayMode.PATCH) {
            drawPatchMode(canvas, viewW, viewH);
        } else {
            drawTagMode(canvas, viewW, viewH);
        }
    }

    private void drawPatchMode(Canvas canvas, int viewW, int viewH) {
        final int bgColor = darkTheme ? Color.parseColor("#FF1B1D22") : Color.parseColor("#FFFFFFFF");
        final int fgColor = darkTheme ? Color.parseColor("#FFE8ECF4") : Color.parseColor("#FF1A1C1E");
        final int subtitleFgColor = darkTheme ? Color.parseColor("#FFB0B7C3") : Color.parseColor("#FF5F6368");
        final int hintFgColor = darkTheme ? Color.parseColor("#FF9AA0A6") : Color.parseColor("#FF70757A");

        fillPaint.setColor(bgColor);
        fillPaint.setAlpha(255);

        for (OverlayItem item : items) {
            Rect b = item.bounds;
            if (b.width() < 16 || b.height() < 14) {
                continue;
            }

            // 略微向四周外扩并保持 100% 不透明无边框，彻底盖住原英文边缘抗锯齿（消除 Ca相机ra 露字重影）。
            float left = Math.max(0f, b.left - expandHPx);
            float top = Math.max(0f, b.top - expandVPx);
            float right = Math.min(viewW, b.right + expandHPx);
            float bottom = Math.min(viewH, b.bottom + expandVPx);
            float width = right - left;
            float height = bottom - top;
            if (width < 16f || height < 14f) {
                continue;
            }

            float radius = Math.min(maxCornerPx, height / 3.5f);
            tempRect.set(left, top, right, bottom);
            canvas.drawRoundRect(tempRect, radius, radius, fillPaint);

            if (item.isHint) {
                textPaint.setColor(hintFgColor);
            } else if (item.isSubtitle) {
                textPaint.setColor(subtitleFgColor);
            } else {
                textPaint.setColor(fgColor);
            }
            textPaint.setAlpha(255);

            // 按原控件左边缘左对齐，使菜单项与技能列表保持整齐的垂直基线。
            float drawX = Math.max(left + patchTextPadPx, Math.min(right - 8f * density, b.left));
            float availW = Math.max(8f, right - drawX - patchTextPadPx);

            if (item.isMultiLine) {
                drawMultiLinePatch(canvas, item.zhText, drawX, top, availW, height, left, right, bottom, viewH);
            } else {
                drawSingleLinePatch(canvas, item.zhText, drawX, top, availW, height, left, right, bottom);
            }
        }
    }

    private void drawSingleLinePatch(
            Canvas canvas,
            String text,
            float drawX,
            float top,
            float availW,
            float height,
            float clipLeft,
            float clipRight,
            float clipBottom) {
        float scaledMin = minPatchTextPx * Math.min(1.0f, fontScale);
        float scaledMax = maxPatchTextPx * fontScale;
        float upperSize = Math.min(scaledMax, Math.max(scaledMin, height * 0.58f * fontScale));
        float fittedSize = fitSingleLineTextSize(text, availW, scaledMin, upperSize);
        textPaint.setTextSize(fittedSize);

        CharSequence drawn = TextUtils.ellipsize(text, textPaint, availW, TextUtils.TruncateAt.END);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = top + (height - (fm.descent - fm.ascent)) / 2f - fm.ascent;

        canvas.save();
        canvas.clipRect(clipLeft, top, clipRight, clipBottom);
        canvas.drawText(drawn, 0, drawn.length(), drawX, baseline, textPaint);
        canvas.restore();
    }

    private void drawMultiLinePatch(
            Canvas canvas,
            String text,
            float drawX,
            float top,
            float availW,
            float height,
            float clipLeft,
            float clipRight,
            float clipBottom,
            int viewH) {
        int layoutWidth = Math.max(12, Math.round(availW));
        float maxAvailH = Math.min(height + 4f * density, viewH - top);
        float scaledMin = minPatchTextPx * Math.min(1.0f, fontScale);
        float size = maxPatchTextPx * 0.90f * fontScale;
        StaticLayout layout = buildStaticLayout(text, layoutWidth, size);
        while (size > scaledMin && layout.getHeight() > maxAvailH - 2f * density) {
            size -= 0.75f * density;
            layout = buildStaticLayout(text, layoutWidth, Math.max(scaledMin, size));
        }

        float offsetY = top + Math.max(1f * density, (height - layout.getHeight()) / 2f);
        canvas.save();
        canvas.clipRect(clipLeft, top, clipRight, clipBottom);
        canvas.translate(drawX, offsetY);
        layout.draw(canvas);
        canvas.restore();
    }

    private StaticLayout buildStaticLayout(String text, int layoutWidth, float sizePx) {
        textPaint.setTextSize(sizePx);
        return StaticLayout.Builder.obtain(text, 0, text.length(), textPaint, layoutWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(1.5f * density, 1.0f)
                .build();
    }

    private float fitSingleLineTextSize(String text, float maxWidth, float minPx, float maxPx) {
        float low = minPx;
        float high = Math.max(minPx, maxPx);
        for (int i = 0; i < 6; i++) {
            float mid = (low + high) * 0.5f;
            textPaint.setTextSize(mid);
            if (textPaint.measureText(text) <= maxWidth) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private void drawTagMode(Canvas canvas, int viewW, int viewH) {
        // 对照标签同步为「建筑纸墨极简风」：浅色用墨黑胶囊白字，深色用瓷白胶囊墨字。
        if (darkTheme) {
            fillPaint.setColor(Color.parseColor("#F2F2F2EE"));
            strokePaint.setColor(Color.parseColor("#22000000"));
            textPaint.setColor(Color.parseColor("#FF141413"));
        } else {
            fillPaint.setColor(Color.parseColor("#F2141413"));
            strokePaint.setColor(Color.parseColor("#22FFFFFF"));
            textPaint.setColor(Color.parseColor("#FFF7F7F5"));
        }
        float tagScale = Math.max(0.90f, Math.min(1.10f, fontScale));
        textPaint.setTextSize(tagTextPx * tagScale);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float lineHeight = fm.descent - fm.ascent;
        float tagHeight = lineHeight + tagPadVPx * 2f;
        float maxTagW = viewW - 8f * density;

        for (OverlayItem item : items) {
            String compact = item.zhText.replace('\n', ' ');
            float availTextW = Math.max(20f, maxTagW - tagPadHPx * 2f);
            CharSequence drawn = TextUtils.ellipsize(compact, textPaint, availTextW, TextUtils.TruncateAt.END);
            float textW = textPaint.measureText(drawn, 0, drawn.length());
            float tagW = textW + tagPadHPx * 2f;

            float tagLeft = item.bounds.left;
            if (tagLeft + tagW > viewW - 4f * density) {
                tagLeft = viewW - 4f * density - tagW;
            }
            if (tagLeft < 4f * density) {
                tagLeft = 4f * density;
            }

            float tagTop = item.bounds.bottom + tagMarginPx;
            if (tagTop + tagHeight > viewH - 4f * density) {
                tagTop = item.bounds.top - tagHeight - tagMarginPx;
            }
            if (tagTop < 4f * density) {
                tagTop = 4f * density;
            }

            float radius = tagHeight / 2f;
            tempRect.set(tagLeft, tagTop, tagLeft + tagW, tagTop + tagHeight);
            canvas.drawRoundRect(tempRect, radius, radius, fillPaint);
            canvas.drawRoundRect(tempRect, radius, radius, strokePaint);
            float baseline = tagTop + tagPadVPx - fm.ascent;
            canvas.drawText(drawn, 0, drawn.length(), tagLeft + tagPadHPx, baseline, textPaint);
        }
    }
}
