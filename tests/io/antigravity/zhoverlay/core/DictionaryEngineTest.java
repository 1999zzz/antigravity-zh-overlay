package io.antigravity.zhoverlay.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 纯 JVM 核心词库引擎、安全护栏、双向前缀匹配（含 Compose 全长说明）、漏词采集与剪贴板 AI JSON 提取单元测试。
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
        overrides.put("Brand New Future Skill description...", "未来新技能简介");
        GlossaryData userOverride = new GlossaryData(1, builtIn.getTargetPackage(), overrides, List.of());
        DictionaryEngine engine = new DictionaryEngine(builtIn, userOverride);

        testExactAndNormalization(engine);
        testScreenshotStringsAndBidirectionalPrefixMatch(engine);
        testFullComposeUntruncatedSkillDescriptions(engine);
        testTemplates(engine);
        testMultiLineCompose(engine);
        testSafetyGuardrails(engine);
        testUnmatchedCollectorAndCompactEllipsized(engine);
        testJsonCodecRoundTripAndClipboardExtract(builtIn);
        testForegroundPolicy();
        testToggleDebouncer();

        System.out.println("全部单元测试通过！共完成 " + passed + " 项断言。");
    }

    // v1.4.0：切出 Antigravity 后自动隐藏贴片的前台判定。
    private static void testForegroundPolicy() {
        final String target = "com.google.android.apps.antigravity";
        final String self = "io.antigravity.zhoverlay";
        final long screen = 1000L * 2000L;
        ForegroundPolicy.WindowSnapshot statusBar =
                new ForegroundPolicy.WindowSnapshot(ForegroundPolicy.TYPE_SYSTEM, "com.android.systemui", 1000L * 80L);
        ForegroundPolicy.WindowSnapshot overlay =
                new ForegroundPolicy.WindowSnapshot(ForegroundPolicy.TYPE_ACCESSIBILITY_OVERLAY, self, screen);
        ForegroundPolicy.WindowSnapshot ime =
                new ForegroundPolicy.WindowSnapshot(ForegroundPolicy.TYPE_INPUT_METHOD, "com.ime", screen / 3);
        ForegroundPolicy.WindowSnapshot targetApp =
                new ForegroundPolicy.WindowSnapshot(ForegroundPolicy.TYPE_APPLICATION, target, screen);
        ForegroundPolicy.WindowSnapshot launcher =
                new ForegroundPolicy.WindowSnapshot(ForegroundPolicy.TYPE_APPLICATION, "com.android.launcher", screen);
        ForegroundPolicy.WindowSnapshot nullRoot =
                new ForegroundPolicy.WindowSnapshot(ForegroundPolicy.TYPE_APPLICATION, null, screen);
        ForegroundPolicy.WindowSnapshot selfApp =
                new ForegroundPolicy.WindowSnapshot(ForegroundPolicy.TYPE_APPLICATION, self, screen);
        ForegroundPolicy.WindowSnapshot shade =
                new ForegroundPolicy.WindowSnapshot(ForegroundPolicy.TYPE_SYSTEM, "com.android.systemui", screen);

        assertEquals(ForegroundPolicy.Verdict.TARGET,
                ForegroundPolicy.decide(List.of(overlay, statusBar, ime, targetApp), screen, target, self),
                "Antigravity 位于顶层（含状态栏/输入法/覆盖层）");
        assertEquals(ForegroundPolicy.Verdict.FOREIGN,
                ForegroundPolicy.decide(List.of(statusBar, launcher, targetApp), screen, target, self),
                "桌面压在 Antigravity 之上");
        assertEquals(ForegroundPolicy.Verdict.FOREIGN,
                ForegroundPolicy.decide(List.of(statusBar, nullRoot, targetApp), screen, target, self),
                "顶层根节点不可读时视为外部应用");
        assertEquals(ForegroundPolicy.Verdict.SELF,
                ForegroundPolicy.decide(List.of(selfApp, targetApp), screen, target, self),
                "本助手位于顶层");
        assertEquals(ForegroundPolicy.Verdict.SHADE,
                ForegroundPolicy.decide(List.of(shade, targetApp), screen, target, self),
                "大面积通知栏遮挡");
        assertEquals(ForegroundPolicy.Verdict.FOREIGN,
                ForegroundPolicy.decide(List.of(statusBar), screen, target, self),
                "没有任何应用窗口");
        assertEquals(ForegroundPolicy.Verdict.FOREIGN,
                ForegroundPolicy.decide(null, screen, target, self),
                "窗口列表为空");
    }

    private static void testToggleDebouncer() {
        ToggleDebouncer d = new ToggleDebouncer(500L);
        assertTrue(d.tryAcquire("pause", 1000L), "首次点击生效");
        assertTrue(!d.tryAcquire("pause", 1300L), "500ms 内重复点击被忽略");
        assertTrue(d.tryAcquire("collect", 1300L), "不同按钮互不影响");
        assertTrue(d.tryAcquire("pause", 1600L), "超过窗口期再次生效");
        assertTrue(d.tryAcquire("pause", 100L), "时钟回退时放行");
    }

    private static void testBuiltInVolume(GlossaryData builtIn) {
        assertTrue(builtIn.getExact().size() >= 590,
                "内置精确词条数量不足 590，当前为: " + builtIn.getExact().size());
        assertTrue(builtIn.getTemplates().size() >= 40,
                "内置正则模板数量不足 40，当前为: " + builtIn.getTemplates().size());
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

    private static void testScreenshotStringsAndBidirectionalPrefixMatch(DictionaryEngine engine) {
        // 实机截图词条核验
        assertEquals("照片", engine.translate("Photos", false, false), "截图词条 Photos");
        assertEquals("浏览器", engine.translate("Browser", false, false), "截图词条 Browser");
        assertEquals("提及", engine.translate("Mentions", false, false), "截图词条 Mentions");
        assertEquals("操作", engine.translate("Actions", false, false), "截图词条 Actions");
        assertEquals("搜索操作", engine.translate("Search actions", true, true), "截图提示词 Search actions");
        assertEquals("引导或提问", engine.translate("Steer or ask", true, true), "截图提示词 Steer or ask");
        assertEquals("编排器...", engine.translate("Orchestrator...", false, false), "模型选择器 Orchestrator...");

        // 视觉截断短句匹配核验
        assertEquals("持续执行直至达成指定目标。",
                engine.translate("Run until the specified goal is compl...", false, false),
                "截断匹配 /goal");
        assertEquals("按定时计划重复执行指令，或设置单次定时器。",
                engine.translate("Run an instruction on a recurring sc...", false, false),
                "截断匹配 /schedule");
        assertEquals("检查仓库并自动安装依赖与保存环境初始化脚本",
                engine.translate("Inspects the repository or pinned p...", false, false),
                "截断匹配 /env-setup");
        assertEquals("按需加载 Google 云平台技术选型与配置指南",
                engine.translate("Google platform decision and setu...", false, false),
                "截断匹配 /finding-google-skills");
        assertEquals("为应用配置 Firebase（Web 应用、Firestore 与登录）",
                engine.translate("Provisions Firebase for an app: reso...", false, false),
                "截断匹配 /firebase-integration");
        assertEquals("审核后通过 gcloud 发布 Firestore 安全规则",
                engine.translate("Secures a Firestore database by rel...", false, false),
                "截断匹配 /firebase-rules-deploy");
        assertEquals("只读审计 Firestore 安全规则并按 1–5 分评级",
                engine.translate("Read-only security audit and 1-to-5...", false, false),
                "截断匹配 /firebase-score-rules");
        assertEquals("引导升级免费 Starter Tier 项目计费与配额",
                engine.translate("Guides Starter Tier project upgrades (o...", false, false),
                "截断匹配 /add-billing");
        assertNull(engine.translate("Run until...", false, false), "短前缀不应误匹配");

        // 副标题标记检查
        DictionaryEngine.TranslationResult btnRes = engine.translateDetailed("Actions", false, false);
        assertTrue(btnRes != null && !btnRes.isDescription, "短按钮不应标记为副标题");
        DictionaryEngine.TranslationResult stepRes = engine.translateDetailed("5/5 steps", false, false);
        assertTrue(stepRes != null && !stepRes.isDescription, "步骤计数器不应标记为副标题");
        DictionaryEngine.TranslationResult descRes = engine.translateDetailed(
                "Run until the specified goal is compl...", false, false);
        assertTrue(descRes != null && descRes.isDescription, "截断说明句应标记为副标题");
    }

    private static void testFullComposeUntruncatedSkillDescriptions(DictionaryEngine engine) {
        // 模拟 Compose 无障碍树返回完整 200–950 字符（含反引号、括号、文件名等）技能描述
        String envSetup = "Inspects the repository or pinned project files and Drive resources, installs dependencies and tools in the cloud environment, verifies builds or tests, and saves a repeatable setup script or project skill.";
        String findingSkills = "Google platform decision and setup guidance, loaded on demand from Google's skill catalog. Use when a developer is choosing or setting up part of their stack, such as where to run a service, a database, storage, messaging, authentication, analytics, ads, or AI model serving, and a Google product is a reasonable candidate - whether or not a vendor is named - or when a request names a Google product or API. Brings in the matching Google skill so the answer can weigh Google options, their trade-offs, and when they are not the right fit. " + "More details. ".repeat(20);
        String firebaseInt = "Provisions Firebase for an app: resolves the project, registers a Firebase Web App and fetches its SDK config (firebase-applet-config.json), creates a named Firestore Enterprise database, enables Firebase Auth Google Sign-In with Cloud Run redirect URIs, writes firebase-blueprint.json data models, and wires the Firebase Web SDK with structured Firestore error handling. Don't use for external SQL (e.g. `pg`). " + "Extra context. ".repeat(35);
        String rulesDeploy = "Secures a Firestore database by releasing reviewed security rules with gcloud after they score at least 4 on the firebase-score-rules rubric, and confirms the active ruleset. Use when publishing or updating Firestore access control rules for an app. " + "Details. ".repeat(25);
        String scoreRules = "Read-only security audit and 1-to-5 scoring of Firestore security rules (firestore.rules) via attacker walkthroughs to detect unauthorized overwrites, ownership hijacking on unassigned records, privilege escalation, missing schema/size bounds, PII leaks, and optional-field runtime traps. " + "Check. ".repeat(30);
        String agyGuide = "Guide and live docs workflow for Google Antigravity (AGY, `agy` CLI, App, IDE, extensions, Python SDK). Activate for questions on Antigravity features, models, sign-in, plans, Google Workspace, and pricing.";
        String runWorkflow = "How to write and run a dynamic workflow script with the `run_workflow` tool: a Python script that orchestrates subagents and tools programmatically.";
        String futureUserSkill = "Brand New Future Skill description covering automated cloud diagnostics and `tool_calls()` execution in detail for future updates. ".repeat(3);

        assertEquals("检查仓库并自动安装依赖与保存环境初始化脚本", engine.translate(envSetup, false, false), "全长 /env-setup");
        assertEquals("按需加载 Google 云平台技术选型与配置指南", engine.translate(findingSkills, false, false), "全长 /finding-google-skills");
        assertEquals("为应用配置 Firebase（Web 应用、Firestore 与登录）", engine.translate(firebaseInt, false, false), "全长含 `pg` 的 /firebase-integration");
        assertEquals("审核后通过 gcloud 发布 Firestore 安全规则", engine.translate(rulesDeploy, false, false), "全长 /firebase-rules-deploy");
        assertEquals("只读审计 Firestore 安全规则并按 1–5 分评级", engine.translate(scoreRules, false, false), "全长 /firebase-score-rules");
        assertEquals("Google Antigravity 功能、模型、套餐与文档指南", engine.translate(agyGuide, false, false), "全长含 `agy` 的 /antigravity-guide");
        assertEquals("编写并运行动态工作流脚本（run_workflow）", engine.translate(runWorkflow, false, false), "全长含 `run_workflow` 的 /run-workflow");

        DictionaryEngine.TranslationResult userFull = engine.translateDetailed(futureUserSkill, false, false);
        assertTrue(userFull != null && userFull.isDescription && "未来新技能简介".equals(userFull.text),
                "用户 AI 导入的 ... 前缀词条可匹配未来 400 字完整描述");
    }

    private static void testTemplates(DictionaryEngine engine) {
        assertEquals("步骤 5/5", engine.translate("5/5 steps", false, false), "模板: 5/5 steps");
        assertEquals("已完成 5/5 步", engine.translate("5/5 steps completed", false, false), "模板: steps completed");
        assertEquals("已完成 3/5 步", engine.translate("Completed 3/5 steps", false, false), "模板: Completed steps");
        assertEquals("5 个步骤", engine.translate("5 steps", false, false), "模板: N steps");
        assertEquals("编排器 (Neon)", engine.translate("Orchestrator (Neon)", false, false), "模板: Orchestrator (Neon)");
        assertEquals("编排器 · High", engine.translate("Orchestrator · High", false, false), "模板: Orchestrator · High");
        assertEquals("编排器 Pro", engine.translate("Orchestrator Pro", false, false), "模板: Orchestrator Pro");
        assertEquals("antigravity-zh-overlay · 云端",
                engine.translate("antigravity-zh-overlay · Remote", false, false),
                "模板: repo · Remote");
        assertEquals("2 个子代理运行中", engine.translate("2 subagents running", false, false), "模板: subagents running");
        assertEquals("1 个子代理等待中", engine.translate("1 subagent waiting", false, false), "模板: subagent waiting");
        assertEquals("1 个子代理待审批", engine.translate("1 subagent needs approval", false, false), "模板: subagent approval");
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
        String longUnknown = "Allow ".repeat(35);
        assertNull(engine.translate(longUnknown, false, false), "未知超长文本拦截");
    }

    private static void testUnmatchedCollectorAndCompactEllipsized(DictionaryEngine engine) {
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

        // 超长单行未知技能描述：应截取前 64 字符 + "..." 收录
        String longUnknownSkill = "Orchestrates automated regression testing across distributed device farms and uploads trace reports for engineering review every night.";
        String compact = engine.extractCompactEllipsizedCandidate(longUnknownSkill);
        assertTrue(compact != null && compact.endsWith("...") && compact.length() <= 68,
                "超长单行未知说明应精简截取为 <=68 字符含 ...");
        // 已命中的长描述 / 含代码结构 / 含中文 不应精简采集
        assertNull(engine.extractCompactEllipsizedCandidate("Inspects the repository or pinned project files and Drive resources, installs dependencies and tools in the cloud environment, verifies builds or tests."),
                "已命中的超长描述不应采集");
        assertNull(engine.extractCompactEllipsizedCandidate("const config = { timeout: 3000, retries: 3 }; " + "x".repeat(120)),
                "超长代码行不应精简采集");
        assertNull(engine.extractCompactEllipsizedCandidate("这是一段很长的中文测试说明用于验证拦截逻辑".repeat(10)),
                "超长中文不应精简采集");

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
