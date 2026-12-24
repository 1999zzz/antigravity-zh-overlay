package io.antigravity.zhoverlay.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 线程安全的漏词采集器，带容量上限、忽略列表与待填 JSON 导出能力。
 */
public final class UnmatchedCollector {
    public static final int DEFAULT_MAX_SIZE = 500;

    private final int maxSize;
    private final LinkedHashMap<String, String> candidates = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> ignored = new LinkedHashMap<>();

    public UnmatchedCollector() {
        this(DEFAULT_MAX_SIZE);
    }

    public UnmatchedCollector(int maxSize) {
        this.maxSize = maxSize > 0 ? maxSize : DEFAULT_MAX_SIZE;
    }

    /**
     * 记录一条候选漏词；若已在候选集或忽略集、或已达上限则返回 false。
     */
    public synchronized boolean record(String rawTerm) {
        if (!SafetyFilter.isCandidateForCollection(rawTerm, false, false)) {
            return false;
        }
        String norm = SafetyFilter.normalize(rawTerm);
        String key = SafetyFilter.canonicalKey(norm);
        if (ignored.containsKey(key) || candidates.containsKey(key)) {
            return false;
        }
        if (candidates.size() >= maxSize) {
            return false;
        }
        candidates.put(key, norm);
        return true;
    }

    public synchronized boolean ignore(String rawTerm) {
        String norm = SafetyFilter.normalize(rawTerm);
        if (norm.isEmpty()) {
            return false;
        }
        String key = SafetyFilter.canonicalKey(norm);
        candidates.remove(key);
        return ignored.put(key, norm) == null;
    }

    public synchronized boolean remove(String rawTerm) {
        String key = SafetyFilter.canonicalKey(rawTerm);
        return candidates.remove(key) != null;
    }

    public synchronized void clearCandidates() {
        candidates.clear();
    }

    public synchronized void clearAll() {
        candidates.clear();
        ignored.clear();
    }

    public synchronized List<String> getCandidates() {
        return new ArrayList<>(candidates.values());
    }

    public synchronized List<String> getIgnored() {
        return new ArrayList<>(ignored.values());
    }

    public synchronized int size() {
        return candidates.size();
    }

    public synchronized String toJson() {
        return GlossaryJsonCodec.serializeUnmatched(getCandidates(), getIgnored());
    }

    public synchronized void loadFromJson(String json) {
        Map<String, List<String>> data = GlossaryJsonCodec.parseUnmatched(json);
        candidates.clear();
        ignored.clear();
        List<String> ig = data.get("ignored");
        if (ig != null) {
            for (String s : ig) {
                String norm = SafetyFilter.normalize(s);
                if (!norm.isEmpty()) {
                    ignored.put(SafetyFilter.canonicalKey(norm), norm);
                }
            }
        }
        List<String> cand = data.get("candidates");
        if (cand != null) {
            for (String s : cand) {
                record(s);
            }
        }
    }

    public synchronized String exportTemplateJson() {
        LinkedHashMap<String, String> emptyMap = new LinkedHashMap<>();
        for (String term : candidates.values()) {
            emptyMap.put(term, "");
        }
        return GlossaryJsonCodec.serializeExactTemplate(emptyMap);
    }

    public synchronized String buildAiPrompt() {
        return GlossaryJsonCodec.buildAiTranslationPrompt(getCandidates());
    }
}
