# AntigravityZhOverlay 仓库开发与发布约束

本仓库维护 Android 14+ 离线无侵入汉化插件 `io.antigravity.zhoverlay`（`aapt2` + `d8` 构建）。

1. **隐私与权限红线**：严禁新增 `INTERNET`、`ACCESS_NETWORK_STATE`、`SYSTEM_ALERT_WINDOW`、存储或截屏权限；`aapt2 dump permissions` 必须仅含 `android.permission.POST_NOTIFICATIONS`。
2. **签名与升级红线**：必须复用既有 `keystore/antigravity-zh-overlay.p12`（证书 SHA-256：`1120a3fa736c186f0a9c220148aa918b83def3ed4de8a520bd8f40c8aac6186d`），严禁将 `keystore/`、`*.p12`、`*.jks`、`build/`、`dist/` 提交至 Git；
   - 开工涉及构建或发包任务前，必须先检查 `keystore/antigravity-zh-overlay.p12`（或 `ANTIGRAVITY_KEYSTORE_FILE` 环境变量指定路径）是否就绪；云端远程模式不支持将 `.p12` 上传为项目资源，提供新对话交接摘要时必须显式标注签名私钥仅存原发包会话 VM（或改走 GitHub Actions Secrets 自动签名）。
3. **启动防崩不变量（v1.3.1 起）**：
   - 保留 `OverlayApp` 与 `CrashDiagnostics` 零依赖捕获链路及 `showingCrashView` 生命周期早退保护；
   - 保留 `mipmap-anydpi-v26/ic_launcher.xml` 与 `mipmap-xxxhdpi/ic_launcher.png` 双层图标，新增矢量 XML 不使用 `@android:color/transparent` 或紧贴 `zM`；
   - `UiTheme.applySystemBarAppearance` 必须在 `setContentView` 后通过 `root.post(...)` 与 `peekDecorView()` 调用；`UiKit` 禁止静态初始化 `Typeface`。
4. **前台感知与隐私不变量（v1.4.0 起）**：
   - 无障碍配置不设 `packageNames` 以感知前台切换；非 `com.google.android.apps.antigravity` 的事件只允许读取包名，严禁遍历其他应用节点或读取其文字；
   - 前台判定统一走 `core/ForegroundPolicy`（顶层应用窗口根节点为空视为外部应用），贴片可见期间保留 400ms 前台复检；
   - `build.sh` 禁止自动生成密钥，签名后必须校验证书 SHA-256。
5. **GitHub 发布方式**：远端代理不支持 `uploads.github.com` 附件上传，统一将签名 APK 放入 `releases/` 随 `main` 推送，并用不带文件参数的 `gh release create` 发布 Release，正文置顶 raw 直链。
6. **输出语言**：对话、说明、提交与新增代码注释默认使用简体中文，保留技术标识符原样。
