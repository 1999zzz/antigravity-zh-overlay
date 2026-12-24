package io.antigravity.zhoverlay.core;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 文本归一化与安全护栏，确保只翻译安全的 UI 文本与描述，严防误翻命令名、代码、路径、聊天正文与输入内容。
 */
public final class SafetyFilter {
    public static final int MAX_TRANSLATION_LENGTH = 160;
    public static final int MAX_COLLECTION_LENGTH = 120;
    public static final int MIN_COLLECTION_LENGTH = 2;

    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t\\f\\r]+");
    private static final Pattern ASCII_LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern SLASH_COMMAND = Pattern.compile("^/[A-Za-z0-9][A-Za-z0-9._-]{0,48}$");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern WINDOWS_PATH = Pattern.compile("(?:^|\\s)[A-Za-z]:\\\\");
    private static final Pattern HEX_HASH = Pattern.compile("^[0-9a-fA-F]{7,40}$");
    private static final Pattern SNAKE_CASE = Pattern.compile("\\b[a-z][a-z0-9]*_[a-z0-9_]+\\b");
    private static final Pattern FUNC_CALL = Pattern.compile("\\b[A-Za-z_$][A-Za-z0-9_$]*\\([^)\\n]{0,60}\\)");
    private static final Pattern REPO_SLUG = Pattern.compile("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$");
    private static final Pattern FILE_NAME = Pattern.compile(
            "^[A-Za-z0-9._-]+\\.(?:java|kt|kts|py|js|mjs|ts|tsx|jsx|json|xml|md|txt|sh|ps1|yaml|yml|toml|gradle|apk|aab|png|jpg|jpeg|webp|svg|pdf|zip|gz|css|scss|html|go|rs|c|cpp|h|hpp|sql)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PURE_TIMESTAMP_OR_UNIT = Pattern.compile(
            "^(?:\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*(?:AM|PM))?|\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|\\d+(?:\\.\\d+)?\\s*(?:ms|s|m|h|d|w|y|B|KB|MB|GB|KiB|MiB|GiB|px|dp|sp|%)|v\\d+(?:\\.\\d+)+)$",
            Pattern.CASE_INSENSITIVE);

    private SafetyFilter() {
    }

    /**
     * 归一化空白符、不间断空格、省略号与项目符号，便于精准查词。
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw
                .replace('\u00A0', ' ')
                .replace("\u200B", "")
                .replace("\u2026", "...")
                .replace('\u2022', '\u00B7');
        return MULTI_SPACE.matcher(s).replaceAll(" ").trim();
    }

    /**
     * 生成大小写无关的词典查找键。
     */
    public static String canonicalKey(String raw) {
        return normalize(raw).toLowerCase(Locale.ROOT);
    }

    /**
     * 检查是否为斜杠命令标识本身（例如 /goal、/plan、/add-billing）。
     */
    public static boolean isSlashCommandToken(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return SLASH_COMMAND.matcher(normalize(text)).matches();
    }

    /**
     * 检查是否已包含中日韩文字，避免对已是中文或混排译文重复处理。
     */
    public static boolean containsCjk(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= '\u4E00' && c <= '\u9FFF')
                    || (c >= '\u3400' && c <= '\u4DBF')
                    || (c >= '\u3040' && c <= '\u30FF')
                    || (c >= '\uAC00' && c <= '\uD7AF')) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检测多行文本是否包含明显的代码块结构标记。
     */
    public static boolean hasStructuralCodeMarkers(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return text.indexOf('{') >= 0
                || text.indexOf('}') >= 0
                || text.indexOf(';') >= 0
                || text.indexOf('`') >= 0
                || text.contains("=>")
                || text.contains("::")
                || text.contains("</")
                || text.contains("/*")
                || text.contains("*/")
                || text.contains("@@ ")
                || text.contains("diff --git")
                || text.contains("+++ ")
                || text.contains("--- ");
    }

    /**
     * 检测单行文本是否疑似代码片段、文件路径、URL、邮箱或 Git 哈希。
     */
    public static boolean isLikelyCodeOrPath(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        if (hasStructuralCodeMarkers(text)) {
            return true;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("http://")
                || lower.contains("https://")
                || lower.contains("localhost:")
                || lower.contains("//")
                || lower.contains("/home/")
                || lower.contains("/usr/")
                || lower.contains("/opt/")
                || lower.contains("/etc/")
                || lower.contains("/var/")
                || lower.contains("/data/")) {
            return true;
        }
        if (WINDOWS_PATH.matcher(text).find()) {
            return true;
        }
        if (EMAIL.matcher(text).find()) {
            return true;
        }
        if (HEX_HASH.matcher(text).matches()) {
            return true;
        }
        if (SNAKE_CASE.matcher(text).find()) {
            return true;
        }
        if (FUNC_CALL.matcher(text).find()) {
            return true;
        }
        return false;
    }

    /**
     * 判断文本是否允许进入词典匹配与翻译渲染。
     */
    public static boolean isSafeForTranslation(String text, boolean isEditable, boolean isHint) {
        if (text == null) {
            return false;
        }
        if (isEditable && !isHint) {
            return false;
        }
        String normalized = normalize(text);
        if (normalized.isEmpty() || normalized.length() > MAX_TRANSLATION_LENGTH) {
            return false;
        }
        if (containsCjk(normalized)) {
            return false;
        }
        if (isSlashCommandToken(normalized)) {
            return false;
        }
        return !isLikelyCodeOrPath(normalized);
    }

    /**
     * 判断未命中词库的文本是否适合作为漏词采集候选（上限 120 字符，支持捕获命令/技能说明）。
     */
    public static boolean isCandidateForCollection(String text, boolean isEditable, boolean isHint) {
        if (!isSafeForTranslation(text, isEditable, isHint)) {
            return false;
        }
        String normalized = normalize(text);
        if (normalized.length() < MIN_COLLECTION_LENGTH
                || normalized.length() > MAX_COLLECTION_LENGTH) {
            return false;
        }
        if (!ASCII_LETTER.matcher(normalized).find()) {
            return false;
        }
        if (isSlashCommandToken(normalized)) {
            return false;
        }
        if (REPO_SLUG.matcher(normalized).matches()) {
            return false;
        }
        if (FILE_NAME.matcher(normalized).matches()) {
            return false;
        }
        if (PURE_TIMESTAMP_OR_UNIT.matcher(normalized).matches()) {
            return false;
        }
        return true;
    }
}
