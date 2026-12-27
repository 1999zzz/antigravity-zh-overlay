package io.antigravity.zhoverlay.core;

import java.util.HashMap;
import java.util.Map;

/**
 * 按动作键防抖：同一动作在窗口期内的重复触发会被忽略，避免通知大按钮连点导致「开了又关」。
 */
public final class ToggleDebouncer {
    private final long windowMs;
    private final Map<String, Long> lastAccepted = new HashMap<>();

    public ToggleDebouncer(long windowMs) {
        this.windowMs = windowMs;
    }

    /** 返回 true 表示本次触发有效；nowMs 应为单调时钟（如 elapsedRealtime）。 */
    public synchronized boolean tryAcquire(String key, long nowMs) {
        if (key == null) {
            return false;
        }
        Long last = lastAccepted.get(key);
        // 时钟回退（如重启后静态实例残留）时直接放行。
        if (last != null && nowMs >= last && nowMs - last < windowMs) {
            return false;
        }
        lastAccepted.put(key, nowMs);
        return true;
    }
}
