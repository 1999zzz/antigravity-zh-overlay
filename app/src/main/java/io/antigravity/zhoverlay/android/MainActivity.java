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
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.antigravity.zhoverlay.R;
import io.antigravity.zhoverlay.core.DictionaryEngine;
import io.antigravity.zhoverlay.core.GlossaryData;
import io.antigravity.zhoverlay.core.GlossaryJsonCodec;

/**
 * 反重力汉化助手 v1.3.0 主界面（建筑纸墨极简风 · Porcelain & Ink）。
 * 三栏底部导航清晰分流：
 * - Tab 0「控制」：服务状态与一键启停、呈现/主题/字号统一分段条、通知栏与控制中心磁贴；
 * - Tab 1「AI 补词」：采集开关、2 步剪贴板 AI 批量翻译闭环与待译漏词清单；
 * - Tab 2「词库」：顶部 tabular-nums 统计条、全屏可搜索 60fps 复用双语列表与右上角收纳菜单。
 */
public final class MainActivity extends Activity {
    private static final int REQ_IMPORT_GLOSSARY = 1001;
    private static final int REQ_EXPORT_GLOSSARY = 1002;
    private static final int REQ_EXPORT_UNMATCHED = 1003;
    private static final int REQ_POST_NOTIF = 1004;

    private static final int TAB_CONTROL = 0;
    private static final int TAB_AI = 1;
    private static final int TAB_GLOSSARY = 2;
    private static final String STATE_ACTIVE_TAB = "active_tab";
    private static final String STATE_SEARCH_QUERY = "search_query";
    private static final String STATE_ONLY_USER = "only_user";

    private OverlayPrefs prefs;
    private GlossaryStore store;
    private UiTheme theme;

    private int activeTab = TAB_CONTROL;
    private String searchQuery = "";
    private boolean onlyUserFilter = false;
    private boolean showingCrashView = false;
    private boolean bypassSavedCrashOnce = false;

    // 顶栏与底栏引用
    private LinearLayout topBar;
    private TextView topBarTitle;
    private ImageView topAddBtn;
    private ImageView topMoreBtn;
    private FrameLayout contentFrame;
    private LinearLayout bottomNav;
    private final View[] tabPages = new View[3];
    private final LinearLayout[] navItems = new LinearLayout[3];
    private final ImageView[] navIcons = new ImageView[3];
    private final View[] navIconPills = new View[3];
    private final TextView[] navLabels = new TextView[3];

    // Tab 0「控制」引用
    private LinearLayout statusPanel;
    private View statusDot;
    private TextView statusHeadline;
    private TextView statusDesc;
    private TextView statusPrimaryBtn;
    private TextView statusSecondaryLink;
    private UiKit.SegmentedControl modeControl;
    private UiKit.SegmentedControl themeControl;
    private UiKit.SegmentedControl fontScaleControl;
    private Switch notifControlSwitch;

    // Tab 1「AI 补词」引用
    private Switch collectSwitch;
    private TextView aiSummaryText;
    private TextView aiPrimaryBtn;
    private TextView aiSecondaryLeft;
    private TextView aiSecondaryRight;
    private LinearLayout unmatchedPanel;

    // Tab 2「词库」引用
    private TextView statBuiltInValue;
    private TextView statUserValue;
    private TextView statTemplateValue;
    private EditText glossarySearchInput;
    private TextView glossarySearchClear;
    private UiKit.SegmentedControl glossaryFilterControl;
    private ListView glossaryListView;
    private GlossaryAdapter glossaryAdapter;
    private TextView glossaryEmptyView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashDiagnostics.installGlobalHandler(this);
        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getInt(STATE_ACTIVE_TAB, TAB_CONTROL);
            searchQuery = savedInstanceState.getString(STATE_SEARCH_QUERY, "");
            if (searchQuery == null) {
                searchQuery = "";
            }
            onlyUserFilter = savedInstanceState.getBoolean(STATE_ONLY_USER, false);
        }
        String savedCrash = bypassSavedCrashOnce ? null : CrashDiagnostics.readLastCrash(this);
        if (savedCrash != null) {
            showCrashRecoveryView(savedCrash, true);
            return;
        }
        try {
            prefs = new OverlayPrefs(this);
            store = GlossaryStore.getInstance(this);
            rebuildUi();
        } catch (Throwable t) {
            String report = CrashDiagnostics.recordCrash(this, "MainActivity.onCreate", t);
            showCrashRecoveryView(report, false);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_ACTIVE_TAB, activeTab);
        outState.putString(STATE_SEARCH_QUERY, searchQuery);
        outState.putBoolean(STATE_ONLY_USER, onlyUserFilter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (showingCrashView) {
            return;
        }
        try {
            if (prefs == null) {
                prefs = new OverlayPrefs(this);
            }
            if (store == null) {
                store = GlossaryStore.getInstance(this);
            }
            store.reloadAll();
            refreshAllState();
            QuickControlNotification.sync(this);
            OverlayQuickTileService.requestRefresh(this);
        } catch (Throwable t) {
            String report = CrashDiagnostics.recordCrash(this, "MainActivity.onResume", t);
            showCrashRecoveryView(report, false);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (showingCrashView) {
            return;
        }
        try {
            rebuildUi();
            refreshAllState();
        } catch (Throwable t) {
            String report = CrashDiagnostics.recordCrash(this, "MainActivity.onConfigurationChanged", t);
            showCrashRecoveryView(report, false);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIF) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            prefs.setNotificationControlEnabled(granted);
            if (granted) {
                QuickControlNotification.sync(this);
                toast("已开启通知栏常驻开关");
            } else {
                toast("未授予通知权限，仍可使用控制中心磁贴");
            }
            refreshNotifSwitch();
        }
    }

    private void rebuildUi() {
        showingCrashView = false;
        theme = UiTheme.from(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.bgCanvas);

        topBar = buildTopBar();
        root.addView(topBar);

        contentFrame = new FrameLayout(this);
        tabPages[TAB_CONTROL] = buildControlTab();
        tabPages[TAB_AI] = buildAiTab();
        tabPages[TAB_GLOSSARY] = buildGlossaryTab();
        for (View page : tabPages) {
            contentFrame.addView(page, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        root.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View navDivider = new View(this);
        navDivider.setBackgroundColor(theme.hairline);
        root.addView(navDivider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(theme.density))));

        bottomNav = buildBottomNav();
        root.addView(bottomNav);

        // Edge-to-Edge Insets：顶栏避开状态栏，底栏避开手势条。
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            try {
                Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                topBar.setPadding(
                        theme.dp(20) + sys.left,
                        theme.dp(8) + sys.top,
                        theme.dp(10) + sys.right,
                        theme.dp(8));
                bottomNav.setPadding(
                        theme.dp(8) + sys.left,
                        theme.dp(8),
                        theme.dp(8) + sys.right,
                        theme.dp(8) + sys.bottom);
                contentFrame.setPadding(sys.left, 0, sys.right, 0);
            } catch (Throwable ignored) {
                // 避免个别 ROM 窗口 Insets 回调异常导致崩溃。
            }
            return insets;
        });

        setContentView(root);
        // 延迟至 DecorView 挂载完成后再设置状态栏/导航栏明暗图标，避免启动期异常。
        root.post(() -> theme.applySystemBarAppearance(MainActivity.this));
        selectTab(activeTab);
    }

    private LinearLayout buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(theme.bgCanvas);
        bar.setMinimumHeight(theme.dp(60));
        bar.setPadding(theme.dp(20), theme.dp(8), theme.dp(10), theme.dp(8));

        topBarTitle = UiKit.displayTitle(this, theme, "反重力汉化");
        bar.addView(topBarTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        topAddBtn = UiKit.iconButton(this, theme, R.drawable.ic_add, "新增词条");
        topAddBtn.setOnClickListener(v -> showEditEntryDialog("", "", false));
        bar.addView(topAddBtn);

        topMoreBtn = UiKit.iconButton(this, theme, R.drawable.ic_more, "更多操作");
        topMoreBtn.setOnClickListener(this::showOverflowMenu);
        bar.addView(topMoreBtn);
        return bar;
    }

    private LinearLayout buildBottomNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(theme.bgSurface);
        nav.setPadding(theme.dp(8), theme.dp(8), theme.dp(8), theme.dp(8));

        int[] iconRes = {R.drawable.ic_nav_control, R.drawable.ic_nav_ai, R.drawable.ic_nav_glossary};
        String[] labels = {"控制", "AI 补词", "词库"};

        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(theme.dp(56));
            item.setClickable(true);
            item.setFocusable(true);
            item.setBackground(UiKit.rippleRounded(
                    Color.TRANSPARENT, theme.rippleOnSurface, theme.dp(14), Color.TRANSPARENT, 0));
            item.setOnClickListener(v -> selectTab(tabIdx));

            FrameLayout pill = new FrameLayout(this);
            LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                    theme.dp(52), theme.dp(30));
            pillLp.bottomMargin = theme.dp(3);
            pill.setLayoutParams(pillLp);

            ImageView icon = new ImageView(this);
            UiKit.safeSetImageResource(icon, iconRes[i]);
            int iconSize = theme.dp(20);
            FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(iconSize, iconSize);
            iconLp.gravity = Gravity.CENTER;
            pill.addView(icon, iconLp);

            TextView label = UiKit.text(this, labels[i], UiTheme.SP_CAPTION, theme.textSecondary, false, true);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);

            item.addView(pill);
            item.addView(label);
            nav.addView(item, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            navItems[i] = item;
            navIconPills[i] = pill;
            navIcons[i] = icon;
            navLabels[i] = label;
        }
        return nav;
    }

    private void selectTab(int tabIdx) {
        activeTab = tabIdx;
        for (int i = 0; i < 3; i++) {
            boolean selected = (i == tabIdx);
            tabPages[i].setVisibility(selected ? View.VISIBLE : View.GONE);
            navIconPills[i].setBackground(selected
                    ? UiKit.roundedShape(theme.bgMuted, theme.dp(15), Color.TRANSPARENT, 0)
                    : null);
            navIcons[i].setColorFilter(selected ? theme.textPrimary : theme.textSecondary);
            navLabels[i].setTextColor(selected ? theme.textPrimary : theme.textSecondary);
            navLabels[i].setTypeface(selected
                    ? UiKit.mediumTypeface()
                    : UiKit.regularTypeface());
        }

        if (tabIdx == TAB_CONTROL) {
            topBarTitle.setText("反重力汉化");
            topAddBtn.setVisibility(View.GONE);
        } else if (tabIdx == TAB_AI) {
            topBarTitle.setText("AI 补词");
            topAddBtn.setVisibility(View.GONE);
        } else {
            topBarTitle.setText("离线词库");
            topAddBtn.setVisibility(View.VISIBLE);
        }
    }

    // ==================== Tab 0: 控制 ====================

    private View buildControlTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(theme.dp(20), theme.dp(6), theme.dp(20), theme.dp(20));

        // 1. 状态主面板（单一主操作 CTA）
        statusPanel = UiKit.surfacePanel(this, theme);
        statusPanel.setPadding(theme.dp(18), theme.dp(18), theme.dp(18), theme.dp(16));

        LinearLayout statusHeaderRow = new LinearLayout(this);
        statusHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        statusHeaderRow.setGravity(Gravity.CENTER_VERTICAL);

        statusDot = UiKit.statusDot(this, theme, theme.warnDot);
        statusHeaderRow.addView(statusDot);

        statusHeadline = UiKit.text(this, "检查服务状态...", UiTheme.SP_HEADING, theme.textPrimary, true, false);
        LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        headLp.leftMargin = theme.dp(10);
        statusHeaderRow.addView(statusHeadline, headLp);

        TextView metaText = UiKit.text(this, "离线 · v1.4.0", UiTheme.SP_CAPTION, theme.textSecondary, false, true);
        statusHeaderRow.addView(metaText);
        statusPanel.addView(statusHeaderRow);

        statusDesc = UiKit.text(this, "", UiTheme.SP_BODY, theme.textSecondary, false, false);
        statusDesc.setLineSpacing(theme.dp(3), 1.0f);
        statusDesc.setPadding(0, theme.dp(8), 0, theme.dp(16));
        statusPanel.addView(statusDesc);

        statusPrimaryBtn = UiKit.primaryButton(this, theme, "前往开启无障碍服务");
        statusPanel.addView(statusPrimaryBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        statusSecondaryLink = UiKit.ghostTextButton(this, theme, "无法开启？前往解除受限设置");
        LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        secLp.topMargin = theme.dp(4);
        statusSecondaryLink.setOnClickListener(v -> openAppDetailsForRestrictedSettings());
        statusPanel.addView(statusSecondaryLink, secLp);

        container.addView(statusPanel);

        // 2. 显示调节面板（无嵌套卡片，1px 细线分隔）
        LinearLayout displayPanel = UiKit.surfacePanel(this, theme);
        displayPanel.addView(buildControlSegmentBlock(
                "呈现方式",
                Arrays.asList("原地覆盖", "对照标签", "已暂停"),
                prefs.getDisplayMode().ordinal(),
                idx -> {
                    OverlayPrefs.DisplayMode mode = OverlayPrefs.DisplayMode.values()[idx];
                    prefs.setDisplayMode(mode);
                    AntigravityOverlayService.notifyConfigChanged();
                    QuickControlNotification.sync(this);
                    OverlayQuickTileService.requestRefresh(this);
                    refreshControlTab();
                },
                ctrl -> modeControl = ctrl));
        displayPanel.addView(UiKit.hairline(this, theme, 18));

        displayPanel.addView(buildControlSegmentBlock(
                "贴片主题",
                Arrays.asList("跟随系统", "强制深色", "强制浅色"),
                prefs.getThemeMode().ordinal(),
                idx -> {
                    prefs.setThemeMode(OverlayPrefs.ThemeMode.values()[idx]);
                    AntigravityOverlayService.notifyConfigChanged();
                    themeControl.setActiveIndex(idx);
                },
                ctrl -> themeControl = ctrl));
        displayPanel.addView(UiKit.hairline(this, theme, 18));

        displayPanel.addView(buildControlSegmentBlock(
                "贴片字号",
                Arrays.asList("紧凑", "标准", "偏大"),
                prefs.getFontScale().ordinal(),
                idx -> {
                    OverlayPrefs.FontScale scale = OverlayPrefs.FontScale.values()[idx];
                    prefs.setFontScale(scale);
                    AntigravityOverlayService.notifyConfigChanged();
                    fontScaleControl.setActiveIndex(idx);
                    toast("贴片字号已设为：" + scale.getLabel());
                },
                ctrl -> fontScaleControl = ctrl));

        container.addView(displayPanel);

        // 3. 快捷入口面板
        LinearLayout quickPanel = UiKit.surfacePanel(this, theme);
        notifControlSwitch = new Switch(this);
        quickPanel.addView(UiKit.settingSwitchRow(
                this,
                theme,
                "通知栏常驻开关",
                "通知栏大按钮一键暂停/恢复与采集，无需切回助手",
                notifControlSwitch));
        quickPanel.addView(UiKit.hairline(this, theme, 18));
        quickPanel.addView(UiKit.settingActionRow(
                this,
                theme,
                "添加到控制中心磁贴",
                "右滑控制中心一键开启或暂停汉化",
                this::requestAddQuickTile));
        container.addView(quickPanel);

        scroll.addView(container);
        return scroll;
    }

    private LinearLayout buildControlSegmentBlock(
            String label,
            List<String> options,
            int activeIdx,
            java.util.function.IntConsumer onSelect,
            java.util.function.Consumer<UiKit.SegmentedControl> holder) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(theme.dp(18), theme.dp(14), theme.dp(18), theme.dp(14));

        TextView title = UiKit.text(this, label, UiTheme.SP_BODY, theme.textPrimary, true, false);
        title.setPadding(0, 0, 0, theme.dp(10));
        block.addView(title);

        UiKit.SegmentedControl control = UiKit.segmentedControl(this, theme, options, activeIdx, onSelect);
        holder.accept(control);
        block.addView(control.view, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return block;
    }

    // ==================== Tab 1: AI 补词 ====================

    private View buildAiTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(theme.dp(20), theme.dp(6), theme.dp(20), theme.dp(20));

        // 1. 采集开关
        LinearLayout collectPanel = UiKit.surfacePanel(this, theme);
        collectSwitch = new Switch(this);
        collectPanel.addView(UiKit.settingSwitchRow(
                this,
                theme,
                "漏词采集模式",
                "浏览时自动捕获未译 UI 与超长单行说明，跳过 /命令名 与代码",
                collectSwitch));
        container.addView(collectPanel);

        // 2. 2 步剪贴板 AI 闭环主面板
        LinearLayout flowPanel = UiKit.surfacePanel(this, theme);
        flowPanel.setPadding(theme.dp(18), theme.dp(18), theme.dp(18), theme.dp(12));

        flowPanel.addView(UiKit.text(
                this, "两步剪贴板补词", UiTheme.SP_HEADING, theme.textPrimary, true, false));

        aiSummaryText = UiKit.text(this, "", UiTheme.SP_BODY, theme.textSecondary, false, true);
        aiSummaryText.setLineSpacing(theme.dp(3), 1.0f);
        aiSummaryText.setPadding(0, theme.dp(6), 0, theme.dp(16));
        flowPanel.addView(aiSummaryText);

        aiPrimaryBtn = UiKit.primaryButton(this, theme, "从剪贴板一键导入词库");
        flowPanel.addView(aiPrimaryBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout secondaryRow = new LinearLayout(this);
        secondaryRow.setOrientation(LinearLayout.HORIZONTAL);
        secondaryRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams secRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        secRowLp.topMargin = theme.dp(6);
        secondaryRow.setLayoutParams(secRowLp);

        aiSecondaryLeft = UiKit.ghostTextButton(this, theme, "导出待填模板");
        secondaryRow.addView(aiSecondaryLeft, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View midDot = new View(this);
        midDot.setBackgroundColor(theme.hairline);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                Math.max(1, Math.round(theme.density)), theme.dp(16));
        secondaryRow.addView(midDot, divLp);

        aiSecondaryRight = UiKit.ghostTextButton(this, theme, "使用说明");
        secondaryRow.addView(aiSecondaryRight, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        flowPanel.addView(secondaryRow);
        container.addView(flowPanel);

        // 3. 待译漏词清单面板（1px 细线分隔条目，零嵌套卡片）
        unmatchedPanel = UiKit.surfacePanel(this, theme);
        container.addView(unmatchedPanel);

        scroll.addView(container);
        return scroll;
    }

    // ==================== Tab 2: 词库 ====================

    private View buildGlossaryTab() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // 顶部 3 列统计概览（tabular-nums + 1px 细分隔线）
        LinearLayout statsBar = new LinearLayout(this);
        statsBar.setOrientation(LinearLayout.HORIZONTAL);
        statsBar.setBackgroundColor(theme.bgSurface);
        statsBar.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));

        statBuiltInValue = addStatColumn(statsBar, "内置词条");
        statsBar.addView(buildVerticalHairline());
        statUserValue = addStatColumn(statsBar, "自定义 / AI 导入");
        statsBar.addView(buildVerticalHairline());
        statTemplateValue = addStatColumn(statsBar, "正则模板");
        root.addView(statsBar);
        root.addView(UiKit.hairline(this, theme, 0));

        // 搜索栏与「全部 / 仅自定义」筛选条
        LinearLayout filterBlock = new LinearLayout(this);
        filterBlock.setOrientation(LinearLayout.VERTICAL);
        filterBlock.setBackgroundColor(theme.bgSurface);
        filterBlock.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));

        LinearLayout searchBox = new LinearLayout(this);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setMinimumHeight(theme.dp(44));
        searchBox.setPadding(theme.dp(12), 0, theme.dp(6), 0);
        searchBox.setBackground(UiKit.roundedShape(theme.bgMuted, theme.dp(12), Color.TRANSPARENT, 0));

        ImageView searchIcon = new ImageView(this);
        UiKit.safeSetImageResource(searchIcon, R.drawable.ic_search);
        searchIcon.setColorFilter(theme.textSecondary);
        int sIcon = theme.dp(18);
        LinearLayout.LayoutParams sIconLp = new LinearLayout.LayoutParams(sIcon, sIcon);
        sIconLp.rightMargin = theme.dp(8);
        searchBox.addView(searchIcon, sIconLp);

        glossarySearchInput = new EditText(this);
        glossarySearchInput.setHint("搜索英文原文或中文译文");
        glossarySearchInput.setText(searchQuery);
        glossarySearchInput.setTextColor(theme.textPrimary);
        glossarySearchInput.setHintTextColor(theme.textSecondary);
        glossarySearchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, UiTheme.SP_BODY);
        glossarySearchInput.setBackground(null);
        glossarySearchInput.setSingleLine(true);
        glossarySearchInput.setPadding(0, theme.dp(8), 0, theme.dp(8));
        searchBox.addView(glossarySearchInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        glossarySearchClear = UiKit.text(this, "清除", UiTheme.SP_CAPTION, theme.textSecondary, true, false);
        glossarySearchClear.setPadding(theme.dp(10), theme.dp(6), theme.dp(10), theme.dp(6));
        glossarySearchClear.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
        glossarySearchClear.setOnClickListener(v -> glossarySearchInput.setText(""));
        searchBox.addView(glossarySearchClear);

        filterBlock.addView(searchBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        glossaryFilterControl = UiKit.segmentedControl(
                this,
                theme,
                Arrays.asList("全部词条", "仅自定义"),
                onlyUserFilter ? 1 : 0,
                idx -> {
                    onlyUserFilter = (idx == 1);
                    glossaryFilterControl.setActiveIndex(idx);
                    refreshGlossaryList();
                });
        LinearLayout.LayoutParams filterLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        filterLp.topMargin = theme.dp(10);
        filterBlock.addView(glossaryFilterControl.view, filterLp);

        root.addView(filterBlock);
        root.addView(UiKit.hairline(this, theme, 0));

        // 全屏 60fps 复用双语词条 ListView（绝不放进 ScrollView）
        FrameLayout listHost = new FrameLayout(this);
        listHost.setBackgroundColor(theme.bgCanvas);

        glossaryListView = new ListView(this);
        glossaryListView.setDivider(new ColorDrawable(theme.hairline));
        glossaryListView.setDividerHeight(Math.max(1, Math.round(theme.density)));
        glossaryListView.setBackgroundColor(theme.bgSurface);
        glossaryListView.setFooterDividersEnabled(false);

        glossaryAdapter = new GlossaryAdapter();
        glossaryListView.setAdapter(glossaryAdapter);
        glossaryListView.setOnItemClickListener((parent, view, position, id) -> {
            Map.Entry<String, String> entry = glossaryAdapter.getItemAt(position);
            if (entry != null) {
                showEditEntryDialog(entry.getKey(), entry.getValue(), false);
            }
        });
        listHost.addView(glossaryListView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        glossaryEmptyView = UiKit.text(
                this, "没有匹配的词条", UiTheme.SP_BODY, theme.textSecondary, false, false);
        glossaryEmptyView.setGravity(Gravity.CENTER);
        glossaryEmptyView.setPadding(theme.dp(24), theme.dp(40), theme.dp(24), theme.dp(40));
        glossaryEmptyView.setVisibility(View.GONE);
        listHost.addView(glossaryEmptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        root.addView(listHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        glossarySearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s.toString();
                glossarySearchClear.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                refreshGlossaryList();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        return root;
    }

    private TextView addStatColumn(LinearLayout parent, String label) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);

        TextView val = UiKit.text(this, "0", UiTheme.SP_HEADING, theme.textPrimary, true, true);
        col.addView(val);

        TextView cap = UiKit.text(this, label, UiTheme.SP_CAPTION, theme.textSecondary, false, false);
        cap.setPadding(0, theme.dp(2), 0, 0);
        col.addView(cap);

        parent.addView(col, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return val;
    }

    private View buildVerticalHairline() {
        View v = new View(this);
        v.setBackgroundColor(theme.hairline);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, Math.round(theme.density)), theme.dp(28));
        lp.gravity = Gravity.CENTER_VERTICAL;
        v.setLayoutParams(lp);
        return v;
    }

    // ==================== 状态刷新 ====================

    private void refreshAllState() {
        refreshControlTab();
        refreshAiTab();
        refreshGlossaryStatsAndList();
    }

    private void refreshControlTab() {
        boolean enabled = OverlayPrefs.isAccessibilityServiceEnabled(this);
        boolean running = AntigravityOverlayService.isServiceRunning();
        OverlayPrefs.DisplayMode mode = prefs.getDisplayMode();

        if (running && mode != OverlayPrefs.DisplayMode.PAUSED) {
            statusDot.setBackground(UiKit.roundedShape(theme.okDot, theme.dp(5), Color.TRANSPARENT, 0));
            statusHeadline.setText("无障碍服务运行中");
            statusHeadline.setTextColor(theme.okFg);
            statusDesc.setText("当前为「" + mode.getLabel() + "」模式，打开 Google Antigravity 自动生效。");
            statusPrimaryBtn.setText("暂停汉化覆盖");
            statusPrimaryBtn.setOnClickListener(v -> {
                prefs.setDisplayMode(OverlayPrefs.DisplayMode.PAUSED);
                AntigravityOverlayService.notifyConfigChanged();
                QuickControlNotification.sync(this);
                OverlayQuickTileService.requestRefresh(this);
                refreshControlTab();
            });
            statusSecondaryLink.setVisibility(View.GONE);
        } else if (running) {
            statusDot.setBackground(UiKit.roundedShape(theme.warnDot, theme.dp(5), Color.TRANSPARENT, 0));
            statusHeadline.setText("汉化已暂停");
            statusHeadline.setTextColor(theme.warnFg);
            statusDesc.setText("无障碍服务保持就绪，随时一键恢复「" + prefs.getLastActiveMode().getLabel() + "」。");
            statusPrimaryBtn.setText("恢复汉化覆盖");
            statusPrimaryBtn.setOnClickListener(v -> {
                prefs.togglePause();
                AntigravityOverlayService.notifyConfigChanged();
                QuickControlNotification.sync(this);
                OverlayQuickTileService.requestRefresh(this);
                refreshControlTab();
            });
            statusSecondaryLink.setVisibility(View.GONE);
        } else if (enabled) {
            statusDot.setBackground(UiKit.roundedShape(theme.warnDot, theme.dp(5), Color.TRANSPARENT, 0));
            statusHeadline.setText("正在连接系统服务");
            statusHeadline.setTextColor(theme.warnFg);
            statusDesc.setText("若长时间未就绪，请在系统无障碍设置中关闭后重新开启。");
            statusPrimaryBtn.setText("打开无障碍设置");
            statusPrimaryBtn.setOnClickListener(v -> openAccessibilitySettings());
            statusSecondaryLink.setVisibility(View.GONE);
        } else {
            statusDot.setBackground(UiKit.roundedShape(theme.warnDot, theme.dp(5), Color.TRANSPARENT, 0));
            statusHeadline.setText("无障碍服务未开启");
            statusHeadline.setTextColor(theme.warnFg);
            statusDesc.setText("开启后将在零网络权限下离线汉化 Google Antigravity 原生界面。");
            statusPrimaryBtn.setText("前往开启无障碍服务");
            statusPrimaryBtn.setOnClickListener(v -> openAccessibilitySettings());
            statusSecondaryLink.setVisibility(View.VISIBLE);
        }

        modeControl.setActiveIndex(mode.ordinal());
        themeControl.setActiveIndex(prefs.getThemeMode().ordinal());
        fontScaleControl.setActiveIndex(prefs.getFontScale().ordinal());
        refreshNotifSwitch();
    }

    private void refreshNotifSwitch() {
        boolean checked = prefs.isNotificationControlEnabled()
                && QuickControlNotification.hasNotificationPermission(this);
        notifControlSwitch.setOnCheckedChangeListener(null);
        notifControlSwitch.setChecked(checked);
        notifControlSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                prefs.setNotificationControlEnabled(true);
                if (!QuickControlNotification.hasNotificationPermission(this)) {
                    requestPermissions(
                            new String[]{Manifest.permission.POST_NOTIFICATIONS},
                            REQ_POST_NOTIF);
                } else {
                    QuickControlNotification.sync(this);
                    toast("已开启通知栏常驻开关");
                }
            } else {
                prefs.setNotificationControlEnabled(false);
                QuickControlNotification.cancel(this);
                toast("已关闭通知栏常驻开关");
            }
        });
    }

    private void refreshAiTab() {
        collectSwitch.setOnCheckedChangeListener(null);
        collectSwitch.setChecked(prefs.isCollectUnmatched());
        collectSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setCollectUnmatched(isChecked);
            AntigravityOverlayService.notifyConfigChanged();
            QuickControlNotification.sync(this);
        });

        List<String> items = store.getCollector().getCandidates();
        int count = items.size();

        // 更新底栏角标文字（仅在 >0 时显示克制计数）
        navLabels[TAB_AI].setText(count > 0 ? "AI 补词 · " + count : "AI 补词");

        if (count > 0) {
            aiSummaryText.setText(String.format(
                    Locale.CHINA,
                    "已收录 %d 条待译词条。发给 AI 批量翻译后，复制回复即可一键合并导入。",
                    count));
            aiPrimaryBtn.setText(String.format(
                    Locale.CHINA, "复制 %d 条指令并打开 Antigravity", count));
            aiPrimaryBtn.setOnClickListener(v -> copyAiPrompt(true));

            aiSecondaryLeft.setText("仅复制指令");
            aiSecondaryLeft.setOnClickListener(v -> copyAiPrompt(false));
            aiSecondaryRight.setText("从剪贴板导入");
            aiSecondaryRight.setOnClickListener(v -> importFromClipboard());
        } else {
            aiSummaryText.setText("当前暂无漏词。若已复制 AI 回复的 JSON，可直接点击下方导入合并。");
            aiPrimaryBtn.setText("从剪贴板一键导入词库");
            aiPrimaryBtn.setOnClickListener(v -> importFromClipboard());

            aiSecondaryLeft.setText("导出待填模板");
            aiSecondaryLeft.setOnClickListener(v -> launchCreateJson(
                    REQ_EXPORT_UNMATCHED, "antigravity_unmatched_terms.json"));
            aiSecondaryRight.setText("使用说明");
            aiSecondaryRight.setOnClickListener(v -> showHelpDialog());
        }

        unmatchedPanel.removeAllViews();
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(theme.dp(18), theme.dp(14), theme.dp(14), theme.dp(10));
        headerRow.addView(
                UiKit.text(this, "待译漏词清单", UiTheme.SP_HEADING, theme.textPrimary, true, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerRow.addView(UiKit.text(
                this,
                String.format(Locale.CHINA, "%d 条", count),
                UiTheme.SP_CAPTION,
                theme.textSecondary,
                false,
                true));
        unmatchedPanel.addView(headerRow);

        if (items.isEmpty()) {
            TextView empty = UiKit.text(
                    this,
                    "打开上方「漏词采集模式」并在 Antigravity 中浏览一遍未汉化的页面，新词条会自动出现在这里。",
                    UiTheme.SP_BODY,
                    theme.textSecondary,
                    false,
                    false);
            empty.setLineSpacing(theme.dp(3), 1.0f);
            empty.setPadding(theme.dp(18), theme.dp(6), theme.dp(18), theme.dp(18));
            unmatchedPanel.addView(empty);
            return;
        }

        int maxShown = Math.min(items.size(), 60);
        for (int i = 0; i < maxShown; i++) {
            unmatchedPanel.addView(UiKit.hairline(this, theme, 18));
            final String term = items.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(theme.dp(50));
            row.setPadding(theme.dp(18), theme.dp(12), theme.dp(14), theme.dp(12));
            row.setClickable(true);
            row.setFocusable(true);
            row.setBackground(UiKit.rippleRounded(
                    Color.TRANSPARENT, theme.rippleOnSurface, theme.dp(8), Color.TRANSPARENT, 0));
            row.setOnClickListener(v -> showUnmatchedActionDialog(term));

            TextView tv = UiKit.text(this, term, UiTheme.SP_BODY, theme.textPrimary, false, false);
            tv.setLineSpacing(theme.dp(2), 1.0f);
            row.addView(tv, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            ImageView chevron = new ImageView(this);
            UiKit.safeSetImageResource(chevron, R.drawable.ic_chevron_right);
            chevron.setColorFilter(theme.textSecondary);
            int iconSize = theme.dp(18);
            row.addView(chevron, new LinearLayout.LayoutParams(iconSize, iconSize));

            unmatchedPanel.addView(row);
        }

        if (items.size() > maxShown) {
            unmatchedPanel.addView(UiKit.hairline(this, theme, 18));
            TextView more = UiKit.text(
                    this,
                    String.format(Locale.CHINA, "其余 %d 条未展开，复制 AI 翻译指令时会自动包含全部词条。", items.size() - maxShown),
                    UiTheme.SP_CAPTION,
                    theme.textSecondary,
                    false,
                    true);
            more.setPadding(theme.dp(18), theme.dp(12), theme.dp(18), theme.dp(14));
            unmatchedPanel.addView(more);
        }
    }

    private void refreshGlossaryStatsAndList() {
        DictionaryEngine engine = store.getEngine();
        statBuiltInValue.setText(String.valueOf(engine.getBuiltInCount()));
        statUserValue.setText(String.valueOf(engine.getUserCount()));
        statTemplateValue.setText(String.valueOf(engine.getTemplateCount()));
        refreshGlossaryList();
    }

    private void refreshGlossaryList() {
        DictionaryEngine engine = store.getEngine();
        LinkedHashMap<String, String> source = onlyUserFilter
                ? new LinkedHashMap<>(engine.getUserDisplayEntries())
                : engine.getMergedDisplayEntries();
        String q = searchQuery.trim().toLowerCase(Locale.ROOT);
        List<Map.Entry<String, String>> filtered = new ArrayList<>();
        for (Map.Entry<String, String> e : source.entrySet()) {
            if (q.isEmpty()
                    || e.getKey().toLowerCase(Locale.ROOT).contains(q)
                    || e.getValue().toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(e);
            }
        }
        glossaryAdapter.submit(filtered, engine);
        glossaryEmptyView.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
        glossaryEmptyView.setText(onlyUserFilter && q.isEmpty()
                ? "还没有自定义或 AI 导入词条"
                : "没有匹配的词条");
    }

    // ==================== 菜单与弹窗 ====================

    private void showOverflowMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        Menu m = menu.getMenu();
        if (activeTab == TAB_AI) {
            m.add(0, 1, 0, "导出待填 JSON 文件");
            m.add(0, 2, 1, "清空漏词清单");
        } else if (activeTab == TAB_GLOSSARY) {
            m.add(0, 3, 0, "导入 JSON 词库");
            m.add(0, 4, 1, "导出词库备份");
            m.add(0, 5, 2, "重置自定义覆盖");
        } else {
            m.add(0, 3, 0, "导入 JSON 词库");
            m.add(0, 4, 1, "导出词库备份");
        }
        m.add(0, 6, 9, "受限设置与使用说明");

        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    launchCreateJson(REQ_EXPORT_UNMATCHED, "antigravity_unmatched_terms.json");
                    return true;
                case 2:
                    confirmClearUnmatched();
                    return true;
                case 3:
                    launchOpenJson(REQ_IMPORT_GLOSSARY);
                    return true;
                case 4:
                    launchCreateJson(REQ_EXPORT_GLOSSARY, "antigravity_glossary_zh_cn_backup.json");
                    return true;
                case 5:
                    confirmResetUserGlossary();
                    return true;
                case 6:
                    showHelpDialog();
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    private void showHelpDialog() {
        new AlertDialog.Builder(this)
                .setTitle("受限设置与使用说明")
                .setMessage(
                        "Android 14+ 解除「受限设置」：\n"
                                + "1. 先点「前往开启无障碍服务」尝试点一次；\n"
                                + "2. 进入本应用详情页 → 右上角 ⋮ → 允许受限设置 → 验证锁屏密码；\n"
                                + "3. 回到无障碍设置开启「反重力汉化助手」。\n\n"
                                + "两步 AI 补词：\n"
                                + "开启漏词采集逛一遍新界面，在「AI 补词」页复制指令发给 Antigravity，复制回复后一键导入即可。\n\n"
                                + "隐私声明：\n"
                                + "本应用保持零网络权限、零悬浮窗与存储权限，仅包含纯本地通知快捷开关权限。")
                .setPositiveButton("知道了", null)
                .setNeutralButton("前往应用详情页", (d, w) -> openAppDetailsForRestrictedSettings())
                .show();
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (RuntimeException e) {
            toast("请手动前往系统设置 → 无障碍");
        }
    }

    private void openAppDetailsForRestrictedSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
            toast("点击右上角菜单 → 允许受限设置");
        } catch (RuntimeException e) {
            toast("无法打开应用详情页");
        }
    }

    private void requestAddQuickTile() {
        StatusBarManager sbm = getSystemService(StatusBarManager.class);
        if (sbm == null) {
            toast("请下拉控制中心手动编辑添加「反重力汉化」");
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
                            toast("磁贴已在控制中心，右滑下拉即可一键开关");
                        } else if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED) {
                            toast("已取消添加，也可随时在控制中心手动添加");
                        } else {
                            toast("请下拉控制中心手动添加「反重力汉化」磁贴");
                        }
                    });
        } catch (RuntimeException e) {
            toast("请下拉控制中心手动添加「反重力汉化」磁贴");
        }
    }

    private void showUnmatchedActionDialog(String term) {
        new AlertDialog.Builder(this)
                .setTitle("处理此项漏词")
                .setMessage(term + "\n\n大多数情况下无需逐条处理，直接使用上方「两步剪贴板补词」让 AI 批量过滤并翻译即可。")
                .setPositiveButton("忽略此项（非界面噪声）", (d, w) -> {
                    store.getCollector().ignore(term);
                    store.saveCollector();
                    refreshAiTab();
                    QuickControlNotification.sync(this);
                    toast("已忽略，后续不再采集");
                })
                .setNeutralButton("仅删除", (d, w) -> {
                    store.getCollector().remove(term);
                    store.saveCollector();
                    refreshAiTab();
                    QuickControlNotification.sync(this);
                })
                .setNegativeButton("手动填译文", (d, w) -> showEditEntryDialog(term, "", true))
                .show();
    }

    private void copyAiPrompt(boolean openAntigravity) {
        List<String> items = store.getCollector().getCandidates();
        if (items.isEmpty()) {
            toast("当前暂无待译漏词，请先开启「漏词采集模式」");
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
        preview.append("共识别到 ").append(parsed.getExact().size()).append(" 条翻译词条：\n\n");
        int shown = 0;
        for (Map.Entry<String, String> entry : parsed.getExact().entrySet()) {
            if (shown >= 6) {
                preview.append("… 其余 ").append(parsed.getExact().size() - shown).append(" 条\n");
                break;
            }
            preview.append("· ").append(entry.getKey()).append("  →  ").append(entry.getValue()).append('\n');
            shown++;
        }

        new AlertDialog.Builder(this)
                .setTitle("确认合并导入词库")
                .setMessage(preview.toString().trim())
                .setPositiveButton("合并并立即生效", (d, w) -> {
                    int count = store.importGlossaryJson(extractedJson, true);
                    refreshAllState();
                    QuickControlNotification.sync(this);
                    toast("导入成功，已合并 " + count + " 条译文");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showEditEntryDialog(String initialEn, String initialZh, boolean fromUnmatched) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(theme.dp(20), theme.dp(12), theme.dp(20), theme.dp(4));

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
        zhLp.topMargin = theme.dp(10);
        layout.addView(zhInput, zhLp);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(fromUnmatched ? "手动补充翻译" : (initialEn.isEmpty() ? "新增词条" : "编辑 / 覆盖词条"))
                .setView(layout)
                .setPositiveButton("保存并生效", (d, w) -> {
                    String en = enInput.getText().toString().trim();
                    String zh = zhInput.getText().toString().trim();
                    if (TextUtils.isEmpty(en) || TextUtils.isEmpty(zh)) {
                        toast("英文原文与中文译文均不能为空");
                        return;
                    }
                    store.upsertUserEntry(en, zh);
                    refreshAllState();
                    QuickControlNotification.sync(this);
                    toast("已保存：" + en + " → " + zh);
                })
                .setNegativeButton("取消", null);

        if (!initialEn.isEmpty() && store.getEngine().isUserOverride(initialEn)) {
            builder.setNeutralButton("删除覆盖", (d, w) -> {
                store.removeUserEntry(initialEn);
                refreshAllState();
                toast("已移除自定义覆盖");
            });
        }
        builder.show();
    }

    private void confirmClearUnmatched() {
        if (store.getCollector().size() == 0) {
            toast("漏词清单已为空");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("清空漏词清单")
                .setMessage("确认清空所有待译漏词记录？（不会删除已导入或已保存的词条）")
                .setPositiveButton("清空", (d, w) -> {
                    store.getCollector().clearCandidates();
                    store.saveCollector();
                    refreshAiTab();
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
                    refreshAllState();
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
                    .setMessage("「合并导入」保留现有自定义词条并覆盖同名项；「覆盖导入」替换当前全部自定义词条。")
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
            refreshAllState();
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

    /**
     * 零依赖纯原生崩溃自检捕获页：
     * 刻意不调用 UiTheme、UiKit、自定义 Drawable 或 WindowInsetsController，
     * 保证在极端 ROM 兼容性异常下仍可稳定渲染并支持一键复制完整堆栈。
     */
    private void showCrashRecoveryView(String report, boolean fromPreviousLaunch) {
        showingCrashView = true;
        final String safeReport = (report == null || report.trim().isEmpty())
                ? "未获取到详细异常堆栈。"
                : report;

        boolean dark = false;
        float density = 3.0f;
        try {
            int nightFlags = getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            dark = (nightFlags == Configuration.UI_MODE_NIGHT_YES);
            density = getResources().getDisplayMetrics().density;
        } catch (Throwable ignored) {
            // 读取系统配置失败时回退默认浅色与密度。
        }
        final int padBase = Math.round(20 * density);
        final int gapSm = Math.round(10 * density);
        final int gapMd = Math.round(16 * density);

        int bg = dark ? Color.parseColor("#121316") : Color.parseColor("#F5F5F2");
        int fg = dark ? Color.parseColor("#F2F2EE") : Color.parseColor("#141413");
        int sub = dark ? Color.parseColor("#B5B7BC") : Color.parseColor("#52524E");
        int codeBg = dark ? Color.parseColor("#1C1E22") : Color.parseColor("#EAEAE6");

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bg);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padBase, padBase, padBase, padBase);

        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            try {
                Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                content.setPadding(
                        padBase + sys.left,
                        padBase + sys.top,
                        padBase + sys.right,
                        padBase + sys.bottom);
            } catch (Throwable ignored) {
                // 避免系统栏 Insets 回调在异常页二次抛错。
            }
            return insets;
        });

        TextView titleView = new TextView(this);
        titleView.setText(fromPreviousLaunch ? "上次启动发生异常" : "启动遇到兼容性异常");
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        titleView.setTextColor(fg);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(titleView);

        TextView descView = new TextView(this);
        descView.setText(
                "已本地拦截并保存报错信息（全程零网络上传）。你可以直接复制下方完整堆栈发回排查，或尝试清除记录后重新进入主界面。");
        descView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        descView.setTextColor(sub);
        descView.setPadding(0, gapSm, 0, gapMd);
        content.addView(descView);

        Button copyBtn = new Button(this);
        copyBtn.setText("复制完整报错堆栈");
        copyBtn.setAllCaps(false);
        copyBtn.setOnClickListener(v -> {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("AntigravityZhOverlay崩溃堆栈", safeReport));
                    toast("已复制完整报错堆栈");
                } else {
                    toast("无法访问系统剪贴板，请长按下方文字手动复制");
                }
            } catch (Throwable ignored) {
                toast("复制失败，请长按下方文字手动复制");
            }
        });
        content.addView(copyBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button retryBtn = new Button(this);
        retryBtn.setText("清除记录并尝试进入主界面");
        retryBtn.setAllCaps(false);
        retryBtn.setOnClickListener(v -> {
            CrashDiagnostics.clearLastCrash(this);
            bypassSavedCrashOnce = true;
            showingCrashView = false;
            try {
                prefs = new OverlayPrefs(this);
                store = GlossaryStore.getInstance(this);
                rebuildUi();
                refreshAllState();
            } catch (Throwable t) {
                String nextReport = CrashDiagnostics.recordCrash(this, "MainActivity.retryLaunch", t);
                showCrashRecoveryView(nextReport, false);
            }
        });
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        retryLp.topMargin = gapSm;
        content.addView(retryBtn, retryLp);

        Button a11yBtn = new Button(this);
        a11yBtn.setText("前往系统无障碍设置");
        a11yBtn.setAllCaps(false);
        a11yBtn.setOnClickListener(v -> openAccessibilitySettings());
        LinearLayout.LayoutParams a11yLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        a11yLp.topMargin = gapSm;
        content.addView(a11yBtn, a11yLp);

        TextView stackLabel = new TextView(this);
        stackLabel.setText("报错详情（长按可自由选择）");
        stackLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        stackLabel.setTextColor(sub);
        stackLabel.setPadding(0, gapMd, 0, Math.round(6 * density));
        content.addView(stackLabel);

        TextView stackView = new TextView(this);
        stackView.setText(safeReport);
        stackView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        stackView.setTypeface(Typeface.MONOSPACE);
        stackView.setTextColor(fg);
        stackView.setBackgroundColor(codeBg);
        int codePad = Math.round(12 * density);
        stackView.setPadding(codePad, codePad, codePad, codePad);
        stackView.setTextIsSelectable(true);
        content.addView(stackView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(content);
        setContentView(scroll);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ==================== 60fps 复用词库列表适配器 ====================

    private final class GlossaryAdapter extends BaseAdapter {
        private final List<Map.Entry<String, String>> data = new ArrayList<>();
        private DictionaryEngine engineRef;

        void submit(List<Map.Entry<String, String>> entries, DictionaryEngine engine) {
            data.clear();
            data.addAll(entries);
            engineRef = engine;
            notifyDataSetChanged();
        }

        Map.Entry<String, String> getItemAt(int position) {
            return (position >= 0 && position < data.size()) ? data.get(position) : null;
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Object getItem(int position) {
            return getItemAt(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setMinimumHeight(theme.dp(60));
                row.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));
                row.setBackground(UiKit.rippleRounded(
                        theme.bgSurface, theme.rippleOnSurface, 0, Color.TRANSPARENT, 0));

                LinearLayout topRow = new LinearLayout(MainActivity.this);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);

                TextView enView = UiKit.text(MainActivity.this, "", UiTheme.SP_BODY, theme.textPrimary, true, false);
                enView.setMaxLines(2);
                enView.setEllipsize(TextUtils.TruncateAt.END);
                topRow.addView(enView, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView tagView = UiKit.text(MainActivity.this, "自定义", UiTheme.SP_CAPTION, theme.okFg, true, false);
                tagView.setPadding(theme.dp(10), 0, 0, 0);
                topRow.addView(tagView);

                TextView zhView = UiKit.text(MainActivity.this, "", UiTheme.SP_BODY, theme.textSecondary, false, false);
                zhView.setPadding(0, theme.dp(3), 0, 0);
                zhView.setMaxLines(2);
                zhView.setEllipsize(TextUtils.TruncateAt.END);

                row.addView(topRow);
                row.addView(zhView);

                holder = new ViewHolder(enView, zhView, tagView);
                row.setTag(holder);
                convertView = row;
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            Map.Entry<String, String> entry = data.get(position);
            holder.enView.setText(entry.getKey());
            holder.zhView.setText(entry.getValue());
            boolean isCustom = (engineRef != null && engineRef.isUserOverride(entry.getKey()));
            holder.tagView.setVisibility(isCustom ? View.VISIBLE : View.GONE);
            return convertView;
        }
    }

    private static final class ViewHolder {
        final TextView enView;
        final TextView zhView;
        final TextView tagView;

        ViewHolder(TextView enView, TextView zhView, TextView tagView) {
            this.enView = enView;
            this.zhView = zhView;
            this.tagView = tagView;
        }
    }
}
