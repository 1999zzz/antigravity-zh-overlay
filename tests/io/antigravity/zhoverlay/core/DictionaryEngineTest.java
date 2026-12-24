package io.antigravity.zhoverlay.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 纯 JVM 核心词库引擎、安全护栏、前缀截断匹配、漏词采集与剪贴板 AI JSON 提取单元测试。
 */
public final class DictionaryEngineTest {
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        String assetPath = args.length > 0
                ? args[0]
                : "app/src/main/assets/antigravity_glossary_zh_cn.json";
        String builtInJson = new String(Files.readAllBytes(Path.of(assetPath)), StandardCharsets.UTF_8);

        GlossaryData builtIn = GlossaryJsonCodec.parseGlossary(builtInJson);
        testBuiltInVolume(builtIn);

        LinkedHashMap<String, String> overrides = new LinkedHashMap<>();
        overrides.put("Review Changes", "查看改动");
        overrides.put("Custom Button", "自定义按钮");
        GlossaryData userOverride = new GlossaryData(1, builtIn.getTargetPackage(), overrides, List.of());
        DictionaryEngine engine = new DictionaryEngine(builtIn, userOverride);

        testExactAndNormalization(engine);
        testScreenshotStringsAndPrefixMatch(engine);
        testTemplates(engine);
        testMultiLineCompose(engine);
        testSafetyGuardrails(engine);
        testUnmatchedCollectorAndAiPrompt(engine);
        testJsonCodecRoundTripAndClipboardExtract(builtIn);

        System.out.println("全部单元测试通过！共完成 " + passed + " 项断言。");
    }

    private static void testBuiltInVolume(GlossaryData builtIn) {
        assertTrue(builtIn.getExact().size() >= 500,
                "内置精确词条数量不足 500，当前为: " + builtIn.getExact().size());
        assertTrue(builtIn.getTemplates().size() >= 30,
                "内置正则模板数量不足 30，当前为: " + builtIn.getTemplates().size());
        assertEquals("com.google.android.apps.antigravity", builtIn.getTargetPackage(), "targetPackage");
        System.out.println("内置词库规模检查通过: exact=" + builtIn.getExact().size()
                + ", templates=" + builtIn.getTemplates().size());
    }

    private static void testExactAndNormalization(DictionaryEngine engine) {
        assertEquals("全部设备", engine.translate("All devices", false, false), "精确匹配 All devices");
        assertEquals("待你处理", engine.translate("  needs   you  ", false, false), "大小写与空白归一化");
        assertEquals("连接电脑...", engine.translate("Connect a Computer\u2026", false, false), "省略号归一化");
        assertEquals("已连接 · 直连", engine.translate("Connected \u2022 Direct", false, false), "圆点归一化");
        assertEquals("查看改动", engine.translate("Review Changes", false, false), "用户覆盖优先级高于内置");
        assertEquals("查看改动", engine.translate("review changes", false, false), "用户覆盖大小写无关");
        assertEquals("自定义按钮", engine.translate("Custom Button", false, false), "用户新增词条");
    }

    private static void testScreenshotStringsAndPrefixMatch(DictionaryEngine engine) {
        // 实机截图词条核验
        assertEquals("照片", engine.translate("Photos", false, false), "截图词条 Photos");
        assertEquals("浏览器", engine.translate("Browser", false, false), "截图词条 Browser");
        assertEquals("提及", engine.translate("Mentions", false, false), "截图词条 Mentions");
        assertEquals("操作", engine.translate("Actions", false, false), "截图词条 Actions");
        assertEquals("搜索操作", engine.translate("Search actions", true, true), "截图提示词 Search actions");
        assertEquals("引导或提问", engine.translate("Steer or ask", true, true), "截图提示词 Steer or ask");

        // 省略号截断前缀匹配核验
        assertEquals("持续执行直至达成指定目标。",
                engine.translate("Run until the specified goal is complete...", false, false),
                "截断前缀匹配 /goal");
        assertEquals("引导升级免费 Starter Tier 项目计费与配额",
                engine.translate("Guides Starter Tier project upgrades (o...", false, false),
                "截断前缀匹配 /add-billing");
        assertEquals("调动多代理协同团队自主推进大型项目。",
                engine.translate("Invoke a team of agents to autonomou...", false, false),
                "截断前缀匹配 /teamwork");
        assertEquals("复盘近期经验或纠错，沉淀为持久化规则或技能。",
                engine.translate("Reflect on recent successes or correcti...", false, false),
                "截断前缀匹配 /learn");
        // 短前缀 (<14 字符) 不应误匹配长句
        assertNull(engine.translate("Run until...", false, false), "短前缀不应误匹配");
    }

    private static void testTemplates(DictionaryEngine engine) {
        assertEquals("2 个子代理运行中", engine.translate("2 subagents running", false, false), "模板: subagents running");
        assertEquals("1 个子代理等待中", engine.translate("1 subagent waiting", false, false), "模板: subagent waiting");
        assertEquals("1 个子代理待审批", engine.translate("1 subagent needs approval", false, false), "模板: subagent approval");
        assertEquals("步骤 4/5", engine.translate("4/5 steps", false, false), "模板: steps");
        assertEquals("以 Alice 继续", engine.translate("Continue as Alice", false, false), "模板: Continue as");
        assertEquals("已运行 12s", engine.translate("Worked for 12s", false, false), "模板: Worked for");
        assertEquals("MyLaptop 插件", engine.translate("MyLaptop plugins", false, false), "模板: plugins");
        assertEquals("已更改 3 个文件", engine.translate("3 files changed", false, false), "模板: files changed");
        assertEquals("5 分钟前", engine.translate("5 min ago", false, false), "模板: min ago");
        assertEquals("第 2/4 步", engine.translate("Step 2 of 4", false, false), "模板: Step X of Y");
        assertEquals("版本 2026.12.18", engine.translate("Version 2026.12.18", false, false), "模板: Version");
        assertEquals("仅允许本次 git status", engine.translate("Allow git status once", false, false), "模板: Allow once");
    }

    private static void testMultiLineCompose(DictionaryEngine engine) {
        assertEquals(
                "已连接 · 直连\nWorkstation-Pro",
                engine.translate("Connected · Direct\nWorkstation-Pro", false, false),
                "多行合并节点仅翻匹配行并保留主机名");
        assertEquals(
                "待你处理\n2 个子代理运行中",
                engine.translate("Needs you\n2 subagents running", false, false),
                "多行合并节点逐行翻译");
        assertNull(engine.translate("public class Foo {\n  return;\n}", false, false), "多行代码块拦截");
        assertNull(engine.translate("Code\nint x = 1;", false, false), "含代码特征的多行拦截");
        assertNull(engine.translate("Line1\nLine2\nLine3\nLine4\nLine5", false, false), "超过4行拦截");
    }

    private static void testSafetyGuardrails(DictionaryEngine engine) {
        assertNull(engine.translate("Send", true, false), "编辑中输入框文本必须跳过");
        assertEquals("输入任何问题，或发起任务",
                engine.translate("Ask anything, or start a run", true, true),
                "空输入框 hintText 允许翻译");
        // 斜杠命令名本身严格跳过
        assertNull(engine.translate("/goal", false, false), "命令名 /goal 不翻译");
        assertNull(engine.translate("/plan", false, false), "命令名 /plan 不翻译");
        assertNull(engine.translate("/add-billing", false, false), "技能名 /add-billing 不翻译");
        assertNull(engine.translate("/grill-me", false, false), "命令名 /grill-me 不翻译");

        assertNull(engine.translate("if (a == b) { return; }", false, false), "代码块拦截");
        assertNull(engine.translate("const fn = () => 1", false, false), "箭头函数拦截");
        assertNull(engine.translate("foo_bar", false, false), "snake_case 拦截");
        assertNull(engine.translate("doWork()", false, false), "函数调用拦截");
        assertNull(engine.translate("/home/user/app.py", false, false), "Linux 路径拦截");
        assertNull(engine.translate("https://antigravity.google", false, false), "URL 拦截");
        assertNull(engine.translate("alice@gmail.com", false, false), "邮箱拦截");
        assertNull(engine.translate("deadbeef0123", false, false), "Git hash 拦截");
        assertNull(engine.translate("设置", false, false), "纯中文拦截");
        assertNull(engine.translate("Review 审查", false, false), "含中文混排拦截");
        String longText = "Allow ".repeat(30);
        assertNull(engine.translate(longText, false, false), "超长文本拦截");
    }

    private static void testUnmatchedCollectorAndAiPrompt(DictionaryEngine engine) {
        List<String> cands = engine.collectUnmatchedCandidates("New Feature Label", false, false);
        assertEquals(1, cands.size(), "采集未收录短英文 UI");
        assertEquals("New Feature Label", cands.get(0), "采集原文保持原貌");
        assertEquals(0, engine.collectUnmatchedCandidates("Review Changes", false, false).size(), "已收录不采集");
        assertEquals(0, engine.collectUnmatchedCandidates("Run until the specified goal is complete...", false, false).size(), "截断已命中不采集");
        assertEquals(0, engine.collectUnmatchedCandidates("/goal", false, false).size(), "命令名 /goal 不采集");
        assertEquals(0, engine.collectUnmatchedCandidates("/add-billing", false, false).size(), "技能名 /add-billing 不采集");
        assertEquals(0, engine.collectUnmatchedCandidates("owner/repo", false, false).size(), "仓库 slug 不采集");
        assertEquals(0, engine.collectUnmatchedCandidates("MainActivity.java", false, false).size(), "文件名不采集");
        assertEquals(0, engine.collectUnmatchedCandidates("12:30 PM", false, false).size(), "时间戳不采集");
        assertEquals(0, engine.collectUnmatchedCandidates("8 MiB", false, false).size(), "体积单位不采集");
        assertEquals(0, engine.collectUnmatchedCandidates("A", false, false).size(), "过短单字符不采集");

        // 80 字符左右的说明句应允许采集
        String desc80 = "Automatically inspects workspace configuration files and sets up cloud pipelines";
        assertTrue(desc80.length() > 48 && desc80.length() <= 120, "测试用例长度在 49..120 之间");
        assertEquals(1, engine.collectUnmatchedCandidates(desc80, false, false).size(), "80 字符说明句允许采集");

        UnmatchedCollector collector = new UnmatchedCollector(10);
        assertTrue(collector.record("Beta Feature"), "首次采集返回 true");
        assertTrue(!collector.record("beta feature"), "大小写无关去重");
        assertTrue(!collector.record("/plan"), "命令名拒绝采集");
        assertTrue(!collector.record("http://example.com"), "URL 拒绝采集");
        assertTrue(collector.ignore("Beta Feature"), "加入忽略集");
        assertTrue(!collector.record("Beta Feature"), "已忽略词条不重复记录");
        assertTrue(collector.record("Release Notes"), "记录第二条漏词");

        String prompt = collector.buildAiPrompt();
        assertTrue(prompt.contains("Release Notes"), "AI 提示词包含待译漏词");
        assertTrue(prompt.contains("{\"exact\":"), "AI 提示词包含 JSON 格式要求");

        String savedJson = collector.toJson();
        UnmatchedCollector restored = new UnmatchedCollector(10);
        restored.loadFromJson(savedJson);
        assertEquals(1, restored.size(), "漏词 JSON 往返恢复数量");
        assertEquals("Release Notes", restored.getCandidates().get(0), "漏词候选内容一致");
        assertEquals(1, restored.getIgnored().size(), "忽略列表恢复数量");

        String tplJson = restored.exportTemplateJson();
        assertTrue(tplJson.contains("\"Release Notes\": \"\""), "待填模板导出包含漏词键");
    }

    private static void testJsonCodecRoundTripAndClipboardExtract(GlossaryData builtIn) {
        LinkedHashMap<String, String> special = new LinkedHashMap<>(builtIn.getExact());
        special.put("Say \"Hi\"\tNow", "说“嗨”\n现在");
        GlossaryData source = new GlossaryData(1, builtIn.getTargetPackage(), special, builtIn.getTemplates());
        String serialized = GlossaryJsonCodec.serializeGlossary(source);
        GlossaryData reparsed = GlossaryJsonCodec.parseGlossary(serialized);
        assertEquals(source.getExact().size(), reparsed.getExact().size(), "JSON 往返词条数一致");
        assertEquals(source.getTemplates().size(), reparsed.getTemplates().size(), "JSON 往返模板数一致");
        assertEquals("说“嗨”\n现在", reparsed.getExact().get("Say \"Hi\" Now"), "特殊字符与换行无损转义");

        GlossaryData flat = GlossaryJsonCodec.parseGlossary("{\"Hello\":\"你好\",\"World\":\"世界\"}");
        assertEquals(2, flat.getExact().size(), "扁平 JSON 兼容导入");
        assertEquals("你好", flat.getExact().get("Hello"), "扁平 JSON 值正确");

        // 模拟复制整条带有前后说明文字与 Markdown 代码围栏的 AI 回复
        String aiReply = "好的，已为你过滤非界面噪声并翻译如下：\n\n"
                + "```json\n"
                + "{\n"
                + "  \"exact\": {\n"
                + "    \"Workspace Trust\": \"工作区信任\",\n"
                + "    \"Run until done...\": \"持续运行直至完成\"\n"
                + "  }\n"
                + "}\n"
                + "```\n\n"
                + "复制本消息后回到助手一键导入即可。";
        GlossaryData fromClip = GlossaryJsonCodec.parseGlossaryFromClipboard(aiReply);
        assertEquals(2, fromClip.getExact().size(), "从 Markdown 回复自动提取 JSON");
        assertEquals("工作区信任", fromClip.getExact().get("Workspace Trust"), "提取键值正确");
        assertEquals("持续运行直至完成", fromClip.getExact().get("Run until done..."), "提取含省略号键正确");
    }

    private static void assertTrue(boolean cond, String label) {
        if (!cond) {
            throw new AssertionError("断言失败: " + label);
        }
        passed++;
    }

    private static void assertNull(Object actual, String label) {
        if (actual != null) {
            throw new AssertionError("断言失败 [" + label + "]: 期望 null，实际为 [" + actual + "]");
        }
        passed++;
    }

    private static void assertEquals(Object expected, Object actual, String label) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(
                    "断言失败 [" + label + "]: 期望 [" + expected + "]，实际为 [" + actual + "]");
        }
        passed++;
    }
}
