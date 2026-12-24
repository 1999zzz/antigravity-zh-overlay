package io.antigravity.zhoverlay.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 离线词库匹配引擎：结合内置精准词典、用户覆盖词条、双向前缀匹配与受控正则模板，
 * 支持 Jetpack Compose 在无障碍树中返回完整长描述（200–1200 字符）或视觉截断（...）文本的精准命中，
 * 以及多行合并语义节点的按行拆解翻译。
 */
public final class DictionaryEngine {
    public static final int MAX_MULTILINE_COUNT = 4;
    public static final int MAX_MULTILINE_TOTAL_LENGTH = 180;
    public static final int MAX_COLLECT_MULTILINE_COUNT = 3;
    public static final int MIN_TRUNCATED_PREFIX_LEN = 14;
    public static final int MIN_USER_INDEXED_KEY_LEN = 14;
    public static final int MIN_BUILTIN_INDEXED_KEY_LEN = 18;
    public static final int MAX_PREFIX_HEAD_LEN = 160;
    public static final int MAX_DESCRIPTION_SCAN_LEN = 1500;
    public static final int SUBTITLE_KEY_LEN_THRESHOLD = 28;
    public static final int COMPACT_COLLECT_HEAD_LEN = 64;

    /**
     * 翻译结果封装，标记是否属于较长的命令/技能说明，便于浮层使用柔和副标题字色。
     */
    public static final class TranslationResult {
        public final String text;
        public final boolean isDescription;

        public TranslationResult(String text, boolean isDescription) {
            this.text = text;
            this.isDescription = isDescription;
        }
    }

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
                    String stripped = stripTrailingEllipsis(canonical);
                    if (stripped.length() >= MIN_BUILTIN_INDEXED_KEY_LEN) {
                        builtInPrefixEntries.add(Map.entry(stripped, v));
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
                    String stripped = stripTrailingEllipsis(canonical);
                    if (stripped.length() >= MIN_USER_INDEXED_KEY_LEN) {
                        userPrefixEntries.add(Map.entry(stripped, v));
                    }
                }
            }
            userTemplates.addAll(userOverride.getTemplates());
        }
    }

    private static String stripTrailingEllipsis(String canonicalKey) {
        if (canonicalKey.endsWith("...")) {
            return canonicalKey.substring(0, canonicalKey.length() - 3).trim();
        }
        return canonicalKey;
    }

    /**
     * 执行安全翻译（兼容旧接口）。未命中或触发护栏时返回 null。
     */
    public String translate(String rawText, boolean isEditable, boolean isHint) {
        TranslationResult res = translateDetailed(rawText, isEditable, isHint);
        return res == null ? null : res.text;
    }

    /**
     * 执行安全翻译并返回副标题属性标记。
     */
    public TranslationResult translateDetailed(String rawText, boolean isEditable, boolean isHint) {
        if (rawText == null || rawText.trim().isEmpty()) {
            return null;
        }
        if (isEditable && !isHint) {
            return null;
        }
        if (rawText.indexOf('\n') >= 0) {
            String multi = translateMultiLine(rawText, isHint);
            return multi == null ? null : new TranslationResult(multi, false);
        }
        return translateSingleLineDetailed(rawText, isEditable, isHint);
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
        TranslationResult res = translateSingleLineDetailed(text, isEditable, isHint);
        return res == null ? null : res.text;
    }

    public TranslationResult translateSingleLineDetailed(String text, boolean isEditable, boolean isHint) {
        if (text == null || (isEditable && !isHint)) {
            return null;
        }
        boolean safeShort = SafetyFilter.isSafeForTranslation(text, isEditable, isHint);
        if (safeShort) {
            String normalized = SafetyFilter.normalize(text);
            String key = SafetyFilter.canonicalKey(normalized);

            String userHit = userCanonical.get(key);
            if (userHit != null) {
                return new TranslationResult(userHit, key.length() >= SUBTITLE_KEY_LEN_THRESHOLD);
            }
            String builtInHit = builtInCanonical.get(key);
            if (builtInHit != null) {
                return new TranslationResult(builtInHit, key.length() >= SUBTITLE_KEY_LEN_THRESHOLD);
            }
        }

        // 双向前缀匹配：支持 Compose 传入 200–1200 字符完整技能/命令描述（即使尾部含反引号或文件名），
        // 也支持任意屏宽截断的 "..." 短句。
        String prefixHit = matchBidirectionalPrefix(text);
        if (prefixHit != null) {
            return new TranslationResult(prefixHit, true);
        }

        if (safeShort) {
            String normalized = SafetyFilter.normalize(text);
            for (TemplateRule rule : userTemplates) {
                String hit = rule.apply(normalized);
                if (hit != null && !hit.isEmpty()) {
                    return new TranslationResult(hit, false);
                }
            }
            for (TemplateRule rule : builtInTemplates) {
                String hit = rule.apply(normalized);
                if (hit != null && !hit.isEmpty()) {
                    return new TranslationResult(hit, false);
                }
            }
        }
        return null;
    }

    private String matchBidirectionalPrefix(String rawText) {
        if (rawText.length() > MAX_DESCRIPTION_SCAN_LEN) {
            return null;
        }
        String trimmedRaw = rawText.trim();
        if (trimmedRaw.isEmpty()) {
            return null;
        }
        String head = trimmedRaw.length() > MAX_PREFIX_HEAD_LEN
                ? trimmedRaw.substring(0, MAX_PREFIX_HEAD_LEN)
                : trimmedRaw;
        String headNorm = SafetyFilter.normalize(head);
        if (headNorm.isEmpty()
                || SafetyFilter.containsCjk(headNorm)
                || SafetyFilter.isSlashCommandToken(headNorm)) {
            return null;
        }
        boolean truncated = headNorm.endsWith("...");
        String headKey = SafetyFilter.canonicalKey(
                truncated ? headNorm.substring(0, headNorm.length() - 3) : headNorm);
        if (headKey.isEmpty()) {
            return null;
        }

        // 方向 1：输入长文本（或完整说明）以词库键名开头，选取最长键名（最精准）。
        String userStartsWith = findLongestContainedPrefix(userPrefixEntries, headKey);
        if (userStartsWith != null) {
            return userStartsWith;
        }
        String builtInStartsWith = findLongestContainedPrefix(builtInPrefixEntries, headKey);
        if (builtInStartsWith != null) {
            return builtInStartsWith;
        }

        // 方向 2：输入文本以 "..." 截断结尾且去尾 >= 14 字符，词库完整键名以输入前缀开头（选取最短键名）。
        if (truncated && headKey.length() >= MIN_TRUNCATED_PREFIX_LEN) {
            String userTruncHit = findShortestStartingWith(userPrefixEntries, headKey);
            if (userTruncHit != null) {
                return userTruncHit;
            }
            return findShortestStartingWith(builtInPrefixEntries, headKey);
        }
        return null;
    }

    private String findLongestContainedPrefix(List<Map.Entry<String, String>> entries, String headKey) {
        String bestValue = null;
        int bestKeyLen = -1;
        for (Map.Entry<String, String> entry : entries) {
            String candidateKey = entry.getKey();
            if (headKey.startsWith(candidateKey) && candidateKey.length() > bestKeyLen) {
                bestValue = entry.getValue();
                bestKeyLen = candidateKey.length();
            }
        }
        return bestValue;
    }

    private String findShortestStartingWith(List<Map.Entry<String, String>> entries, String prefixKey) {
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
     * 对于 Compose 传入的单行超长未收录英文说明（>120 字符），安全截取前 64 字符并追加 "..." 收录，
     * 便于后续通过 2 步剪贴板 AI 翻译补齐词库。
     */
    public String extractCompactEllipsizedCandidate(String rawText) {
        if (rawText == null || rawText.indexOf('\n') >= 0) {
            return null;
        }
        String norm = SafetyFilter.normalize(rawText);
        if (norm.length() <= SafetyFilter.MAX_COLLECTION_LENGTH
                || norm.length() > MAX_DESCRIPTION_SCAN_LEN
                || SafetyFilter.containsCjk(norm)
                || SafetyFilter.isSlashCommandToken(norm)) {
            return null;
        }
        String headCheck = norm.substring(0, Math.min(80, norm.length()));
        if (SafetyFilter.hasStructuralCodeMarkers(headCheck)) {
            return null;
        }
        if (translate(rawText, false, false) != null) {
            return null;
        }
        String snippet = norm.substring(0, Math.min(COMPACT_COLLECT_HEAD_LEN, norm.length())).trim();
        while (!snippet.isEmpty()) {
            char last = snippet.charAt(snippet.length() - 1);
            if (last == ' ' || last == ',' || last == ':' || last == '-' || last == ';') {
                snippet = snippet.substring(0, snippet.length() - 1).trim();
            } else {
                break;
            }
        }
        if (snippet.length() < MIN_TRUNCATED_PREFIX_LEN) {
            return null;
        }
        String compact = snippet + "...";
        return SafetyFilter.isCandidateForCollection(compact, false, false) ? compact : null;
    }

    /**
     * 提取文本中未命中词库（含双向前缀匹配）且符合短 UI/说明特征的候选英文词条，用于漏词采集模式。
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
