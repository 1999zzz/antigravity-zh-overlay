package io.antigravity.zhoverlay.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 受控正则模板规则，用于匹配包含动态参数的 UI 文本（例如数字计数、主机名、账号名等）。
 */
public final class TemplateRule {
    private final String patternText;
    private final String replacement;
    private final Pattern compiled;

    public TemplateRule(String patternText, String replacement) {
        if (patternText == null || patternText.trim().isEmpty()) {
            throw new IllegalArgumentException("模板正则不能为空");
        }
        if (replacement == null) {
            throw new IllegalArgumentException("模板替换文本不能为 null");
        }
        this.patternText = patternText;
        this.replacement = replacement;
        try {
            this.compiled = Pattern.compile(patternText, Pattern.CASE_INSENSITIVE);
        } catch (PatternSyntaxException e) {
            throw new IllegalArgumentException("无效的模板正则: " + patternText, e);
        }
    }

    public String getPattern() {
        return patternText;
    }

    public String getReplacement() {
        return replacement;
    }

    /**
     * 对已归一化的单行文本执行整行匹配与替换。未命中或替换异常时返回 null。
     */
    public String apply(String normalizedText) {
        if (normalizedText == null || normalizedText.isEmpty()) {
            return null;
        }
        Matcher matcher = compiled.matcher(normalizedText);
        if (!matcher.matches()) {
            return null;
        }
        try {
            return matcher.replaceFirst(replacement);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
