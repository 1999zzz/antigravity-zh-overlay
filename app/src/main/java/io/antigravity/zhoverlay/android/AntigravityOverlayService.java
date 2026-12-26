package io.antigravity.zhoverlay.android;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.antigravity.zhoverlay.core.DictionaryEngine;
import io.antigravity.zhoverlay.core.SafetyFilter;

/**
 * 核心无障碍汉化服务：仅监听 com.google.android.apps.antigravity，
 * 通过 TYPE_ACCESSIBILITY_OVERLAY 在零网络权限下绘制精准中文覆盖层。
 * v1.1.0 修复弹窗全屏透明蒙层误遮挡底层与 isShowingHintText() 兼容性，并同步通知栏快捷卡片。
 */
public final class AntigravityOverlayService extends AccessibilityService {
    private static final int MAX_DEPTH = 36;
    private static final int MAX_NODES = 1800;
    private static final long CONTENT_DEBOUNCE_MS = 55L;
    private static final long SCROLL_SETTLE_MS = 120L;
    private static final long COLLECTOR_FLUSH_DELAY_MS = 4000L;

    private static volatile AntigravityOverlayService activeInstance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final int[] overlayOrigin = new int[2];

    private OverlayPrefs prefs;
    private GlossaryStore store;
    private WindowManager windowManager;
    private OverlayCanvasView overlayView;
    private boolean overlayAttached = false;
    private boolean scrollingSettling = false;
    private boolean collectorDirty = false;

    private final Runnable scanRunnable = this::performScan;
    private final Runnable flushCollectorRunnable = () -> {
        if (collectorDirty && store != null) {
            collectorDirty = false;
            ioExecutor.execute(() -> {
                store.saveCollector();
                mainHandler.post(() -> QuickControlNotification.sync(AntigravityOverlayService.this));
            });
        }
    };

    public static boolean isServiceRunning() {
        return activeInstance != null;
    }

    public static void notifyConfigChanged() {
        AntigravityOverlayService svc = activeInstance;
        if (svc == null) {
            return;
        }
        svc.mainHandler.post(() -> {
            QuickControlNotification.sync(svc);
            OverlayQuickTileService.requestRefresh(svc);
            OverlayPrefs.DisplayMode mode = svc.prefs.getDisplayMode();
            if (mode == OverlayPrefs.DisplayMode.PAUSED) {
                svc.clearOverlay();
            } else {
                svc.scheduleScan(0L);
            }
        });
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = new OverlayPrefs(this);
        store = GlossaryStore.getInstance(this);
        // 必须从 AccessibilityService 实例本身获取 WindowManager，确保 TYPE_ACCESSIBILITY_OVERLAY 合法挂载。
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        attachOverlayIfNeeded();
        activeInstance = this;
        QuickControlNotification.sync(this);
        OverlayQuickTileService.requestRefresh(this);
        scheduleScan(80L);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || prefs == null) {
            return;
        }
        int eventType = event.getEventType();
        CharSequence pkgCs = event.getPackageName();
        String pkg = pkgCs == null ? "" : pkgCs.toString();

        if (prefs.getDisplayMode() == OverlayPrefs.DisplayMode.PAUSED) {
            clearOverlay();
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (OverlayPrefs.TARGET_PACKAGE.equals(pkg)) {
                scrollingSettling = true;
                clearOverlay();
                mainHandler.removeCallbacks(scanRunnable);
                mainHandler.postDelayed(scanRunnable, SCROLL_SETTLE_MS);
            }
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            scrollingSettling = false;
            scheduleScan(CONTENT_DEBOUNCE_MS);
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                && OverlayPrefs.TARGET_PACKAGE.equals(pkg)) {
            if (!scrollingSettling) {
                scheduleScan(CONTENT_DEBOUNCE_MS);
            }
        }
    }

    @Override
    public void onInterrupt() {
        clearOverlay();
    }

    @Override
    public void onDestroy() {
        activeInstance = null;
        mainHandler.removeCallbacksAndMessages(null);
        if (collectorDirty && store != null) {
            collectorDirty = false;
            store.saveCollector();
        }
        QuickControlNotification.cancel(this);
        OverlayQuickTileService.requestRefresh(this);
        ioExecutor.shutdown();
        detachOverlay();
        super.onDestroy();
    }

    private void attachOverlayIfNeeded() {
        if (overlayAttached || windowManager == null) {
            return;
        }
        overlayView = new OverlayCanvasView(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        try {
            windowManager.addView(overlayView, lp);
            overlayAttached = true;
        } catch (RuntimeException ignored) {
            overlayAttached = false;
        }
    }

    private void detachOverlay() {
        if (overlayAttached && windowManager != null && overlayView != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (RuntimeException ignored) {
                // 视图可能已由系统销毁。
            }
        }
        overlayAttached = false;
        overlayView = null;
    }

    private void clearOverlay() {
        if (overlayView != null) {
            overlayView.clear();
        }
    }

    private void scheduleScan(long delayMs) {
        mainHandler.removeCallbacks(scanRunnable);
        mainHandler.postDelayed(scanRunnable, delayMs);
    }

    private void performScan() {
        scrollingSettling = false;
        if (!overlayAttached) {
            attachOverlayIfNeeded();
        }
        if (overlayView == null || prefs == null || store == null) {
            return;
        }
        OverlayPrefs.DisplayMode mode = prefs.getDisplayMode();
        if (mode == OverlayPrefs.DisplayMode.PAUSED) {
            overlayView.clear();
            return;
        }

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        int screenH = dm.heightPixels;
        long screenArea = Math.max(1L, (long) screenW * screenH);

        overlayView.getLocationOnScreen(overlayOrigin);
        int offsetX = overlayOrigin[0];
        int offsetY = overlayOrigin[1];

        DictionaryEngine engine = store.getEngine();
        boolean collect = prefs.isCollectUnmatched();
        boolean isDark = prefs.resolveDarkTheme(this);

        List<OverlayCanvasView.OverlayItem> items = new ArrayList<>();
        List<Rect> acceptedScreenRects = new ArrayList<>();
        List<Rect> occluders = new ArrayList<>();

        List<AccessibilityWindowInfo> windows = getWindows();
        if (windows != null && !windows.isEmpty()) {
            List<AccessibilityWindowInfo> sorted = new ArrayList<>(windows);
            Collections.sort(sorted, Comparator.comparingInt(AccessibilityWindowInfo::getLayer).reversed());

            boolean foundTargetApp = false;
            boolean topAppChecked = false;
            String myPkg = getPackageName();

            for (AccessibilityWindowInfo win : sorted) {
                int type = win.getType();
                if (type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) {
                    continue;
                }
                Rect winRect = new Rect();
                win.getBoundsInScreen(winRect);
                if (winRect.isEmpty()) {
                    continue;
                }
                long winArea = (long) winRect.width() * winRect.height();

                // 若系统通知栏/快捷面板等遮挡屏幕大部分区域，立即隐藏译文。
                if (type == AccessibilityWindowInfo.TYPE_SYSTEM && winArea > screenArea * 0.40) {
                    overlayView.clear();
                    return;
                }
                if (type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    occluders.add(winRect);
                    continue;
                }
                if (type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                    continue;
                }

                AccessibilityNodeInfo root = win.getRoot();
                if (root == null) {
                    continue;
                }
                String rootPkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
                if (myPkg.equals(rootPkg)) {
                    overlayView.clear();
                    return;
                }
                if (!topAppChecked) {
                    topAppChecked = true;
                    if (!OverlayPrefs.TARGET_PACKAGE.equals(rootPkg)) {
                        overlayView.clear();
                        return;
                    }
                }
                if (!OverlayPrefs.TARGET_PACKAGE.equals(rootPkg)) {
                    occluders.add(winRect);
                    continue;
                }

                foundTargetApp = true;
                int[] nodeCounter = new int[1];
                Rect windowContentUnion = new Rect();
                int compactMaxHeightPx = Math.round(48f * dm.density);
                traverseNode(
                        root,
                        0,
                        nodeCounter,
                        engine,
                        collect,
                        screenW,
                        screenH,
                        winArea,
                        compactMaxHeightPx,
                        offsetX,
                        offsetY,
                        occluders,
                        acceptedScreenRects,
                        windowContentUnion,
                        items);

                // 修复 Compose 弹出菜单透明全屏蒙层误清空底层 Remote / 6/6 steps / Steer or ask 的问题。
                long unionArea = windowContentUnion.isEmpty()
                        ? 0L
                        : (long) windowContentUnion.width() * windowContentUnion.height();
                if (winArea > screenArea * 0.85
                        && unionArea > 0L
                        && unionArea < winArea * 0.72) {
                    Rect popupCard = new Rect(windowContentUnion);
                    int pad = Math.round(16f * dm.density);
                    popupCard.inset(-pad, -pad);
                    popupCard.intersect(0, 0, screenW, screenH);
                    occluders.add(popupCard);
                } else {
                    occluders.add(winRect);
                }
            }

            if (!foundTargetApp) {
                overlayView.clear();
                return;
            }
        } else {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null
                    || !OverlayPrefs.TARGET_PACKAGE.equals(root.getPackageName().toString())) {
                overlayView.clear();
                return;
            }
            int[] nodeCounter = new int[1];
            Rect windowContentUnion = new Rect();
            int compactMaxHeightPx = Math.round(48f * dm.density);
            traverseNode(
                    root,
                    0,
                    nodeCounter,
                    engine,
                    collect,
                    screenW,
                    screenH,
                    screenArea,
                    compactMaxHeightPx,
                    offsetX,
                    offsetY,
                    occluders,
                    acceptedScreenRects,
                    windowContentUnion,
                    items);
        }

        overlayView.setFrame(items, mode, isDark, prefs.getFontScale().getFactor());
        if (collectorDirty) {
            mainHandler.removeCallbacks(flushCollectorRunnable);
            mainHandler.postDelayed(flushCollectorRunnable, COLLECTOR_FLUSH_DELAY_MS);
        }
    }

    private void traverseNode(
            AccessibilityNodeInfo node,
            int depth,
            int[] nodeCounter,
            DictionaryEngine engine,
            boolean collect,
            int screenW,
            int screenH,
            long winArea,
            int compactMaxHeightPx,
            int offsetX,
            int offsetY,
            List<Rect> occluders,
            List<Rect> acceptedScreenRects,
            Rect windowContentUnion,
            List<OverlayCanvasView.OverlayItem> outItems) {
        if (node == null || depth > MAX_DEPTH || nodeCounter[0] >= MAX_NODES) {
            return;
        }
        // 先过滤不可见节点再计数，防止屏幕外历史消息耗尽节点预算导致底部 5/5 steps 与 Orchestrator 漏扫描。
        if (!node.isVisibleToUser()) {
            return;
        }
        nodeCounter[0]++;

        // 后序遍历：优先扫描子节点，防止 Compose 外层合并语义容器重复覆盖子节点。
        int childCount = node.getChildCount();
        for (int i = 0; i < childCount; i++) {
            if (nodeCounter[0] >= MAX_NODES) {
                break;
            }
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                traverseNode(
                        child,
                        depth + 1,
                        nodeCounter,
                        engine,
                        collect,
                        screenW,
                        screenH,
                        winArea,
                        compactMaxHeightPx,
                        offsetX,
                        offsetY,
                        occluders,
                        acceptedScreenRects,
                        windowContentUnion,
                        outItems);
            }
        }

        Rect screenRect = new Rect();
        node.getBoundsInScreen(screenRect);
        int w = screenRect.width();
        int h = screenRect.height();
        if (w <= 0 || h <= 0) {
            return;
        }
        boolean intersectsScreen = screenRect.bottom > 0 && screenRect.top < screenH
                && screenRect.right > 0 && screenRect.left < screenW;

        boolean isEditable = node.isEditable();
        CharSequence rawCs = node.getText();
        boolean isHint = node.isShowingHintText();
        if (rawCs == null || rawCs.length() == 0) {
            // 仅在空输入框时读取 hintText，绝不将纯图标按钮的 contentDescription 覆盖为文字。
            if (isEditable) {
                CharSequence hintCs = node.getHintText();
                if (hintCs != null && hintCs.length() > 0) {
                    rawCs = hintCs;
                    isHint = true;
                }
            }
        }

        // 统计非全屏蒙层的可见文本/叶子节点联合包围框，精准识别透明背景下的局部弹窗卡片。
        long nodeArea = (long) w * h;
        if (intersectsScreen
                && nodeArea < winArea * 0.80
                && (childCount == 0 || (rawCs != null && rawCs.length() > 0))) {
            if (windowContentUnion.isEmpty()) {
                windowContentUnion.set(screenRect);
            } else {
                windowContentUnion.union(screenRect);
            }
        }

        if (rawCs == null || rawCs.length() == 0) {
            return;
        }
        if (w < 16 || h < 14) {
            return;
        }
        if (w > screenW * 0.96f && h > screenH * 0.45f) {
            return;
        }
        if (!intersectsScreen) {
            return;
        }
        if (isOccluded(screenRect, occluders) || overlapsAccepted(screenRect, acceptedScreenRects)) {
            return;
        }

        String rawText = rawCs.toString();
        DictionaryEngine.TranslationResult result = engine.translateDetailed(rawText, isEditable, isHint);
        if (result != null) {
            Rect localRect = new Rect(screenRect);
            localRect.offset(-offsetX, -offsetY);
            boolean isMultiLine = result.text.indexOf('\n') >= 0;
            acceptedScreenRects.add(screenRect);
            outItems.add(new OverlayCanvasView.OverlayItem(
                    localRect,
                    result.text,
                    SafetyFilter.normalize(rawText),
                    isMultiLine,
                    isHint,
                    result.isDescription));
            return;
        }

        if (collect) {
            List<String> candidates = engine.collectUnmatchedCandidates(rawText, isEditable, isHint);
            if (!candidates.isEmpty()) {
                for (String candidate : candidates) {
                    if (store.getCollector().record(candidate)) {
                        collectorDirty = true;
                    }
                }
            } else if (!isEditable
                    && rawText.length() > SafetyFilter.MAX_COLLECTION_LENGTH
                    && rawText.indexOf('\n') < 0
                    && h <= compactMaxHeightPx) {
                String compact = engine.extractCompactEllipsizedCandidate(rawText);
                if (compact != null && store.getCollector().record(compact)) {
                    collectorDirty = true;
                }
            }
        }
    }

    private boolean isOccluded(Rect target, List<Rect> occluders) {
        if (occluders.isEmpty()) {
            return false;
        }
        int cx = target.centerX();
        int cy = target.centerY();
        long area = Math.max(1L, (long) target.width() * target.height());
        for (Rect occ : occluders) {
            if (occ.contains(cx, cy)) {
                return true;
            }
            if (Rect.intersects(target, occ)) {
                int iw = Math.min(target.right, occ.right) - Math.max(target.left, occ.left);
                int ih = Math.min(target.bottom, occ.bottom) - Math.max(target.top, occ.top);
                if (iw > 0 && ih > 0 && (long) iw * ih > area * 0.35) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean overlapsAccepted(Rect target, List<Rect> accepted) {
        if (accepted.isEmpty()) {
            return false;
        }
        long targetArea = Math.max(1L, (long) target.width() * target.height());
        for (Rect existing : accepted) {
            if (!Rect.intersects(target, existing)) {
                continue;
            }
            int iw = Math.min(target.right, existing.right) - Math.max(target.left, existing.left);
            int ih = Math.min(target.bottom, existing.bottom) - Math.max(target.top, existing.top);
            if (iw <= 0 || ih <= 0) {
                continue;
            }
            long interArea = (long) iw * ih;
            long existingArea = Math.max(1L, (long) existing.width() * existing.height());
            if (interArea > existingArea * 0.55 || interArea > targetArea * 0.55) {
                return true;
            }
        }
        return false;
    }
}
