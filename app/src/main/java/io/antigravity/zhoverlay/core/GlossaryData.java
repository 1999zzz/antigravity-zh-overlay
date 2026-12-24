package io.antigravity.zhoverlay.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 词库数据结构，包含精确词条映射与受控正则模板列表。
 */
public final class GlossaryData {
    private final int schemaVersion;
    private final String targetPackage;
    private final LinkedHashMap<String, String> exact;
    private final List<TemplateRule> templates;

    public GlossaryData(
            int schemaVersion,
            String targetPackage,
            Map<String, String> exact,
            List<TemplateRule> templates) {
        this.schemaVersion = schemaVersion > 0 ? schemaVersion : 1;
        this.targetPackage = (targetPackage == null || targetPackage.trim().isEmpty())
                ? "com.google.android.apps.antigravity"
                : targetPackage.trim();
        this.exact = new LinkedHashMap<>();
        if (exact != null) {
            for (Map.Entry<String, String> entry : exact.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    String k = SafetyFilter.normalize(entry.getKey());
                    String v = entry.getValue().trim();
                    if (!k.isEmpty() && !v.isEmpty()) {
                        this.exact.put(k, v);
                    }
                }
            }
        }
        this.templates = new ArrayList<>();
        if (templates != null) {
            for (TemplateRule rule : templates) {
                if (rule != null) {
                    this.templates.add(rule);
                }
            }
        }
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public String getTargetPackage() {
        return targetPackage;
    }

    public LinkedHashMap<String, String> getExact() {
        return exact;
    }

    public List<TemplateRule> getTemplates() {
        return templates;
    }
}
