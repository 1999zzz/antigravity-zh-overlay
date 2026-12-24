package io.antigravity.zhoverlay.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 零外部依赖的轻量 JSON 编解码器（纯 Java 实现，无 org.json / android 依赖）。
 * 支持完整格式词库、扁平 KV 词典导入、Markdown 回复 JSON 自动提取、AI 翻译提示词生成与漏词采集清单。
 */
public final class GlossaryJsonCodec {
    private static final Pattern CODE_FENCE_PATTERN = Pattern.compile(
            "```(?:json|JSON)?\\s*\\r?\\n?([\\s\\S]*?)```");

    private GlossaryJsonCodec() {
    }

    /**
     * 从可能包含 Markdown 围栏或解释文字的剪贴板文本中提取最外层合法 JSON 对象。
     */
    public static String extractJsonObject(String rawText) {
        if (rawText == null || rawText.trim().isEmpty()) {
            throw new IllegalArgumentException("剪贴板内容为空");
        }
        String trimmed = rawText.trim();
        if (!trimmed.isEmpty() && trimmed.charAt(0) == '\uFEFF') {
            trimmed = trimmed.substring(1).trim();
        }

        Matcher matcher = CODE_FENCE_PATTERN.matcher(trimmed);
        while (matcher.find()) {
            String block = matcher.group(1);
            String candidate = findOutermostObject(block);
            if (candidate != null) {
                return candidate;
            }
        }

        String fallback = findOutermostObject(trimmed);
        if (fallback != null) {
            return fallback;
        }
        throw new IllegalArgumentException("剪贴板中未找到合法的 JSON 对象");
    }

    private static String findOutermostObject(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        int start = -1;
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                if (start >= 0) {
                    inString = true;
                }
            } else if (c == '{') {
                if (start < 0) {
                    start = i;
                }
                depth++;
            } else if (c == '}' && start >= 0) {
                depth--;
                if (depth == 0) {
                    return text.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    /**
     * 直接从 AI 回复剪贴板文本中自动提取并解析词库 JSON。
     */
    public static GlossaryData parseGlossaryFromClipboard(String rawClipboardText) {
        String extracted = extractJsonObject(rawClipboardText);
        return parseGlossary(extracted);
    }

    /**
     * 生成交给 AI 批量翻译漏词的结构化简体中文提示词。
     */
    public static String buildAiTranslationPrompt(List<String> unmatchedTerms) {
        StringBuilder sb = new StringBuilder();
        sb.append("请帮我将以下 Google Antigravity 安卓手机端未翻译的界面英文词条/描述批量翻译为简洁、自然的简体中文，");
        sb.append("用于离线无障碍词库导入。\n\n");
        sb.append("严格要求：\n");
        sb.append("1. 自动过滤并忽略非界面噪声（例如聊天短句、项目/仓库名、用户名、主机名、代码标识符、/slash 命令名），不要把它们放进输出。\n");
        sb.append("2. 输出 JSON 的每一个英文键名必须与下面列表中的原文 100% 一致（包括末尾的 ... 截断符号与大小写），切勿改写或补全键名。\n");
        sb.append("3. 译文须简短凝练，适合手机按钮、菜单与技能副标题展示。\n");
        sb.append("4. 只输出一个 JSON 代码块，格式严格为：{\"exact\": {\"English\": \"简体中文\"}}，不要附加其他解释。\n\n");
        sb.append("待翻译清单：\n");
        if (unmatchedTerms != null) {
            for (int i = 0; i < unmatchedTerms.size(); i++) {
                sb.append(i + 1).append(". ").append(unmatchedTerms.get(i)).append('\n');
            }
        }
        return sb.toString();
    }

    public static GlossaryData parseGlossary(String json) {
        Object root = new Parser(json).parseRoot();
        if (!(root instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("词库 JSON 根节点必须是对象");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) root;

        boolean hasSchemaFormat = map.containsKey("exact") || map.containsKey("templates");
        if (!hasSchemaFormat) {
            // 兼容扁平 {"English": "中文"} 导入格式。
            LinkedHashMap<String, String> flatExact = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                if (entry.getValue() instanceof String) {
                    flatExact.put(entry.getKey(), (String) entry.getValue());
                }
            }
            return new GlossaryData(1, "com.google.android.apps.antigravity", flatExact, new ArrayList<>());
        }

        int schemaVersion = 1;
        Object verObj = map.get("schemaVersion");
        if (verObj instanceof Number) {
            schemaVersion = ((Number) verObj).intValue();
        }
        String targetPackage = map.get("targetPackage") instanceof String
                ? (String) map.get("targetPackage")
                : "com.google.android.apps.antigravity";

        LinkedHashMap<String, String> exact = new LinkedHashMap<>();
        Object exactObj = map.get("exact");
        if (exactObj instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) exactObj).entrySet()) {
                if (entry.getKey() instanceof String && entry.getValue() instanceof String) {
                    exact.put((String) entry.getKey(), (String) entry.getValue());
                }
            }
        }

        List<TemplateRule> templates = new ArrayList<>();
        Object tplObj = map.get("templates");
        if (tplObj instanceof List<?>) {
            for (Object item : (List<?>) tplObj) {
                if (item instanceof Map<?, ?>) {
                    Map<?, ?> ruleMap = (Map<?, ?>) item;
                    Object pattern = ruleMap.get("pattern");
                    Object replacement = ruleMap.get("replacement");
                    if (pattern instanceof String && replacement instanceof String) {
                        try {
                            templates.add(new TemplateRule((String) pattern, (String) replacement));
                        } catch (IllegalArgumentException ignored) {
                            // 跳过个别无效正则规则，避免单条错误破坏整份词库加载。
                        }
                    }
                }
            }
        }

        return new GlossaryData(schemaVersion, targetPackage, exact, templates);
    }

    public static String serializeGlossary(GlossaryData data) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"schemaVersion\": ").append(data.getSchemaVersion()).append(",\n");
        sb.append("  \"targetPackage\": ");
        appendJsonString(sb, data.getTargetPackage());
        sb.append(",\n");
        sb.append("  \"exact\": ");
        appendExactMap(sb, data.getExact(), "  ");
        sb.append(",\n");
        sb.append("  \"templates\": [");
        List<TemplateRule> rules = data.getTemplates();
        if (!rules.isEmpty()) {
            sb.append('\n');
            for (int i = 0; i < rules.size(); i++) {
                TemplateRule rule = rules.get(i);
                sb.append("    {\n");
                sb.append("      \"pattern\": ");
                appendJsonString(sb, rule.getPattern());
                sb.append(",\n");
                sb.append("      \"replacement\": ");
                appendJsonString(sb, rule.getReplacement());
                sb.append('\n');
                sb.append("    }");
                if (i < rules.size() - 1) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append("  ");
        }
        sb.append("]\n");
        sb.append("}\n");
        return sb.toString();
    }

    public static String serializeExactTemplate(Map<String, String> exactEntries) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"schemaVersion\": 1,\n");
        sb.append("  \"targetPackage\": \"com.google.android.apps.antigravity\",\n");
        sb.append("  \"exact\": ");
        appendExactMap(sb, exactEntries, "  ");
        sb.append('\n');
        sb.append("}\n");
        return sb.toString();
    }

    public static String serializeUnmatched(List<String> candidates, List<String> ignored) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"candidates\": ");
        appendStringArray(sb, candidates);
        sb.append(",\n");
        sb.append("  \"ignored\": ");
        appendStringArray(sb, ignored);
        sb.append('\n');
        sb.append("}\n");
        return sb.toString();
    }

    public static Map<String, List<String>> parseUnmatched(String json) {
        Object root = new Parser(json).parseRoot();
        Map<String, List<String>> result = new LinkedHashMap<>();
        List<String> candidates = new ArrayList<>();
        List<String> ignored = new ArrayList<>();
        if (root instanceof Map<?, ?>) {
            Map<?, ?> map = (Map<?, ?>) root;
            readStringList(map.get("candidates"), candidates);
            readStringList(map.get("ignored"), ignored);
        }
        result.put("candidates", candidates);
        result.put("ignored", ignored);
        return result;
    }

    private static void readStringList(Object obj, List<String> out) {
        if (obj instanceof List<?>) {
            for (Object item : (List<?>) obj) {
                if (item instanceof String) {
                    String s = ((String) item).trim();
                    if (!s.isEmpty()) {
                        out.add(s);
                    }
                }
            }
        }
    }

    private static void appendStringArray(StringBuilder sb, List<String> items) {
        sb.append('[');
        if (items != null && !items.isEmpty()) {
            sb.append('\n');
            for (int i = 0; i < items.size(); i++) {
                sb.append("    ");
                appendJsonString(sb, items.get(i));
                if (i < items.size() - 1) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append("  ");
        }
        sb.append(']');
    }

    private static void appendExactMap(StringBuilder sb, Map<String, String> exact, String indent) {
        sb.append('{');
        if (exact != null && !exact.isEmpty()) {
            sb.append('\n');
            int index = 0;
            int size = exact.size();
            for (Map.Entry<String, String> entry : exact.entrySet()) {
                sb.append(indent).append("  ");
                appendJsonString(sb, entry.getKey());
                sb.append(": ");
                appendJsonString(sb, entry.getValue());
                if (index < size - 1) {
                    sb.append(',');
                }
                sb.append('\n');
                index++;
            }
            sb.append(indent);
        }
        sb.append('}');
    }

    public static void appendJsonString(StringBuilder sb, String value) {
        sb.append('"');
        if (value != null) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '"':
                        sb.append("\\\"");
                        break;
                    case '\\':
                        sb.append("\\\\");
                        break;
                    case '\b':
                        sb.append("\\b");
                        break;
                    case '\f':
                        sb.append("\\f");
                        break;
                    case '\n':
                        sb.append("\\n");
                        break;
                    case '\r':
                        sb.append("\\r");
                        break;
                    case '\t':
                        sb.append("\\t");
                        break;
                    default:
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                        break;
                }
            }
        }
        sb.append('"');
    }

    private static final class Parser {
        private final String input;
        private int pos;

        Parser(String input) {
            if (input == null) {
                throw new IllegalArgumentException("JSON 输入不能为 null");
            }
            this.input = (!input.isEmpty() && input.charAt(0) == '\uFEFF')
                    ? input.substring(1)
                    : input;
        }

        Object parseRoot() {
            skipWhitespace();
            Object value = parseValue();
            skipWhitespace();
            if (pos != input.length()) {
                throw error("JSON 末尾存在多余字符");
            }
            return value;
        }

        private Object parseValue() {
            skipWhitespace();
            if (pos >= input.length()) {
                throw error("意外的 JSON 结束");
            }
            char c = input.charAt(pos);
            switch (c) {
                case '{':
                    return parseObject();
                case '[':
                    return parseArray();
                case '"':
                    return parseString();
                case 't':
                    expectLiteral("true");
                    return Boolean.TRUE;
                case 'f':
                    expectLiteral("false");
                    return Boolean.FALSE;
                case 'n':
                    expectLiteral("null");
                    return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return parseNumber();
                    }
                    throw error("无法识别的字符: " + c);
            }
        }

        private Map<String, Object> parseObject() {
            pos++; // '{'
            LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (!peek('"')) {
                    throw error("对象键名必须是字符串");
                }
                String key = parseString();
                skipWhitespace();
                expect(':');
                Object val = parseValue();
                map.put(key, val);
                skipWhitespace();
                if (peek('}')) {
                    pos++;
                    return map;
                }
                expect(',');
            }
        }

        private List<Object> parseArray() {
            pos++; // '['
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWhitespace();
                if (peek(']')) {
                    pos++;
                    return list;
                }
                expect(',');
            }
        }

        private String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < input.length()) {
                char c = input.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= input.length()) {
                        throw error("不完整的转义序列");
                    }
                    char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"':
                            sb.append('"');
                            break;
                        case '\\':
                            sb.append('\\');
                            break;
                        case '/':
                            sb.append('/');
                            break;
                        case 'b':
                            sb.append('\b');
                            break;
                        case 'f':
                            sb.append('\f');
                            break;
                        case 'n':
                            sb.append('\n');
                            break;
                        case 'r':
                            sb.append('\r');
                            break;
                        case 't':
                            sb.append('\t');
                            break;
                        case 'u':
                            if (pos + 4 > input.length()) {
                                throw error("不完整的 Unicode 转义");
                            }
                            String hex = input.substring(pos, pos + 4);
                            pos += 4;
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException e) {
                                throw error("无效的 Unicode 转义: \\u" + hex);
                            }
                            break;
                        default:
                            throw error("不支持的转义字符: \\" + esc);
                    }
                } else if (c < 0x20) {
                    throw error("字符串中包含未转义控制字符");
                } else {
                    sb.append(c);
                }
            }
            throw error("字符串缺少结束引号");
        }

        private Number parseNumber() {
            int start = pos;
            if (peek('-')) {
                pos++;
            }
            if (pos >= input.length()) {
                throw error("无效数字");
            }
            if (peek('0')) {
                pos++;
            } else if (isDigit(input.charAt(pos))) {
                while (pos < input.length() && isDigit(input.charAt(pos))) {
                    pos++;
                }
            } else {
                throw error("无效数字");
            }
            boolean isFloat = false;
            if (peek('.')) {
                isFloat = true;
                pos++;
                if (pos >= input.length() || !isDigit(input.charAt(pos))) {
                    throw error("小数点后缺少数字");
                }
                while (pos < input.length() && isDigit(input.charAt(pos))) {
                    pos++;
                }
            }
            if (peek('e') || peek('E')) {
                isFloat = true;
                pos++;
                if (peek('+') || peek('-')) {
                    pos++;
                }
                if (pos >= input.length() || !isDigit(input.charAt(pos))) {
                    throw error("指数缺少数字");
                }
                while (pos < input.length() && isDigit(input.charAt(pos))) {
                    pos++;
                }
            }
            String token = input.substring(start, pos);
            try {
                if (isFloat) {
                    return Double.parseDouble(token);
                }
                return Long.parseLong(token);
            } catch (NumberFormatException e) {
                return Double.parseDouble(token);
            }
        }

        private void expectLiteral(String literal) {
            if (!input.startsWith(literal, pos)) {
                throw error("期望字面量: " + literal);
            }
            pos += literal.length();
        }

        private void expect(char expected) {
            if (pos >= input.length() || input.charAt(pos) != expected) {
                throw error("期望字符 '" + expected + "'");
            }
            pos++;
        }

        private boolean peek(char c) {
            return pos < input.length() && input.charAt(pos) == c;
        }

        private void skipWhitespace() {
            while (pos < input.length()) {
                char c = input.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        private IllegalArgumentException error(String msg) {
            return new IllegalArgumentException(msg + " (位置 " + pos + ")");
        }
    }
}
