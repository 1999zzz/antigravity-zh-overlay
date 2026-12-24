package io.antigravity.zhoverlay.android;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.antigravity.zhoverlay.R;
import io.antigravity.zhoverlay.core.DictionaryEngine;
import io.antigravity.zhoverlay.core.GlossaryData;
import io.antigravity.zhoverlay.core.GlossaryJsonCodec;

/**
 * 反重力汉化助手 v1.1.0 主控制台：
 * 包含通知栏常驻快捷开关、一键添加控制中心磁贴、无缝模式/主题设置、
 * 2 步剪贴板 AI 批量补词闭环及离线词库管理。
 */
public final class MainActivity extends Activity {
    private static final int REQ_IMPORT_GLOSSARY = 1001;
    private static final int REQ_EXPORT_GLOSSARY = 1002;
    private static final int REQ_EXPORT_UNMATCHED = 1003;
    private static final int REQ_POST_NOTIF = 1004;

    private OverlayPrefs prefs;
    private GlossaryStore store;

    private LinearLayout rootContainer;
    private ScrollView scrollView;
    private TextView statusTitle;
    private TextView statusDesc;
    private View statusCard;
    private TextView statsView;
    private TextView unmatchedCountView;
    private LinearLayout unmatchedListContainer;
    private Switch collectSwitch;
    private Switch notifControlSwitch;

    private final List<Button> modeButtons = new ArrayList<>();
    private final List<Button> themeButtons = new ArrayList<>();

    private boolean isDarkUi;
    private int colorBg;
    private int colorCard;
    private int colorCardBorder;
    private int colorTextPrimary;
    private int colorTextSecondary;
    private int colorAccent;
    private int colorAccentSoft;
    private int colorSuccessBg;
    private int colorSuccessText;
    private int colorWarnBg;
    private int colorWarnText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new OverlayPrefs(this);
        store = GlossaryStore.getInstance(this);
        resolveColors();
        buildContentView();
    }

    @Override
    protected void onResume() {
        super.onResume();
        store.reloadAll();
        refreshState();
        QuickControlNotification.sync(this);
        OverlayQuickTileService.requestRefresh(this);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        resolveColors();
        buildContentView();
        refreshState();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIF) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                prefs.setNotificationControlEnabled(true);
                QuickControlNotification.sync(this);
                toast("已开启通知栏常驻快捷开关");
            } else {
                prefs.setNotificationControlEnabled(false);
                toast("未授予通知权限，仍可使用右侧控制中心磁贴");
            }
            refreshNotifSwitch();
        }
    }

    private void resolveColors() {
        int nightFlags = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        isDarkUi = (nightFlags == Configuration.UI_MODE_NIGHT_YES);
        if (isDarkUi) {
            colorBg = Color.parseColor("#111318");
            colorCard = Color.parseColor("#1B1F27");
            colorCardBorder = Color.parseColor("#2A303C");
            colorTextPrimary = Color.parseColor("#ECEFF4");
            colorTextSecondary = Color.parseColor("#A0A8B8");
            colorAccent = Color.parseColor("#60A5FA");
            colorAccentSoft = Color.parseColor("#24344D");
            colorSuccessBg = Color.parseColor("#152E24");
            colorSuccessText = Color.parseColor("#6EE7B7");
            colorWarnBg = Color.parseColor("#332312");
            colorWarnText = Color.parseColor("#FCD34D");
        } else {
            colorBg = Color.parseColor("#F3F5F9");
            colorCard = Color.parseColor("#FFFFFF");
            colorCardBorder = Color.parseColor("#E1E6EF");
            colorTextPrimary = Color.parseColor("#111827");
            colorTextSecondary = Color.parseColor("#4B5563");
            colorAccent = Color.parseColor("#1D4ED8");
            colorAccentSoft = Color.parseColor("#DBEAFE");
            colorSuccessBg = Color.parseColor("#DCFCE7");
            colorSuccessText = Color.parseColor("#166534");
            colorWarnBg = Color.parseColor("#FEF3C7");
            colorWarnText = Color.parseColor("#92400E");
        }
    }

    private void buildContentView() {
        scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(colorBg);
        scrollView.setFillViewport(true);

        rootContainer = new LinearLayout(this);
        rootContainer.setOrientation(LinearLayout.VERTICAL);
        int basePad = dp(16);
        rootContainer.setPadding(basePad, basePad, basePad, dp(28));

        // 适配 Android 15+ Edge-to-Edge，避免内容被状态栏或手势导航条遮挡。
        scrollView.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
            rootContainer.setPadding(
                    basePad + sys.left,
                    basePad + sys.top,
                    basePad + sys.right,
                    dp(28) + sys.bottom);
            return insets;
        });

        rootContainer.addView(buildHeader());
        rootContainer.addView(buildStatusCard());
        rootContainer.addView(buildQuickSwitchCard());
        rootContainer.addView(buildModeAndThemeCard());
        rootContainer.addView(buildUnmatchedCard());
        rootContainer.addView(buildGlossaryCard());
        rootContainer.addView(buildHelpCard());

        scrollView.addView(rootContainer);
        setContentView(scrollView);
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        header.setLayoutParams(lp);

        TextView title = new TextView(this);
        title.setText("反重力汉化助手 v1.1");
        title.setTextColor(colorTextPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Google Antigravity 手机端免 Root 离线汉化插件");
        subtitle.setTextColor(colorTextSecondary);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        subtitle.setPadding(0, dp(3), 0, dp(8));
        header.addView(subtitle);

        TextView badge = new TextView(this);
        badge.setText("零网络权限 · 100% 物理离线 · 无缝原生覆盖");
        badge.setTextColor(colorAccent);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        badge.setBackground(roundBg(colorAccentSoft, 12, Color.TRANSPARENT, 0));
        badge.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        header.addView(badge);

        return header;
    }

    private View buildStatusCard() {
        LinearLayout card = createCard();
        statusCard = card;

        statusTitle = new TextView(this);
        statusTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        statusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(statusTitle);

        statusDesc = new TextView(this);
        statusDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusDesc.setPadding(0, dp(4), 0, dp(12));
        card.addView(statusDesc);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        Button openA11yBtn = createPrimaryButton("打开无障碍设置");
        openA11yBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            try {
                startActivity(intent);
            } catch (RuntimeException e) {
                toast("无法直接打开无障碍设置，请手动前往系统设置");
            }
        });
        btnRow.addView(openA11yBtn, weightedParams(1.3f, 8));

        Button openAppInfoBtn = createOutlineButton("解除受限设置");
        openAppInfoBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            try {
                startActivity(intent);
                toast("点击右上角菜单 → 允许受限设置");
            } catch (RuntimeException e) {
                toast("无法打开应用详情页");
            }
        });
        btnRow.addView(openAppInfoBtn, weightedParams(1f, 0));

        card.addView(btnRow);
        return card;
    }

    private View buildQuickSwitchCard() {
        LinearLayout card = createCard();
        card.addView(createSectionTitle("快捷开关入口（免切回助手）"));

        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView swTitle = new TextView(this);
        swTitle.setText("通知栏常驻快捷开关");
        swTitle.setTextColor(colorTextPrimary);
        swTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        swTitle.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(swTitle);
        TextView swDesc = new TextView(this);
        swDesc.setText("左滑通知栏展示静音卡片：一键暂停/恢复、切对照/贴片、开/关漏词采集（仅本地通知权限）");
        swDesc.setTextColor(colorTextSecondary);
        swDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        textCol.addView(swDesc);
        switchRow.addView(textCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        notifControlSwitch = new Switch(this);
        switchRow.addView(notifControlSwitch);
        card.addView(switchRow);

        Button addTileBtn = createOutlineButton("一键添加到控制中心磁贴");
        LinearLayout.LayoutParams addTileLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addTileLp.topMargin = dp(10);
        addTileBtn.setOnClickListener(v -> requestAddQuickTile());
        card.addView(addTileBtn, addTileLp);

        return card;
    }

    private void requestAddQuickTile() {
        StatusBarManager sbm = getSystemService(StatusBarManager.class);
        if (sbm == null) {
            toast("当前系统不支持自动添加，请下拉控制中心手动编辑添加「反重力汉化」");
            return;
        }
        try {
            sbm.requestAddTileService(
                    new ComponentName(this, OverlayQuickTileService.class),
                    getString(R.string.tile_label),
                    Icon.createWithResource(this, R.drawable.ic_tile_translate),
                    getMainExecutor(),
                    result -> {
                        if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                            toast("已添加「反重力汉化」磁贴到控制中心");
                        } else if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                            toast("磁贴已在控制中心，右滑下拉即可一键开启/暂停");
                        } else if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED) {
                            toast("已取消添加，也可随时在控制中心编辑页手动添加");
                        } else {
                            toast("请下拉控制中心手动添加「反重力汉化」磁贴");
                        }
                    });
        } catch (RuntimeException e) {
            toast("请下拉控制中心手动添加「反重力汉化」磁贴");
        }
    }

    private View buildModeAndThemeCard() {
        LinearLayout card = createCard();
        card.addView(createSectionTitle("显示模式与主题匹配"));

        card.addView(createMutedLabel("汉化呈现方式（通知栏可秒切，控制中心磁贴一键开启/暂停）"));

        modeButtons.clear();
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < OverlayPrefs.DisplayMode.values().length; i++) {
            OverlayPrefs.DisplayMode mode = OverlayPrefs.DisplayMode.values()[i];
            Button btn = createSegmentButton(mode.getLabel());
            btn.setTag(mode);
            btn.setOnClickListener(v -> {
                prefs.setDisplayMode(mode);
                AntigravityOverlayService.notifyConfigChanged();
                QuickControlNotification.sync(this);
                OverlayQuickTileService.requestRefresh(this);
                refreshSegmentStates();
                toast("已切换为：" + mode.getLabel());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < OverlayPrefs.DisplayMode.values().length - 1) {
                lp.rightMargin = dp(6);
            }
            modeRow.addView(btn, lp);
            modeButtons.add(btn);
        }
        card.addView(modeRow);

        TextView themeLabel = createMutedLabel("贴片深浅色主题（若原应用与系统主题不同可手动指定）");
        themeLabel.setPadding(0, dp(14), 0, dp(6));
        card.addView(themeLabel);

        themeButtons.clear();
        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < OverlayPrefs.ThemeMode.values().length; i++) {
            OverlayPrefs.ThemeMode mode = OverlayPrefs.ThemeMode.values()[i];
            Button btn = createSegmentButton(mode.getLabel());
            btn.setTag(mode);
            btn.setOnClickListener(v -> {
                prefs.setThemeMode(mode);
                AntigravityOverlayService.notifyConfigChanged();
                refreshSegmentStates();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < OverlayPrefs.ThemeMode.values().length - 1) {
                lp.rightMargin = dp(6);
            }
            themeRow.addView(btn, lp);
            themeButtons.add(btn);
        }
        card.addView(themeRow);

        View divider = new View(this);
        divider.setBackgroundColor(colorCardBorder);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        divLp.topMargin = dp(14);
        divLp.bottomMargin = dp(10);
        card.addView(divider, divLp);

        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView swTitle = new TextView(this);
        swTitle.setText("漏词采集模式");
        swTitle.setTextColor(colorTextPrimary);
        swTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        swTitle.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(swTitle);
        TextView swDesc = new TextView(this);
        swDesc.setText("浏览时自动收集未翻译的界面英文和技能说明（最长 120 字符，跳过 /命令名 与代码）");
        swDesc.setTextColor(colorTextSecondary);
        swDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        textCol.addView(swDesc);
        switchRow.addView(textCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        collectSwitch = new Switch(this);
        switchRow.addView(collectSwitch);
        card.addView(switchRow);

        return card;
    }

    private View buildUnmatchedCard() {
        LinearLayout card = createCard();
        card.addView(createSectionTitle("已采集漏词（交给 AI 批量翻译）"));

        TextView guide = createMutedLabel(
                "不懂英文无需手动翻译：① 复制 AI 翻译指令发给 Antigravity → ② 复制 AI 回复的 JSON 后一键导入合并。");
        card.addView(guide);

        unmatchedCountView = new TextView(this);
        unmatchedCountView.setTextColor(colorTextSecondary);
        unmatchedCountView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        unmatchedCountView.setPadding(0, 0, 0, dp(10));
        card.addView(unmatchedCountView);

        LinearLayout step1Row = new LinearLayout(this);
        step1Row.setOrientation(LinearLayout.HORIZONTAL);

        Button copyPromptBtn = createPrimaryButton("① 复制 AI 翻译指令");
        copyPromptBtn.setOnClickListener(v -> copyAiPrompt(false));
        step1Row.addView(copyPromptBtn, weightedParams(1f, 8));

        Button copyAndOpenBtn = createOutlineButton("复制并去 Antigravity");
        copyAndOpenBtn.setOnClickListener(v -> copyAiPrompt(true));
        step1Row.addView(copyAndOpenBtn, weightedParams(1f, 0));
        card.addView(step1Row);

        Button importClipBtn = createPrimaryButton("② 从剪贴板一键导入词库");
        LinearLayout.LayoutParams importLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        importLp.topMargin = dp(8);
        importClipBtn.setOnClickListener(v -> importFromClipboard());
        card.addView(importClipBtn, importLp);

        LinearLayout subActions = new LinearLayout(this);
        subActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(8);
        subActions.setLayoutParams(subLp);

        Button exportTplBtn = createOutlineButton("导出待填文件");
        exportTplBtn.setOnClickListener(v -> launchCreateJson(
                REQ_EXPORT_UNMATCHED, "antigravity_unmatched_terms.json"));
        subActions.addView(exportTplBtn, weightedParams(1f, 8));

        Button clearBtn = createOutlineButton("清空清单");
        clearBtn.setOnClickListener(v -> confirmClearUnmatched());
        subActions.addView(clearBtn, weightedParams(0.8f, 0));
        card.addView(subActions);

        unmatchedListContainer = new LinearLayout(this);
        unmatchedListContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        listLp.topMargin = dp(10);
        unmatchedListContainer.setLayoutParams(listLp);
        card.addView(unmatchedListContainer);

        return card;
    }

    private View buildGlossaryCard() {
        LinearLayout card = createCard();
        card.addView(createSectionTitle("离线精准词库管理"));

        statsView = new TextView(this);
        statsView.setTextColor(colorTextSecondary);
        statsView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        statsView.setPadding(0, 0, 0, dp(12));
        card.addView(statsView);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        Button browseBtn = createPrimaryButton("搜索与浏览词库");
        browseBtn.setOnClickListener(v -> showGlossaryBrowserDialog());
        row1.addView(browseBtn, weightedParams(1.2f, 8));

        Button addBtn = createOutlineButton("手动新增");
        addBtn.setOnClickListener(v -> showEditEntryDialog("", "", false));
        row1.addView(addBtn, weightedParams(0.8f, 0));
        card.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams row2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        row2Lp.topMargin = dp(8);
        row2.setLayoutParams(row2Lp);

        Button importBtn = createOutlineButton("导入 JSON");
        importBtn.setOnClickListener(v -> launchOpenJson(REQ_IMPORT_GLOSSARY));
        row2.addView(importBtn, weightedParams(1f, 6));

        Button exportBtn = createOutlineButton("导出备份");
        exportBtn.setOnClickListener(v -> launchCreateJson(
                REQ_EXPORT_GLOSSARY, "antigravity_glossary_zh_cn_backup.json"));
        row2.addView(exportBtn, weightedParams(1f, 6));

        Button resetBtn = createOutlineButton("重置覆盖");
        resetBtn.setOnClickListener(v -> confirmResetUserGlossary());
        row2.addView(resetBtn, weightedParams(1f, 0));
        card.addView(row2);

        return card;
    }

    private View buildHelpCard() {
        LinearLayout card = createCard();
        card.addView(createSectionTitle("使用提示"));

        TextView help = new TextView(this);
        help.setTextColor(colorTextSecondary);
        help.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.6f);
        help.setLineSpacing(dp(3), 1.0f);
        help.setText(
                "1. 快捷开关：开启上方「通知栏常驻快捷开关」后，左滑通知栏即可免切 App 秒暂停/恢复/切对照/开采集；也可点击「一键添加到控制中心磁贴」在右滑控制中心一键开关。\n"
                        + "2. 无缝升级：v1.1.0 与旧版使用相同签名，覆盖安装后无需卸载、无需重解受限设置。\n"
                        + "3. 遇到新版英文：开采集逛一遍页面 → 点「复制并去 Antigravity」发送 → 复制 AI 回复的 JSON → 回助手点「从剪贴板一键导入词库」。\n"
                        + "4. 隐私说明：本应用仍为 0 网络权限，所有词库、采集数据与通知控制全部仅在本机离线运行。");
        card.addView(help);
        return card;
    }

    private void refreshState() {
        boolean enabled = OverlayPrefs.isAccessibilityServiceEnabled(this);
        boolean running = AntigravityOverlayService.isServiceRunning();

        if (running) {
            statusTitle.setText("● 无障碍汉化服务运行中");
            statusTitle.setTextColor(colorSuccessText);
            statusDesc.setText("打开 Google Antigravity 原版 App 即可自动生效，切离后自动隐藏。");
            statusDesc.setTextColor(colorSuccessText);
            statusCard.setBackground(roundBg(colorSuccessBg, 14, colorSuccessText, 0));
        } else if (enabled) {
            statusTitle.setText("● 服务已启用，正在连接系统...");
            statusTitle.setTextColor(colorWarnText);
            statusDesc.setText("如长时间未连接，请在系统无障碍设置中关闭再重新开启本服务。");
            statusDesc.setTextColor(colorWarnText);
            statusCard.setBackground(roundBg(colorWarnBg, 14, colorWarnText, 0));
        } else {
            statusTitle.setText("○ 无障碍汉化服务尚未开启");
            statusTitle.setTextColor(colorWarnText);
            statusDesc.setText("请先解除受限设置（如需），并在系统无障碍设置中启用「反重力汉化助手」。");
            statusDesc.setTextColor(colorWarnText);
            statusCard.setBackground(roundBg(colorWarnBg, 14, colorWarnText, 0));
        }

        refreshNotifSwitch();
        refreshSegmentStates();

        collectSwitch.setOnCheckedChangeListener(null);
        collectSwitch.setChecked(prefs.isCollectUnmatched());
        collectSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setCollectUnmatched(isChecked);
            AntigravityOverlayService.notifyConfigChanged();
            QuickControlNotification.sync(this);
        });

        DictionaryEngine engine = store.getEngine();
        statsView.setText(String.format(
                Locale.CHINA,
                "内置词条：%d 条  ·  自定义覆盖/AI 导入：%d 条  ·  正则模板：%d 条",
                engine.getBuiltInCount(),
                engine.getUserCount(),
                engine.getTemplateCount()));

        refreshUnmatchedList();
    }

    private void refreshNotifSwitch() {
        boolean checked = prefs.isNotificationControlEnabled()
                && QuickControlNotification.hasNotificationPermission(this);
        notifControlSwitch.setOnCheckedChangeListener(null);
        notifControlSwitch.setChecked(checked);
        notifControlSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                if (!QuickControlNotification.hasNotificationPermission(this)) {
                    prefs.setNotificationControlEnabled(true);
                    requestPermissions(
                            new String[]{Manifest.permission.POST_NOTIFICATIONS},
                            REQ_POST_NOTIF);
                } else {
                    prefs.setNotificationControlEnabled(true);
                    QuickControlNotification.sync(this);
                    toast("已开启通知栏常驻快捷开关");
                }
            } else {
                prefs.setNotificationControlEnabled(false);
                QuickControlNotification.cancel(this);
                toast("已关闭通知栏快捷开关卡片");
            }
        });
    }

    private void refreshSegmentStates() {
        OverlayPrefs.DisplayMode activeMode = prefs.getDisplayMode();
        for (Button btn : modeButtons) {
            styleSegmentButton(btn, btn.getTag() == activeMode);
        }
        OverlayPrefs.ThemeMode activeTheme = prefs.getThemeMode();
        for (Button btn : themeButtons) {
            styleSegmentButton(btn, btn.getTag() == activeTheme);
        }
    }

    private void refreshUnmatchedList() {
        unmatchedListContainer.removeAllViews();
        List<String> items = store.getCollector().getCandidates();
        unmatchedCountView.setText(items.isEmpty()
                ? "当前暂无待译漏词。可从通知栏或上方打开「漏词采集模式」逛一遍界面。"
                : String.format(Locale.CHINA, "已收录 %d 条待译漏词（点「① 复制 AI 翻译指令」批量处理；点单条可忽略噪声）：", items.size()));

        int maxShown = Math.min(items.size(), 50);
        for (int i = 0; i < maxShown; i++) {
            final String term = items.get(i);
            TextView row = new TextView(this);
            row.setText(term);
            row.setTextColor(colorTextPrimary);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            row.setPadding(dp(12), dp(9), dp(12), dp(9));
            row.setBackground(roundBg(isDarkUi ? Color.parseColor("#242A35") : Color.parseColor("#F1F5F9"),
                    10, colorCardBorder, 1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            row.setLayoutParams(lp);
            row.setOnClickListener(v -> showUnmatchedActionDialog(term));
            unmatchedListContainer.addView(row);
        }
        if (items.size() > maxShown) {
            TextView more = new TextView(this);
            more.setText("还有 " + (items.size() - maxShown) + " 条未展开，点击上方「① 复制 AI 翻译指令」会包含全部词条。");
            more.setTextColor(colorTextSecondary);
            more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            more.setPadding(0, dp(4), 0, 0);
            unmatchedListContainer.addView(more);
        }
    }

    private void showUnmatchedActionDialog(String term) {
        new AlertDialog.Builder(this)
                .setTitle("处理此项漏词")
                .setMessage(term + "\n\n大多数情况下无需手动操作，直接点上方「① 复制 AI 翻译指令」交给 AI 批量过滤并翻译即可。")
                .setPositiveButton("忽略此项（非界面噪声）", (d, w) -> {
                    store.getCollector().ignore(term);
                    store.saveCollector();
                    refreshUnmatchedList();
                    QuickControlNotification.sync(this);
                    toast("已忽略，后续不再采集");
                })
                .setNeutralButton("仅删除", (d, w) -> {
                    store.getCollector().remove(term);
                    store.saveCollector();
                    refreshUnmatchedList();
                    QuickControlNotification.sync(this);
                })
                .setNegativeButton("手动填译文（高级）", (d, w) -> showEditEntryDialog(term, "", true))
                .show();
    }

    private void copyAiPrompt(boolean openAntigravity) {
        List<String> items = store.getCollector().getCandidates();
        if (items.isEmpty()) {
            toast("当前还没有采集到漏词，请先打开「漏词采集模式」逛一遍原应用");
            return;
        }
        String prompt = store.getCollector().buildAiPrompt();
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null) {
            toast("无法访问系统剪贴板");
            return;
        }
        cm.setPrimaryClip(ClipData.newPlainText("Antigravity AI翻译指令", prompt));
        toast("已复制 " + items.size() + " 条漏词的 AI 翻译指令");

        if (openAntigravity) {
            Intent launch = getPackageManager().getLaunchIntentForPackage(OverlayPrefs.TARGET_PACKAGE);
            if (launch != null) {
                try {
                    startActivity(launch);
                } catch (RuntimeException e) {
                    toast("已复制指令，请手动切换到 Antigravity 粘贴发送");
                }
            } else {
                toast("已复制指令，请手动打开 Google Antigravity 粘贴发送");
            }
        }
    }

    private void importFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            toast("剪贴板为空，请先复制 AI 回复的 JSON 内容");
            return;
        }
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            toast("剪贴板中没有文本内容");
            return;
        }
        CharSequence rawCs = clip.getItemAt(0).coerceToText(this);
        String rawText = rawCs == null ? "" : rawCs.toString();
        final String extractedJson;
        final GlossaryData parsed;
        try {
            extractedJson = GlossaryJsonCodec.extractJsonObject(rawText);
            parsed = GlossaryJsonCodec.parseGlossary(extractedJson);
        } catch (RuntimeException e) {
            toast("解析失败：" + e.getMessage());
            return;
        }
        if (parsed.getExact().isEmpty()) {
            toast("未检测到有效词条，请确认复制了包含 {\"exact\": {...}} 的回复");
            return;
        }

        StringBuilder preview = new StringBuilder();
        preview.append("共识别到 ").append(parsed.getExact().size()).append(" 条翻译词条，预览前几项：\n\n");
        int shown = 0;
        for (Map.Entry<String, String> entry : parsed.getExact().entrySet()) {
            if (shown >= 6) {
                preview.append("... 其余 ").append(parsed.getExact().size() - shown).append(" 条\n");
                break;
            }
            preview.append("• ").append(entry.getKey()).append("  →  ").append(entry.getValue()).append('\n');
            shown++;
        }

        new AlertDialog.Builder(this)
                .setTitle("确认合并导入词库")
                .setMessage(preview.toString().trim())
                .setPositiveButton("一键合并并生效", (d, w) -> {
                    int count = store.importGlossaryJson(extractedJson, true);
                    refreshState();
                    QuickControlNotification.sync(this);
                    toast("导入成功！已合并 " + count + " 条译文并即时生效");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showEditEntryDialog(String initialEn, String initialZh, boolean fromUnmatched) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(12), dp(20), dp(4));

        EditText enInput = new EditText(this);
        enInput.setHint("英文原文（例如：Review Changes）");
        enInput.setText(initialEn);
        enInput.setSingleLine(true);
        layout.addView(enInput);

        EditText zhInput = new EditText(this);
        zhInput.setHint("简体中文译文（例如：审查更改）");
        zhInput.setText(initialZh);
        zhInput.setSingleLine(true);
        LinearLayout.LayoutParams zhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        zhLp.topMargin = dp(10);
        layout.addView(zhInput, zhLp);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(fromUnmatched ? "手动补充翻译（高级）" : (initialEn.isEmpty() ? "新增词条" : "编辑/覆盖词条"))
                .setView(layout)
                .setPositiveButton("保存并生效", (d, w) -> {
                    String en = enInput.getText().toString().trim();
                    String zh = zhInput.getText().toString().trim();
                    if (TextUtils.isEmpty(en) || TextUtils.isEmpty(zh)) {
                        toast("英文原文与中文译文均不能为空");
                        return;
                    }
                    store.upsertUserEntry(en, zh);
                    refreshState();
                    QuickControlNotification.sync(this);
                    toast("已保存：" + en + " → " + zh);
                })
                .setNegativeButton("取消", null);

        if (!initialEn.isEmpty() && store.getEngine().isUserOverride(initialEn)) {
            builder.setNeutralButton("删除覆盖", (d, w) -> {
                store.removeUserEntry(initialEn);
                refreshState();
                toast("已移除自定义覆盖");
            });
        }
        builder.show();
    }

    private void showGlossaryBrowserDialog() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(12), dp(16), dp(8));

        EditText searchInput = new EditText(this);
        searchInput.setHint("输入英文或中文关键词筛选...");
        searchInput.setSingleLine(true);
        container.addView(searchInput);

        ListView listView = new ListView(this);
        LinearLayout.LayoutParams lvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(340));
        lvLp.topMargin = dp(8);
        container.addView(listView, lvLp);

        DictionaryEngine engine = store.getEngine();
        LinkedHashMap<String, String> merged = engine.getMergedDisplayEntries();
        List<Map.Entry<String, String>> allEntries = new ArrayList<>(merged.entrySet());
        List<Map.Entry<String, String>> filtered = new ArrayList<>(allEntries);
        List<String> displayRows = new ArrayList<>();
        for (Map.Entry<String, String> e : filtered) {
            String tag = engine.isUserOverride(e.getKey()) ? " [自定义]" : "";
            displayRows.add(e.getKey() + "  →  " + e.getValue() + tag);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_list_item_1, displayRows);
        listView.setAdapter(adapter);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("浏览词库（共 " + allEntries.size() + " 条，点击编辑）")
                .setView(container)
                .setNegativeButton("关闭", null)
                .create();

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                filtered.clear();
                displayRows.clear();
                for (Map.Entry<String, String> e : allEntries) {
                    if (q.isEmpty()
                            || e.getKey().toLowerCase(Locale.ROOT).contains(q)
                            || e.getValue().toLowerCase(Locale.ROOT).contains(q)) {
                        filtered.add(e);
                        String tag = engine.isUserOverride(e.getKey()) ? " [自定义]" : "";
                        displayRows.add(e.getKey() + "  →  " + e.getValue() + tag);
                    }
                }
                adapter.notifyDataSetChanged();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < filtered.size()) {
                Map.Entry<String, String> selected = filtered.get(position);
                dialog.dismiss();
                showEditEntryDialog(selected.getKey(), selected.getValue(), false);
            }
        });

        dialog.show();
    }

    private void confirmClearUnmatched() {
        if (store.getCollector().size() == 0) {
            toast("漏词清单已为空");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("清空漏词清单")
                .setMessage("确认清空所有已采集的漏词记录？（不会删除已导入或已保存的正式词条）")
                .setPositiveButton("清空", (d, w) -> {
                    store.getCollector().clearCandidates();
                    store.saveCollector();
                    refreshUnmatchedList();
                    QuickControlNotification.sync(this);
                    toast("已清空漏词清单");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmResetUserGlossary() {
        if (store.getEngine().getUserCount() == 0) {
            toast("当前没有自定义或 AI 导入词条");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("重置自定义词库")
                .setMessage("将移除全部自定义及 AI 导入词条，仅保留内置词库。")
                .setPositiveButton("重置", (d, w) -> {
                    store.resetUserGlossary();
                    refreshState();
                    toast("已恢复内置默认词库");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void launchOpenJson(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain"});
        try {
            startActivityForResult(intent, requestCode);
        } catch (RuntimeException e) {
            toast("系统文件选择器不可用");
        }
    }

    private void launchCreateJson(int requestCode, String defaultName) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, defaultName);
        try {
            startActivityForResult(intent, requestCode);
        } catch (RuntimeException e) {
            toast("系统文件保存器不可用");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        if (requestCode == REQ_IMPORT_GLOSSARY) {
            handleImportGlossary(uri);
        } else if (requestCode == REQ_EXPORT_GLOSSARY) {
            writeUriText(uri, store.exportMergedGlossaryJson(), "词库备份已导出");
        } else if (requestCode == REQ_EXPORT_UNMATCHED) {
            writeUriText(uri, store.exportUnmatchedTemplateJson(), "待填漏词模板已导出");
        }
    }

    private void handleImportGlossary(Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) {
                toast("读取文件失败");
                return;
            }
            String json = GlossaryStore.readStream(is);
            new AlertDialog.Builder(this)
                    .setTitle("选择导入方式")
                    .setMessage("「合并导入」会保留现有自定义词条并覆盖同名项；「覆盖导入」会替换当前全部自定义词条。")
                    .setPositiveButton("合并导入", (d, w) -> runImport(json, true))
                    .setNeutralButton("覆盖导入", (d, w) -> runImport(json, false))
                    .setNegativeButton("取消", null)
                    .show();
        } catch (IOException | RuntimeException e) {
            toast("导入失败：" + e.getMessage());
        }
    }

    private void runImport(String json, boolean merge) {
        try {
            int count = store.importGlossaryJson(json, merge);
            refreshState();
            QuickControlNotification.sync(this);
            toast("导入成功，共更新 " + count + " 条精确词条");
        } catch (RuntimeException e) {
            toast("JSON 解析失败：" + e.getMessage());
        }
    }

    private void writeUriText(Uri uri, String content, String successMsg) {
        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
            if (os == null) {
                toast("写入文件失败");
                return;
            }
            os.write(content.getBytes(StandardCharsets.UTF_8));
            os.flush();
            toast(successMsg);
        } catch (IOException | RuntimeException e) {
            toast("导出失败：" + e.getMessage());
        }
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(roundBg(colorCard, 14, colorCardBorder, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView createSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(colorTextPrimary);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(6));
        return tv;
    }

    private TextView createMutedLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(colorTextSecondary);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        tv.setPadding(0, 0, 0, dp(6));
        return tv;
    }

    private Button createPrimaryButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setTextColor(Color.WHITE);
        btn.setMinHeight(dp(42));
        btn.setMinimumHeight(dp(42));
        btn.setBackground(roundBg(colorAccent, 10, Color.TRANSPARENT, 0));
        return btn;
    }

    private Button createOutlineButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        btn.setTextColor(colorTextPrimary);
        btn.setMinHeight(dp(42));
        btn.setMinimumHeight(dp(42));
        btn.setBackground(roundBg(isDarkUi ? Color.parseColor("#232833") : Color.parseColor("#F8FAFC"),
                10, colorCardBorder, 1));
        return btn;
    }

    private Button createSegmentButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btn.setMinHeight(dp(38));
        btn.setMinimumHeight(dp(38));
        btn.setPadding(dp(4), dp(4), dp(4), dp(4));
        return btn;
    }

    private void styleSegmentButton(Button btn, boolean selected) {
        if (selected) {
            btn.setTextColor(Color.WHITE);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setBackground(roundBg(colorAccent, 10, Color.TRANSPARENT, 0));
        } else {
            btn.setTextColor(colorTextPrimary);
            btn.setTypeface(Typeface.DEFAULT);
            btn.setBackground(roundBg(isDarkUi ? Color.parseColor("#232833") : Color.parseColor("#F1F5F9"),
                    10, colorCardBorder, 1));
        }
    }

    private GradientDrawable roundBg(int fillColor, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0 && strokeColor != Color.TRANSPARENT) {
            gd.setStroke(dp(strokeDp), strokeColor);
        }
        return gd;
    }

    private LinearLayout.LayoutParams weightedParams(float weight, int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        if (rightMarginDp > 0) {
            lp.rightMargin = dp(rightMarginDp);
        }
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
