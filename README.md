# 反重力汉化助手（AntigravityZhOverlay）

专为 **Android 14+ 未 Root 手机** 打造的 Google Antigravity 原生 App（`com.google.android.apps.antigravity`）**无侵入离线汉化插件**，并附带覆盖云端 **Remote Agents** 与电脑端 **Remote Control** 的全局简体中文 AI 输出规则包。

## 核心特点（v1.2.0）

- **不修改官方 APK 本体**：完整保留 Google Play 原版签名、Google 账号 OAuth 登录、FCM 推送与商店自动更新。
- **零网络权限（100% 物理离线）**：绝不声明 `INTERNET`、`ACCESS_NETWORK_STATE`、`SYSTEM_ALERT_WINDOW`、存储或截屏权限；仅使用 1 项可选的纯本地 `POST_NOTIFICATIONS` 权限用于在通知栏展示静音快捷开关卡片。
- **免切回 App 快捷控制**：
  - **左侧通知栏静音常驻卡片**：内置「暂停/恢复开启」「切对照/切贴片」「开采集/关采集」三个独立按钮，点一下直接生效。
  - **右侧控制中心快捷磁贴**：二态一键切换「开启 ↔ 已暂停」，主界面支持一键弹出系统添加对话框。
- **无缝原生贴片 + 副标题层次配色**：100% 纯不透明背景、去掉灰框、四周略扩盖死原英文边缘并统一左对齐；命令/技能副标题采用柔和深灰/浅灰字色还原 Material 3 层级。
- **592 条精准内置词库 + 43 条模板 + 双向前缀匹配**：无论 Jetpack Compose 在无障碍树中传回 200–980 字符的完整技能原文还是 `...` 截断句都能秒中，并放宽扫描上限至 `1800` 可见节点确保底部 `5/5 steps` 与 `Orchestrator ...` 完整汉化。
- **2 步剪贴板 AI 批量补词闭环**：不需要懂英文手写译文——遇到超长未收录单行说明会自动截取前 64 字加 `...` 收录，一键复制 AI 翻译指令发给 Antigravity，复制回复后回助手一键自动剥离 Markdown 代码块并预览合并入库。

---

## 一、下载与安装（支持无缝覆盖升级）

- **手机一键直链下载（v1.2.0，69 KB）**：[AntigravityZhOverlay-v1.2.0.apk](https://github.com/1999zzz/antigravity-zh-overlay/raw/main/releases/AntigravityZhOverlay-v1.2.0.apk)
- **Releases 版本说明页面**：[GitHub Releases](https://github.com/1999zzz/antigravity-zh-overlay/releases)

- 沿用与 v1.0.0 / v1.1.0 相同的本地签名证书：**直接覆盖安装即可升级，无需卸载旧版，无需重新解锁受限设置**。
- 无需卸载或改动 Google Play 原版 Google Antigravity。

---

## 二、Android 14+ 解除「受限设置」并开启无障碍服务（首次安装）

Android 14 及以上系统对侧载 APK 默认锁定无障碍开关并提示 **「受限设置 (Restricted Settings)」**。请按以下两步解锁：

1. 打开「反重力汉化助手」，点击 **「打开无障碍设置」** 尝试点一次（让系统记录一次拦截）。
2. 返回助手点击 **「解除受限设置」**（进入系统应用详情页）：
   - **Pixel / 类原生 Android**：应用详情页右上角 `⋮` → **允许受限设置** → 验证锁屏密码。
   - **小米 HyperOS**：设置 → 应用设置 → 应用管理 → 反重力汉化助手 → 右上角 `⋮` → **允许受限设置**。
   - **OPPO / 一加 ColorOS**：设置 → 应用 → 应用管理 → 反重力汉化助手 → 右上角 `⋮` → **允许受限设置**。
   - **vivo OriginOS**：设置 → 应用与权限 → 应用管理 → 反重力汉化助手 → 右上角 `⋮` → **允许受限设置**。
   - **三星 OneUI**：设置 → 应用程序 → 反重力汉化助手 → 右上角 `⋮` → **允许受限设置**。
3. 回到系统 **设置 → 无障碍 → 已下载的应用 / 反重力汉化助手**，开启服务开关即可。

> **防后台查杀建议**：在国产 ROM 上，建议将「反重力汉化助手」的电池策略设为 **无限制 / 允许后台运行**。

---

## 三、免打开 App 快捷开关

1. **左侧通知栏常驻快捷卡片**：在助手主界面打开 **「通知栏常驻快捷开关」**（按提示授予本地通知权限），下拉通知栏即可直接点击 **暂停/恢复开启**、**切对照/切贴片**、**开采集/关采集**。
2. **右侧控制中心快捷磁贴**：在助手主界面点击 **「一键添加到控制中心磁贴」**（或手动编辑控制中心拖入「反重力汉化」），点一下直接 **开启 ↔ 暂停**。

---

## 四、遇到未收录英文？2 步交给 AI 批量翻译

1. 从通知栏或助手主界面打开 **「漏词采集模式」**，切回 Google Antigravity 逛一遍有英文的界面（自动捕获最长 120 字符的 UI 与技能说明，跳过 `/命令名` 与代码）。
2. 回到助手点击 **「① 复制 AI 翻译指令」**（或 **「复制并去 Antigravity」**）粘贴发送给 AI。
3. 复制 AI 回复的整段消息（无需手动删掉 ` ```json ` 或说明文字），回到助手点击 **「② 从剪贴板一键导入词库」**，确认预览条数后即可合并入库并即时生效。

---

## 五、部署 AI 全局简体中文输出规则

`rules/` 目录提供让 AI 回复、思考摘要、计划书与审批说明默认使用简体中文的规则包：

- **电脑端 Remote Control（macOS / Linux）**：
  ```bash
  bash rules/install-desktop-rules.sh
  ```
- **电脑端 Remote Control（Windows PowerShell）**：
  ```powershell
  powershell -ExecutionPolicy Bypass -File rules\install-desktop-rules.ps1
  ```
- **GitHub 仓库级自动生效**：将 `rules/AGENTS.md` 中的规则段落放入目标仓库根目录的 `AGENTS.md`。

---

## 六、从源码本地构建

在已安装 JDK 17/21 与 Android SDK 35（`ANDROID_SDK_ROOT`）的环境中运行：

```bash
chmod +x build.sh
./build.sh
```

脚本会依次执行：纯 Java 核心单元测试 → `aapt2` 编译链接 → `javac` 编译 → `d8` 转 DEX → 注入 `classes.dex` → `zipalign` 对齐 → `apksigner` v2/v3 签名与校验，输出 `dist/AntigravityZhOverlay-v1.1.0.apk`。

> **安全说明**：仓库 `.gitignore` 已排除 `keystore/` 与 `*.p12`，请勿提交签名私钥。
