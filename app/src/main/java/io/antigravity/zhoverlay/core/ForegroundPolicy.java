package io.antigravity.zhoverlay.core;

import java.util.List;

/**
 * 前台判定策略（纯 Java，无 Android 依赖，便于 JVM 单测）。
 * 调用方按图层从高到低传入窗口快照，返回当前是否允许绘制译文。
 * 窗口类型常量与 AccessibilityWindowInfo.TYPE_* 数值保持一致。
 */
public final class ForegroundPolicy {
    public static final int TYPE_APPLICATION = 1;
    public static final int TYPE_INPUT_METHOD = 2;
    public static final int TYPE_SYSTEM = 3;
    public static final int TYPE_ACCESSIBILITY_OVERLAY = 4;

    /** 大面积系统窗口（通知栏/快捷面板）占屏阈值。 */
    public static final double SHADE_AREA_RATIO = 0.40;

    public enum Verdict {
        /** 顶层应用为 Antigravity，可绘制。 */
        TARGET,
        /** 顶层为其他应用，或根节点不可读（视为外部应用）。 */
        FOREIGN,
        /** 顶层为本助手自身。 */
        SELF,
        /** 通知栏等大面积系统面板遮挡。 */
        SHADE
    }

    public static final class WindowSnapshot {
        public final int type;
        /** 根节点包名；根节点为空时为 null。 */
        public final String rootPackage;
        public final long area;

        public WindowSnapshot(int type, String rootPackage, long area) {
            this.type = type;
            this.rootPackage = rootPackage;
            this.area = area;
        }
    }

    private ForegroundPolicy() {
    }

    public static Verdict decide(
            List<WindowSnapshot> byLayerDesc,
            long screenArea,
            String targetPkg,
            String selfPkg) {
        if (byLayerDesc == null) {
            return Verdict.FOREIGN;
        }
        for (WindowSnapshot w : byLayerDesc) {
            if (w == null || w.type == TYPE_ACCESSIBILITY_OVERLAY || w.area <= 0L) {
                continue;
            }
            if (w.type == TYPE_SYSTEM && w.area > screenArea * SHADE_AREA_RATIO) {
                return Verdict.SHADE;
            }
            // 输入法与小型系统窗口（状态栏、导航栏）不决定前台归属，由调用方作为遮挡处理。
            if (w.type != TYPE_APPLICATION) {
                continue;
            }
            // 修复：顶层应用根节点不可读时不再跳过，避免翻译被外部应用压住的 Antigravity。
            if (w.rootPackage == null || w.rootPackage.isEmpty()) {
                return Verdict.FOREIGN;
            }
            if (w.rootPackage.equals(selfPkg)) {
                return Verdict.SELF;
            }
            return w.rootPackage.equals(targetPkg) ? Verdict.TARGET : Verdict.FOREIGN;
        }
        return Verdict.FOREIGN;
    }
}
