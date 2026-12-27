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
import io.antigravity.zhoverlay.core.ForegroundPolicy;
import io.antigravity.zhoverlay.core.SafetyFilter;

/**
 * 核心无障碍汉化服务：仅翻译 com.google.android.apps.antigravity，
 * 通过 TYPE_ACCESSIBILITY_OVERLAY 在零网络权限下绘制精准中文覆盖层。
 * v1.1.0 修复弹窗全屏透明蒙层误遮挡底层与 isShowingHintText() 兼容性，并同步通知栏快捷卡片。
 * v1.4.0 取消 packageNames 限制以感知前台切换：切出 Antigravity 后立即/最迟约 400ms 隐藏译文；
 * 对其他应用只读取包名，不遍历其节点。
 */
public final class AntigravityOverlayService extends AccessibilityService {
    private static final int MAX_DEPTH = 36;
    private static final int MAX_NODES = 1800;
    private static final long CONTENT_DEBOUNCE_MS = 55L;
    private static final long SCROLL_SETTLE_MS = 120L;
    private static final long COLLECTOR_FLUSH_DELAY_MS = 4000L;
    /** 贴片可见期间的前台复检周期。 */
    private static final long FOREGROUND_WATCH_MS = 400L;
    /** 窗口位置变化（手势动画）后等待稳定再重扫的延迟。 */
    private static final long MOTION_SETTLE_MS = 150L;

    private static volatile AntigravityOverlayService activeInstance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final int[] overlayOrigin = new int[2];
    /** 上次成功绘制时 Antigravity 顶层窗口的屏幕坐标，用于识别手势动画导致的位移。 */
    private final Rect lastTargetBounds = new Rect();

    private OverlayPrefs prefs;
    private GlossaryStore store;
    private WindowManager windowManager;
    private OverlayCanvasView overlayView;
    private boolean overlayAttached = false;
    private boolean scrollingSettling = false;
    private boolean collectorDirty = false;
    private boolean foregroundWatching = false;

    private final Runnable scanRunnable = this::performScan;
    private final Runnable foregroundWatchRunnable = this::checkForegroundTick;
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
                svc.hideNow();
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
        boolean fromTarget = OverlayPrefs.TARGET_PACKAGE.equals(pkg);

        // v1.4.0 隐私护栏：服务不再限定 packageNames，非目标应用的内容/滚动事件仅凭包名直接丢弃，
        // 绝不读取其节点或文字。
        if (!fromTarget
                && (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                || eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED)) {
            return;
        }

        if (prefs.getDisplayMode() == OverlayPrefs.DisplayMode.PAUSED) {
            hideNow();
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            scrollingSettling = true;
            clearOverlay();
            mainHandler.removeCallbacks(scanRunnable);
            mainHandler.postDelayed(scanRunnable, SCROLL_SETTLE_MS);
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            scrollingSettling = false;
            // 其他应用（桌面、最近任务、别的 App）切到前台：立即判定，不是 Antigravity 就当场隐藏。
            if (!fromTarget && overlayHasContent()
                    && quickVerdict(null) != ForegroundPolicy.Verdict.TARGET) {
                hideNow();
            }
            scheduleScan(CONTENT_DEBOUNCE_MS);
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            scrollingSettling = false;
            if (overlayHasContent()) {
                Rect bounds = new Rect();
                ForegroundPolicy.Verdict verdict = quickVerdict(bounds);
                if (verdict != ForegroundPolicy.Verdict.TARGET || targetBoundsMoved(bounds)) {
                    // 手势返回桌面/进入多任务时窗口位置先变化：先清空，待动画稳定后再确认是否重画。
                    hideNow();
                    scheduleScan(MOTION_SETTLE_MS);
                    return;
                }
            }
            scheduleScan(CONTENT_DEBOUNCE_MS);
            return;
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && fromTarget) {
            if (!scrollingSettling) {
                scheduleScan(CONTENT_DEBOUNCE_MS);
            }
        }
    }

    @Override
    public void onInterrupt() {
        hideNow();
    }

    @Override
    public void onDestroy() {
        activeInstance = null;
        foregroundWatching = false;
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

    /** 立即隐藏译文并停止前台复检。 */
    private void hideNow() {
        clearOverlay();
        stopForegroundWatch();
    }

    private boolean overlayHasContent() {
        return overlayView != null && overlayView.hasContent();
    }

    private AccessibilityNodeInfo safeGetRoot(AccessibilityWindowInfo win) {
        if (win == null) {
            return null;
        }
        try {
            return win.getRoot();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private AccessibilityNodeInfo safeGetActiveRoot() {
        try {
            return getRootInActiveWindow();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * 轻量前台判定：只读取窗口列表与顶层应用窗口根节点的包名，不遍历任何子节点。
     *
     * @param outTargetBounds 非空且判定为 TARGET 时写入 Antigravity 顶层窗口坐标
     */
    private ForegroundPolicy.Verdict quickVerdict(Rect outTargetBounds) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        long screenArea = Math.max(1L, (long) dm.widthPixels * dm.heightPixels);
        String myPkg = getPackageName();
        List<ForegroundPolicy.WindowSnapshot> snaps = new ArrayList<>();

        List<AccessibilityWindowInfo> windows;
        try {
            windows = getWindows();
        } catch (RuntimeException e) {
            windows = null;
        }
        if (windows == null || windows.isEmpty()) {
            // 部分 ROM 不返回窗口列表时退回活动窗口判定。
            AccessibilityNodeInfo root = safeGetActiveRoot();
            String rootPkg = (root == null || root.getPackageName() == null)
                    ? null : root.getPackageName().toString();
            snaps.add(new ForegroundPolicy.WindowSnapshot(
                    ForegroundPolicy.TYPE_APPLICATION, rootPkg, screenArea));
            ForegroundPolicy.Verdict v = ForegroundPolicy.decide(
                    snaps, screenArea, OverlayPrefs.TARGET_PACKAGE, myPkg);
            if (v == ForegroundPolicy.Verdict.TARGET && outTargetBounds != null && root != null) {
                root.getBoundsInScreen(outTargetBounds);
            }
            return v;
        }

        List<AccessibilityWindowInfo> sorted = new ArrayList<>(windows);
        Collections.sort(sorted, Comparator.comparingInt(AccessibilityWindowInfo::getLayer).reversed());
        for (AccessibilityWindowInfo win : sorted) {
            Rect winRect = new Rect();
            win.getBoundsInScreen(winRect);
            long area = winRect.isEmpty() ? 0L : (long) winRect.width() * winRect.height();
            int type = win.getType();
            if (type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                snaps.add(new ForegroundPolicy.WindowSnapshot(type, null, area));
                continue;
            }
            if (area <= 0L) {
                continue;
            }
            AccessibilityNodeInfo root = safeGetRoot(win);
            String rootPkg = (root == null || root.getPackageName() == null)
                    ? null : root.getPackageName().toString();
            snaps.add(new ForegroundPolicy.WindowSnapshot(type, rootPkg, area));
            if (outTargetBounds != null && OverlayPrefs.TARGET_PACKAGE.equals(rootPkg)) {
                outTargetBounds.set(winRect);
            }
            // 判定只取决于最上层的应用窗口，无需再读取下层窗口。
            break;
        }
        return ForegroundPolicy.decide(snaps, screenArea, OverlayPrefs.TARGET_PACKAGE, myPkg);
    }

    private boolean targetBoundsMoved(Rect currentBounds) {
        return !lastTargetBounds.isEmpty()
                && currentBounds != null
                && !currentBounds.isEmpty()
                && !lastTargetBounds.equals(currentBounds);
    }

    private void startForegroundWatch() {
        if (foregroundWatching) {
            return;
        }
        foregroundWatching = true;
        mainHandler.postDelayed(foregroundWatchRunnable, FOREGROUND_WATCH_MS);
    }

    private void stopForegroundWatch() {
        foregroundWatching = false;
        mainHandler.removeCallbacks(foregroundWatchRunnable);
    }

    /** 贴片可见期间的前台复检：兜底处理系统未及时派发窗口事件、或手势动画只移动画面的情况。 */
    private void checkForegroundTick() {
        if (!foregroundWatching) {
            return;
        }
        if (!overlayHasContent() || prefs == null
                || prefs.getDisplayMode() == OverlayPrefs.DisplayMode.PAUSED) {
            foregroundWatching = false;
            return;
        }
        Rect bounds = new Rect();
        ForegroundPolicy.Verdict verdict = quickVerdict(bounds);
        if (verdict != ForegroundPolicy.Verdict.TARGET || targetBoundsMoved(bounds)) {
            hideNow();
            // 若只是动画结束后仍停留在 Antigravity，稍后重扫会自动恢复贴片。
            scheduleScan(MOTION_SETTLE_MS);
            return;
        }
        mainHandler.postDelayed(foregroundWatchRunnable, FOREGROUND_WATCH_MS);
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
            hideNow();
            return;
        }

        // v1.4.0 前台闸门：顶层应用不是 Antigravity（含根节点不可读、本助手、大面积系统面板）一律隐藏。
        Rect targetBounds = new Rect();
        if (quickVerdict(targetBounds) != ForegroundPolicy.Verdict.TARGET) {
            hideNow();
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

        List<AccessibilityWindowInfo> windows;
        try {
            windows = getWindows();
        } catch (RuntimeException e) {
            windows = null;
        }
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
                    hideNow();
                    return;
                }
                if (type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    occluders.add(winRect);
                    continue;
                }
                if (type != AccessibilityWindowInfo.TYPE_APPLICATION) {
                    continue;
                }

                AccessibilityNodeInfo root = safeGetRoot(win);
                if (root == null) {
                    if (!topAppChecked) {
                        // 顶层应用窗口不可读，视为外部应用，避免翻译被其压住的 Antigravity。
                        hideNow();
                        return;
                    }
                    continue;
                }
                String rootPkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
                if (myPkg.equals(rootPkg)) {
                    hideNow();
                    return;
                }
                if (!topAppChecked) {
                    topAppChecked = true;
                    if (!OverlayPrefs.TARGET_PACKAGE.equals(rootPkg)) {
                        hideNow();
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
                hideNow();
                return;
            }
        } else {
            AccessibilityNodeInfo root = safeGetActiveRoot();
            if (root == null || root.getPackageName() == null
                    || !OverlayPrefs.TARGET_PACKAGE.equals(root.getPackageName().toString())) {
                hideNow();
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
        lastTargetBounds.set(targetBounds);
        if (overlayView.hasContent()) {
            startForegroundWatch();
        } else {
            stopForegroundWatch();
        }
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
