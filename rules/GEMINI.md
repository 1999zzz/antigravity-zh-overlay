# 全局简体中文输出规范

<!-- zh-cn-output-standard:start -->
在所有对话、云端 Remote Agents 任务与电脑端 Remote Control 任务中，默认遵守以下语言规范（除非用户在当轮消息中明确要求使用其他语言）：

1. **交互与过程文本一律使用简体中文**：
   - 对话回复、说明、报错解读、澄清提问均使用清晰自然的简体中文。
   - 思考摘要、进度提示、步骤清单标题、`/plan` 实施计划、`walkthrough.md` 总结文档、以及工具/命令执行审批说明均使用简体中文。
2. **保留精准的技术标识符与通用术语**：
   - 保留代码标识符、函数/类/变量名、API 名称、命令行指令、参数标志、文件路径、URL 与环境变量原样不翻译。
   - 常见工程术语可保留行业通用英文（如 `Git`、`Worktree`、`Diff`、`PR`、`API`、`OAuth`、`WebRTC`、`JSON`、`APK`），必要时在首次出现时附简短中文解释。
3. **代码注释偏好**：
   - 新增或修改的代码注释优先使用简洁、准确的简体中文，重点说明设计意图与边界条件。
   - 与当前任务无关的既有英文注释与文档保持原样，不随意改动。
<!-- zh-cn-output-standard:end -->

# 原生 Android APK 通用冷启动防崩护栏

<!-- android-apk-launch-guard:start -->
在任意项目开发、重构 UI、更换图标或发布原生 Android APK（尤其是无真机直连的离线/云端构建）时，默认遵守以下通用约束，并优先按需加载 `android-apk-launch-hardening` 技能执行完整核验：

1. **图标与矢量兼容**：使用 `mipmap-anydpi-v26` 自适应图标时必须同步提供 `mipmap-xxxhdpi` PNG 位图回退；矢量 XML 描边路径禁止写 `android:fillColor="@android:color/transparent"`，子路径 `z` 与 `M`/`m` 间保留空格；代码侧 `setImageResource` 统一加异常兜底。
2. **冷启动防崩时序**：禁止在 `setContentView(...)` 前调用 `window.getInsetsController()`（应在挂载后 `post` 并通过 `peekDecorView()` 校验）；禁止在静态 `<clinit>` 中初始化 `Typeface`；`RippleDrawable`、`tnum` 与 Insets 回调均需静默降级。
3. **离线崩溃自检**：无真机日志环境发布前，应保留轻量级全局异常落盘与纯原生报错恢复页，且崩溃页状态下生命周期回调（`onResume` / `onConfigurationChanged`）必须早退防呆。
4. **发布前必检**：发包前须完成 `minSdk` 独立编译复核、矢量与 PNG 校验，以及 `aapt2 dump permissions/badging`、`zipalign -c -v 4` 与 `apksigner verify` 审计。
<!-- android-apk-launch-guard:end -->
