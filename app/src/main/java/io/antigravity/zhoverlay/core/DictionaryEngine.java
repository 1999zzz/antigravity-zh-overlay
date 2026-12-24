package io.antigravity.zhoverlay.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 离线词库匹配引擎：结合内置精准词典、用户覆盖词条、省略号截断前缀匹配与受控正则模板，
 * 并原生支持 Jetpack Compose 多行合并语义节点的按行拆解翻译。
 */
public final class DictionaryEngine {
    public static final int MAX_MULTILINE_COUNT = 4;
    public static final int MAX_MULTILINE_TOTAL_LENGTH = 180;
    public static final int MAX_COLLECT_MULTILINE_COUNT = 3;
    public static final int MIN_PREFIX_MATCH_LEN = 14;
    public static final int MIN_INDEXED_KEY_LEN = 16;

    private final LinkedHashMap<String, String> builtInCanonical = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> builtInDisplay = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> userCanonical = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> userDisplay = new LinkedHashMap<>();
    private final List<Map.Entry<String, String>> userPrefixEntries = new ArrayList<>();
    private final List<Map.Entry<String, String>> builtInPrefixEntries = new ArrayList<>();
    private final List<TemplateRule> userTemplates = new ArrayList<>();
    private final List<TemplateRule> builtInTemplates = new ArrayList<>();

    public DictionaryEngine(GlossaryData builtIn, GlossaryData userOverride) {
        if (builtIn != null) {
            for (Map.Entry<String, String> entry : builtIn.getExact().entrySet()) {
                String k = SafetyFilter.normalize(entry.getKey());
                String v = entry.getValue().trim();
                if (!k.isEmpty() && !v.isEmpty()) {
                    String canonical = SafetyFilter.canonicalKey(k);
                    builtInDisplay.put(k, v);
                    builtInCanonical.put(canonical, v);
                    if (canonical.length() >= MIN_INDEXED_KEY_LEN) {
                        builtInPrefixEntries.add(Map.entry(canonical, v));
                    }
                }
            }
            builtInTemplates.addAll(builtIn.getTemplates());
        }
        if (userOverride != null) {
            for (Map.Entry<String, String> entry : userOverride.getExact().entrySet()) {
                String k = SafetyFilter.normalize(entry.getKey());
                String v = entry.getValue().trim();
                if (!k.isEmpty() && !v.isEmpty()) {
                    String canonical = SafetyFilter.canonicalKey(k);
                    userDisplay.put(k, v);
                    userCanonical.put(canonical, v);
                    if (canonical.length() >= MIN_INDEXED_KEY_LEN) {
                        userPrefixEntries.add(Map.entry(canonical, v));
                    }
                }
            }
            userTemplates.addAll(userOverride.getTemplates());
        }
    }

    /**
     * 执行安全翻译。若未命中或触发代码/编辑区/命令名安全护栏，返回 null。
     */
    public String translate(String rawText, boolean isEditable, boolean isHint) {
        if (rawText == null || rawText.trim().isEmpty()) {
            return null;
        }
        if (isEditable && !isHint) {
            return null;
        }
        if (rawText.indexOf('\n') >= 0) {
            return translateMultiLine(rawText, isHint);
        }
        return translateSingleLine(rawText, isEditable, isHint);
    }

    private String translateMultiLine(String rawText, boolean isHint) {
        String trimmed = rawText.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_MULTILINE_TOTAL_LENGTH) {
            return null;
        }
        if (SafetyFilter.containsCjk(trimmed) || SafetyFilter.hasStructuralCodeMarkers(trimmed)) {
            return null;
        }
        String[] lines = trimmed.split("\\r?\\n");
        if (lines.length > MAX_MULTILINE_COUNT) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        int hitCount = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i > 0) {
                out.append('\n');
            }
            String normLine = SafetyFilter.normalize(line);
            if (normLine.isEmpty()) {
                continue;
            }
            String zh = translateSingleLine(normLine, false, isHint);
            if (zh != null) {
                out.append(zh);
                hitCount++;
            } else {
                out.append(normLine);
            }
        }
        return hitCount > 0 ? out.toString() : null;
    }

    public String translateSingleLine(String text, boolean isEditable, boolean isHint) {
        if (!SafetyFilter.isSafeForTranslation(text, isEditable, isHint)) {
            return null;
        }
        String normalized = SafetyFilter.normalize(text);
        String key = SafetyFilter.canonicalKey(normalized);

        String userHit = userCanonical.get(key);
        if (userHit != null) {
            return userHit;
        }
        String builtInHit = builtInCanonical.get(key);
        if (builtInHit != null) {
            return builtInHit;
        }

        // 支持 Android 按屏宽截断的 "..." 说明句前缀匹配（例如 "Run until the specified goal is complete..."）。
        if (normalized.endsWith("...")) {
            String prefixKey = SafetyFilter.canonicalKey(
                    normalized.substring(0, normalized.length() - 3));
            if (prefixKey.length() >= MIN_PREFIX_MATCH_LEN) {
                String userPrefixHit = findPrefixMatch(userPrefixEntries, prefixKey);
                if (userPrefixHit != null) {
                    return userPrefixHit;
                }
                String builtInPrefixHit = findPrefixMatch(builtInPrefixEntries, prefixKey);
                if (builtInPrefixHit != null) {
                    return builtInPrefixHit;
                }
            }
        }

        for (TemplateRule rule : userTemplates) {
            String hit = rule.apply(normalized);
            if (hit != null && !hit.isEmpty()) {
                return hit;
            }
        }
        for (TemplateRule rule : builtInTemplates) {
            String hit = rule.apply(normalized);
            if (hit != null && !hit.isEmpty()) {
                return hit;
            }
        }
        return null;
    }

    private String findPrefixMatch(List<Map.Entry<String, String>> entries, String prefixKey) {
        String bestValue = null;
        int bestKeyLen = Integer.MAX_VALUE;
        for (Map.Entry<String, String> entry : entries) {
            String candidateKey = entry.getKey();
            if (candidateKey.startsWith(prefixKey) && candidateKey.length() < bestKeyLen) {
                bestValue = entry.getValue();
                bestKeyLen = candidateKey.length();
            }
        }
        return bestValue;
    }

    /**
     * 提取文本中未命中词库（含前缀截断匹配）且符合短 UI/说明特征的候选英文词条，用于漏词采集模式。
     */
    public List<String> collectUnmatchedCandidates(String rawText, boolean isEditable, boolean isHint) {
        if (rawText == null || rawText.trim().isEmpty()) {
            return Collections.emptyList();
        }
        if (isEditable && !isHint) {
            return Collections.emptyList();
        }
        String trimmed = rawText.trim();
        if (trimmed.length() > MAX_MULTILINE_TOTAL_LENGTH
                || SafetyFilter.containsCjk(trimmed)
                || SafetyFilter.hasStructuralCodeMarkers(trimmed)) {
            return Collections.emptyList();
        }
        String[] lines = trimmed.split("\\r?\\n");
        if (lines.length > MAX_COLLECT_MULTILINE_COUNT) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            if (!SafetyFilter.isCandidateForCollection(line, false, isHint)) {
                continue;
            }
            String norm = SafetyFilter.normalize(line);
            if (translateSingleLine(norm, false, isHint) == null) {
                out.add(norm);
            }
        }
        return out;
    }

    public int getBuiltInCount() {
        return builtInDisplay.size();
    }

    public int getUserCount() {
        return userDisplay.size();
    }

    public int getTemplateCount() {
        return userTemplates.size() + builtInTemplates.size();
    }

    public Map<String, String> getBuiltInDisplayEntries() {
        return Collections.unmodifiableMap(builtInDisplay);
    }

    public Map<String, String> getUserDisplayEntries() {
        return Collections.unmodifiableMap(userDisplay);
    }

    /**
     * 返回合并后的完整展示词表（用户自定义覆盖内置条目）。
     */
    public LinkedHashMap<String, String> getMergedDisplayEntries() {
        LinkedHashMap<String, String> merged = new LinkedHashMap<>();
        LinkedHashMap<String, String> keyIndex = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : builtInDisplay.entrySet()) {
            String canonical = SafetyFilter.canonicalKey(e.getKey());
            keyIndex.put(canonical, e.getKey());
            merged.put(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, String> e : userDisplay.entrySet()) {
            String canonical = SafetyFilter.canonicalKey(e.getKey());
            String existingKey = keyIndex.get(canonical);
            if (existingKey != null && !existingKey.equals(e.getKey())) {
                merged.remove(existingKey);
            }
            keyIndex.put(canonical, e.getKey());
            merged.put(e.getKey(), e.getValue());
        }
        return merged;
    }

    public boolean isUserOverride(String key) {
        return userCanonical.containsKey(SafetyFilter.canonicalKey(key));
    }
}
