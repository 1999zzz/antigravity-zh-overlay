package io.antigravity.zhoverlay.android;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.antigravity.zhoverlay.core.DictionaryEngine;
import io.antigravity.zhoverlay.core.GlossaryData;
import io.antigravity.zhoverlay.core.GlossaryJsonCodec;
import io.antigravity.zhoverlay.core.SafetyFilter;
import io.antigravity.zhoverlay.core.TemplateRule;
import io.antigravity.zhoverlay.core.UnmatchedCollector;

/**
 * 离线词库与漏词数据的本地持久化仓库（单例）。
 */
public final class GlossaryStore {
    private static final String ASSET_GLOSSARY = "antigravity_glossary_zh_cn.json";
    private static final String FILE_USER_GLOSSARY = "user_glossary.json";
    private static final String FILE_UNMATCHED = "unmatched_store.json";

    private static volatile GlossaryStore instance;

    private final Context appContext;
    private final UnmatchedCollector collector = new UnmatchedCollector();

    private GlossaryData builtInData;
    private GlossaryData userData;
    private volatile DictionaryEngine engine;

    public static GlossaryStore getInstance(Context context) {
        if (instance == null) {
            synchronized (GlossaryStore.class) {
                if (instance == null) {
                    instance = new GlossaryStore(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private GlossaryStore(Context appContext) {
        this.appContext = appContext;
        reloadAll();
    }

    public synchronized void reloadAll() {
        this.builtInData = loadBuiltIn();
        this.userData = loadUserGlossary();
        loadUnmatched();
        rebuildEngine();
    }

    private void rebuildEngine() {
        this.engine = new DictionaryEngine(builtInData, userData);
    }

    public DictionaryEngine getEngine() {
        return engine;
    }

    public UnmatchedCollector getCollector() {
        return collector;
    }

    public synchronized void upsertUserEntry(String rawEn, String rawZh) {
        String en = SafetyFilter.normalize(rawEn);
        String zh = rawZh == null ? "" : rawZh.trim();
        if (en.isEmpty() || zh.isEmpty()) {
            return;
        }
        LinkedHashMap<String, String> exact = new LinkedHashMap<>(userData.getExact());
        String canonical = SafetyFilter.canonicalKey(en);
        String existingKey = findCanonicalKey(exact, canonical);
        if (existingKey != null && !existingKey.equals(en)) {
            exact.remove(existingKey);
        }
        exact.put(en, zh);
        userData = new GlossaryData(1, OverlayPrefs.TARGET_PACKAGE, exact, userData.getTemplates());
        saveUserGlossary();
        collector.remove(en);
        saveCollector();
        rebuildEngine();
        AntigravityOverlayService.notifyConfigChanged();
    }

    public synchronized boolean removeUserEntry(String rawEn) {
        String canonical = SafetyFilter.canonicalKey(rawEn);
        LinkedHashMap<String, String> exact = new LinkedHashMap<>(userData.getExact());
        String existingKey = findCanonicalKey(exact, canonical);
        if (existingKey == null) {
            return false;
        }
        exact.remove(existingKey);
        userData = new GlossaryData(1, OverlayPrefs.TARGET_PACKAGE, exact, userData.getTemplates());
        saveUserGlossary();
        rebuildEngine();
        AntigravityOverlayService.notifyConfigChanged();
        return true;
    }

    public synchronized void resetUserGlossary() {
        userData = new GlossaryData(1, OverlayPrefs.TARGET_PACKAGE, new LinkedHashMap<>(), new ArrayList<>());
        saveUserGlossary();
        rebuildEngine();
        AntigravityOverlayService.notifyConfigChanged();
    }

    /**
     * 导入外部 JSON 词库。merge=true 时合并并覆盖同名键；merge=false 时替换用户自定义词库。
     * 返回实际导入的精确词条数量。
     */
    public synchronized int importGlossaryJson(String json, boolean merge) {
        GlossaryData imported = GlossaryJsonCodec.parseGlossary(json);
        LinkedHashMap<String, String> exact = new LinkedHashMap<>();
        List<TemplateRule> templates = new ArrayList<>();
        if (merge) {
            exact.putAll(userData.getExact());
            templates.addAll(userData.getTemplates());
        }
        int importedCount = 0;
        for (Map.Entry<String, String> entry : imported.getExact().entrySet()) {
            String en = SafetyFilter.normalize(entry.getKey());
            String zh = entry.getValue().trim();
            if (!en.isEmpty() && !zh.isEmpty()) {
                String existing = findCanonicalKey(exact, SafetyFilter.canonicalKey(en));
                if (existing != null && !existing.equals(en)) {
                    exact.remove(existing);
                }
                exact.put(en, zh);
                collector.remove(en);
                importedCount++;
            }
        }
        for (TemplateRule rule : imported.getTemplates()) {
            boolean duplicate = false;
            for (TemplateRule existing : templates) {
                if (existing.getPattern().equals(rule.getPattern())) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                templates.add(rule);
            }
        }
        userData = new GlossaryData(1, OverlayPrefs.TARGET_PACKAGE, exact, templates);
        saveUserGlossary();
        saveCollector();
        rebuildEngine();
        AntigravityOverlayService.notifyConfigChanged();
        return importedCount;
    }

    public synchronized String exportMergedGlossaryJson() {
        LinkedHashMap<String, String> mergedExact = engine.getMergedDisplayEntries();
        List<TemplateRule> mergedTemplates = new ArrayList<>();
        mergedTemplates.addAll(userData.getTemplates());
        for (TemplateRule rule : builtInData.getTemplates()) {
            boolean duplicate = false;
            for (TemplateRule existing : mergedTemplates) {
                if (existing.getPattern().equals(rule.getPattern())) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                mergedTemplates.add(rule);
            }
        }
        return GlossaryJsonCodec.serializeGlossary(
                new GlossaryData(1, OverlayPrefs.TARGET_PACKAGE, mergedExact, mergedTemplates));
    }

    public synchronized String exportUnmatchedTemplateJson() {
        return collector.exportTemplateJson();
    }

    public synchronized void saveCollector() {
        File target = new File(appContext.getFilesDir(), FILE_UNMATCHED);
        writeStringAtomic(target, collector.toJson());
    }

    private String findCanonicalKey(Map<String, String> map, String canonical) {
        for (String key : map.keySet()) {
            if (SafetyFilter.canonicalKey(key).equals(canonical)) {
                return key;
            }
        }
        return null;
    }

    private GlossaryData loadBuiltIn() {
        try (InputStream is = appContext.getAssets().open(ASSET_GLOSSARY)) {
            String json = readStream(is);
            return GlossaryJsonCodec.parseGlossary(json);
        } catch (IOException | RuntimeException e) {
            return new GlossaryData(1, OverlayPrefs.TARGET_PACKAGE, new LinkedHashMap<>(), new ArrayList<>());
        }
    }

    private GlossaryData loadUserGlossary() {
        File file = new File(appContext.getFilesDir(), FILE_USER_GLOSSARY);
        if (!file.exists()) {
            return new GlossaryData(1, OverlayPrefs.TARGET_PACKAGE, new LinkedHashMap<>(), new ArrayList<>());
        }
        try (FileInputStream fis = new FileInputStream(file)) {
            return GlossaryJsonCodec.parseGlossary(readStream(fis));
        } catch (IOException | RuntimeException e) {
            return new GlossaryData(1, OverlayPrefs.TARGET_PACKAGE, new LinkedHashMap<>(), new ArrayList<>());
        }
    }

    private void saveUserGlossary() {
        File target = new File(appContext.getFilesDir(), FILE_USER_GLOSSARY);
        writeStringAtomic(target, GlossaryJsonCodec.serializeGlossary(userData));
    }

    private void loadUnmatched() {
        File file = new File(appContext.getFilesDir(), FILE_UNMATCHED);
        if (!file.exists()) {
            return;
        }
        try (FileInputStream fis = new FileInputStream(file)) {
            collector.loadFromJson(readStream(fis));
        } catch (IOException | RuntimeException ignored) {
            // 损坏的采集缓存直接跳过，不影响主词库运行。
        }
    }

    private void writeStringAtomic(File target, String content) {
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(temp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (IOException ignored) {
            return;
        }
        if (!temp.renameTo(target)) {
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } catch (IOException ignored) {
                // 忽略磁盘写入异常，避免崩溃。
            }
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
        }
    }

    public static String readStream(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int len;
        while ((len = is.read(buffer)) != -1) {
            bos.write(buffer, 0, len);
        }
        return bos.toString(StandardCharsets.UTF_8.name());
    }
}
