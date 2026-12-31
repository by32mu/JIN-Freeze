package com.jin.freeze.ui;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.ComponentAdvice;
import com.jin.freeze.core.ComponentAdviceEngine;
import com.jin.freeze.core.ComponentDescriptionStore;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.SdkInfo;
import com.jin.freeze.core.SdkRuleUpdater;
import com.jin.freeze.core.SdkScanEngine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 长按图标 → 应用管理 →「组件」。
 *
 * <p>按四类分组列出该应用声明的组件：<b>活动 / 服务 / 广播接收器 / 内容提供者</b>，
 * 分组标题带数量，点一下展开、再点收起；搜索沿用 {@link PanelSearchBar}
 * （标题栏放大镜 ↔ 输入框就地切换，返回键先收搜索框，与「创建快捷方式」完全同一套）。
 *
 * <p>点一行（或直接点右侧开关）停用 / 启用这枚组件：走特权通道 {@code pm disable|enable}
 * 改的是组件级 enabled 状态，不动整个应用。只有 uid=0 的通道能改（Root，或用 Root 启动的
 * Shizuku）；标题下按当前权限写一行：能改的写「Root可操作，请谨慎操作」/
 * 「Shizuku(Root)可操作，请谨慎操作」，Shizuku 的 shell 身份与 Dhizuku 会被系统直接拒绝，
 * 写「Shizuku 只可预览，无法操作」。
 *
 * <p>只读部分不需要任何特权：数据全部来自 {@link PackageManager}（含已停用的组件）。
 * 行上不另标「导出 / 未导出」和「已停用」——开关本身就是开没开的唯一表达。
 * 卡片宽度与「创建快捷方式」「正在运行」同一个框。
 */
public class ComponentListActivity extends JinPanelActivity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_LABEL = "label";
    /** 分身（user 999）要按用户改组件状态，主应用传 0 或不传。 */
    public static final String EXTRA_USER = "user";

    /** 分组顺序固定：活动 / 服务 / 广播接收器 / 内容提供者。 */
    private static final String[] GROUPS = {"活动", "服务", "广播接收器", "内容提供者"};
    private static final int GROUP_COUNT = 4;

    /** 一个组件。 */
    private static final class Comp {
        String full;
        String shortName;
        /** 所属分组：0活动 / 1服务 / 2广播接收器 / 3内容提供者。 */
        int group;
        /** 清单里声明的 enabled（没有运行期覆盖时用它）。 */
        boolean declared;
        /** 当前实际是否启用（清单状态 + 运行期 enabled 设置）。 */
        boolean enabled;
        /** 离线建议；未命中为 null，界面不额外加说明行。 */
        ComponentAdvice advice;
    }

    private String pkg = "";
    private String appLabel = "";
    private int userId = 0;
    private LinearLayout listBox;
    private TextView headView;
    /** 标题下方那行说明：为什么开关点不动。 */
    private TextView noteView;
    private PanelSearchBar searchBar;
    private String query = "";

    private boolean loading;
    /** 是否能改组件状态：只有 uid=0 的通道（Root，或用 Root 启动的 Shizuku）才被系统允许。 */
    private boolean canToggle;
    /** 只能看不能改时的通道名（Shizuku / Dhizuku）；空串表示不提示。 */
    private String limitedLabel = "";
    /** 四组组件，下标与 {@link #GROUPS} 对齐。 */
    private final List<List<Comp>> groups = new ArrayList<>(GROUP_COUNT);
    /** 每组展开后的行容器：一次建好，展开/收起只切可见性，点了立刻有反应。 */
    private final LinearLayout[] bodies = new LinearLayout[GROUP_COUNT];
    /** 每组的展开箭头，切换时直接改字，不重建列表。 */
    private final TextView[] arrows = new TextView[GROUP_COUNT];
    /** 每组是否展开：默认全收起，只看到四个分组标题。 */
    private final boolean[] expanded = new boolean[]{false, false, false, false};
    /** 每组当前命中的组件：折叠时不建行，等展开再按这份数据补建（省掉几百行视图）。 */
    private final List<List<Comp>> hitsOf = new ArrayList<>(GROUP_COUNT);
    /** 每组的行是否已经建过（懒加载标记，展开/收起、换搜索词时各自复位）。 */
    private final boolean[] built = new boolean[GROUP_COUNT];
    /** 搜索防抖：每敲一个字都全量重建太贵，攒 120ms 再画一次。 */
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable renderTask = this::render;

    /** SDK 分组插在服务（1）和广播接收器（2）之间，展开/收起与四类组件一致。 */
    private final List<SdkInfo> sdks = new ArrayList<>();
    private SdkScanEngine.Result sdkResult;
    private boolean sdkLoaded;
    private boolean sdkExpanded;
    private boolean sdkBuilt;
    private LinearLayout sdkBody;
    private TextView sdkArrow;
    private List<SdkInfo> sdkHits = new ArrayList<>();
    /** 已展开子项的 SDK id，重画列表后保持展开状态。 */
    private final Set<String> sdkRowExpanded = new HashSet<>();
    private boolean sdkToggling;
    private volatile boolean destroyed;

    /** 顶部「下载全部应用规则」按钮、检查规则入口、进度条与状态。 */
    private TextView checkBtn;
    private TextView syncBtn;
    private TextView syncStatus;
    private ProgressBar syncProgress;
    private boolean syncing;
    private boolean checking;
    /** 同步后的完整组件描述（活动/服务/广播/提供者/SDK 子项共用），按类名索引。 */
    private final Map<String, ComponentDescriptionStore.Entry> fullDescriptions = new HashMap<>();

    {
        for (int i = 0; i < GROUP_COUNT; i++) {
            hitsOf.add(new ArrayList<>());
        }
    }

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("组件");
        // 与长按图标那层浮层同宽：菜单外层左右各 26dp
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));

        pkg = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_PKG);
        appLabel = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_LABEL);
        if (pkg == null) {
            pkg = "";
        }
        if (appLabel == null || appLabel.trim().isEmpty()) {
            appLabel = pkg;
        }
        userId = getIntent() == null ? 0 : getIntent().getIntExtra(EXTRA_USER, 0);

        // 头部统一：图标 + 名称 + 包名，下面这行写组件数（搜索时写匹配数）
        headView = addAppHeader(body, pkg, appLabel);
        // 2026-12-09 用户：「共 N 个组件」与「X可操作，请谨慎操作」两行整体往下移一点，
        // 让它们和上面的图标/名称头部松开一些；给头部灰字加 6dp 上边距，下面两行跟着一起走。
        android.widget.LinearLayout.LayoutParams hlp =
                (android.widget.LinearLayout.LayoutParams) headView.getLayoutParams();
        hlp.topMargin = Ui.dp(this, 6);
        headView.setLayoutParams(hlp);

        // 没有可用的 uid=0 通道时先说清楚「只能看，不能改」，别让用户点了没反应
        noteView = Ui.text(this, "", 12, Ui.TEXT_SECONDARY, false);
        // 补 4dp：标题在布局里 paddingStart=18dp，正文 14dp，这样灰字开头和标题左缘齐
        noteView.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), 0, 0);
        noteView.setVisibility(View.GONE);
        body.addView(noteView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addSyncBar(body);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(this, 6);
        body.addView(listBox, llp);

        // 搜索框不放正文里：标题栏放大镜点开就地换成输入框，正文从头到尾只有分组列表
        searchBar = PanelSearchBar.install(this, "搜索组件…", q -> {
            query = q == null ? "" : q;
            // 不直接 render：几百个组件时每敲一个字全量重建会掉帧，攒 120ms 画一次
            scheduleRender();
        });
        load();
    }

    /** 返回键：搜索框开着就只收搜索、不关页面（与「创建快捷方式」一致）。 */
    @Override
    public void onBackPressed() {
        if (searchBar != null && searchBar.onBack()) {
            return;
        }
        super.onBackPressed();
    }

    // ---------------- 规则同步 ----------------

    /** 组件页顶部：左边状态、右边「下载全部应用规则」，下方一条横向进度条。 */
    private void addSyncBar(LinearLayout body) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(this, 6);
        box.setLayoutParams(blp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);

        syncStatus = Ui.text(this, "", 11, Ui.TEXT_SECONDARY, false);
        syncStatus.setSingleLine(true);
        syncStatus.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(syncStatus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        checkBtn = Ui.text(this, "检查规则", 10, 0xFFFFFFFF, true);
        checkBtn.setGravity(Gravity.CENTER);
        checkBtn.setPadding(Ui.dp(this, 8), Ui.dp(this, 1), Ui.dp(this, 8), Ui.dp(this, 1));
        GradientDrawable checkBg = new GradientDrawable();
        checkBg.setCornerRadius(Ui.dp(this, 100));
        checkBg.setColor(Ui.color(this, R.color.success));
        checkBtn.setBackground(checkBg);
        checkBtn.setOnClickListener(v -> startRuleCheck());
        checkBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        checkLp.leftMargin = Ui.dp(this, 8);
        row.addView(checkBtn, checkLp);

        View spacer = new View(this);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        syncBtn = Ui.text(this, "下载全部应用规则", 10, 0xFFFFFFFF, true);
        syncBtn.setGravity(Gravity.CENTER);
        syncBtn.setPadding(Ui.dp(this, 8), Ui.dp(this, 1), Ui.dp(this, 8), Ui.dp(this, 1));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(this, 100));
        bg.setColor(Ui.color(this, R.color.success));
        syncBtn.setBackground(bg);
        syncBtn.setOnClickListener(v -> startRulesSync());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.leftMargin = Ui.dp(this, 8);
        row.addView(syncBtn, btnLp);
        box.addView(row);

        syncProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        syncProgress.setMax(100);
        syncProgress.setProgressTintList(ColorStateList.valueOf(0xFF00CAFB));
        syncProgress.setProgressBackgroundTintList(ColorStateList.valueOf(0x2200CAFB));
        syncProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4));
        plp.topMargin = Ui.dp(this, 5);
        plp.leftMargin = Ui.dp(this, 4);
        plp.rightMargin = Ui.dp(this, 4);
        box.addView(syncProgress, plp);

        body.addView(box);
        refreshSyncStatus();
    }

    private void refreshSyncStatus() {
        if (syncStatus == null) {
            return;
        }
        boolean synced = SdkScanEngine.hasLocalRules(this)
                && ComponentAdviceEngine.hasLocal(this)
                && ComponentDescriptionStore.hasLocal(this);
        if (synced) {
            syncStatus.setText("规则描述：已是最新");
            if (checkBtn != null) {
                checkBtn.setVisibility(View.VISIBLE);
                checkBtn.setEnabled(!checking && !syncing);
                checkBtn.setAlpha(checking || syncing ? 0.5f : 1f);
            }
            if (syncBtn != null) {
                syncBtn.setVisibility(View.GONE);
                syncBtn.setEnabled(true);
                syncBtn.setAlpha(1f);
            }
        } else {
            syncStatus.setText("规则描述：未下载（点右侧下载）");
            if (checkBtn != null) {
                checkBtn.setVisibility(View.GONE);
            }
            if (syncBtn != null) {
                syncBtn.setVisibility(View.VISIBLE);
                syncBtn.setEnabled(!syncing);
                syncBtn.setAlpha(syncing ? 0.5f : 1f);
            }
        }
    }

    private void startRulesSync() {
        if (syncing) {
            return;
        }
        syncing = true;
        if (checkBtn != null) {
            checkBtn.setEnabled(false);
            checkBtn.setAlpha(0.5f);
            checkBtn.setVisibility(View.GONE);
        }
        if (syncBtn != null) {
            syncBtn.setEnabled(false);
            syncBtn.setAlpha(0.5f);
        }
        if (syncProgress != null) {
            syncProgress.setVisibility(View.VISIBLE);
            syncProgress.setProgress(0);
        }
        if (syncStatus != null) {
            syncStatus.setText("准备下载全部应用规则…");
        }
        new Thread(() -> {
            final SdkRuleUpdater.Result result = SdkRuleUpdater.sync(
                    getApplicationContext(), (percent, label) -> runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if (syncProgress != null) {
                            syncProgress.setProgress(percent);
                        }
                        if (syncStatus != null) {
                            syncStatus.setText(label);
                        }
                    }));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                syncing = false;
                if (syncProgress != null) {
                    syncProgress.setVisibility(View.GONE);
                }
                refreshSyncStatus();
                if (result.ok) {
                    // 规则和完整描述库都换新后，重新扫描当前应用并刷新所有分组。
                    load();
                } else if (syncStatus != null) {
                    syncStatus.setText(result.message);
                }
            });
        }, "jin-rules-sync").start();
    }

    /** 只检查云端清单是否有新版本：没有更新保持“已是最新”，有更新弹窗确认后再同步。 */
    private void startRuleCheck() {
        if (checking || syncing) {
            return;
        }
        checking = true;
        if (checkBtn != null) {
            checkBtn.setEnabled(false);
            checkBtn.setAlpha(0.5f);
        }
        if (syncStatus != null) {
            syncStatus.setText("规则描述：正在检查规则…");
        }
        new Thread(() -> {
            final SdkRuleUpdater.CheckResult result =
                    SdkRuleUpdater.check(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                checking = false;
                refreshSyncStatus();
                if (!result.ok) {
                    if (syncStatus != null) {
                        syncStatus.setText(result.message);
                    }
                    return;
                }
                if (!result.hasUpdate) {
                    JinToast.show(this, "规则已是最新");
                    return;
                }
                new android.app.AlertDialog.Builder(this)
                        .setTitle("发现新规则")
                        .setMessage("发现新规则版本 " + result.version + "，是否同步？")
                        .setPositiveButton("同步", (d, w) -> startRulesSync())
                        .setNegativeButton("取消", null)
                        .show();
            });
        }, "jin-rules-check").start();
    }

    // ---------------- 读取 ----------------

    private void load() {
        loading = true;
        render();
        new Thread(() -> {
            List<List<Comp>> scanned = scan();
            boolean root = hasRootChannel();
            String limited = root ? "" : PrivShell.componentLimitedLabel();
            List<String> declared = flattenComponents(scanned);
            Map<String, ComponentDescriptionStore.Entry> descs =
                    ComponentDescriptionStore.loadFor(getApplicationContext(), declared);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                loading = false;
                canToggle = root;
                limitedLabel = limited;
                groups.clear();
                groups.addAll(scanned);
                fullDescriptions.clear();
                fullDescriptions.putAll(descs);
                updateNote();
                render();
            });
            if (destroyed) {
                return;
            }
            SdkScanEngine engine = SdkScanEngine.get(getApplicationContext());
            final SdkScanEngine.Result result = engine == null
                    ? new SdkScanEngine.Result(Collections.<SdkInfo>emptyList(), false, false, false)
                    : engine.scan(pkg, declared);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                sdks.clear();
                sdks.addAll(result.sdks);
                sdkResult = result;
                sdkLoaded = true;
                render();
            });
        }, "jin-components").start();
    }

    private static List<String> flattenComponents(List<List<Comp>> scanned) {
        List<String> out = new ArrayList<>();
        if (scanned == null) {
            return out;
        }
        for (List<Comp> group : scanned) {
            if (group == null) {
                continue;
            }
            for (Comp c : group) {
                if (c != null && !TextUtils.isEmpty(c.full)) {
                    out.add(c.full);
                }
            }
        }
        return out;
    }

    /**
     * 能不能改组件状态只看通道 uid 是否为 0：Root（uid 0）可以；
     * Shizuku 走 shell（uid 2000）不行 —— 系统会直接抛
     * 「Shell cannot change component state」，Dhizuku 更不提供 shell。
     *
     * <p>这里直接用 {@link PrivShell#rootLike()}（ROOT 或 uid=0 的 Shizuku），
     * 不再多起一次 shell 去跑 {@code id -u}：Root 下那是一次 su 进程创建，
     * 每次进组件页都要付一次，判断结果完全等价。
     */
    private static boolean hasRootChannel() {
        return PrivShell.rootLike();
    }

    /** 标题下面那行说明：能改时写「可操作，请谨慎操作」，不能改时写为什么点不动。 */
    private void updateNote() {
        if (noteView == null) {
            return;
        }
        if (canToggle) {
            // 2026-12-09 用户：Root / Shizuku(Root) 能操作，也要按当前权限写明并提示谨慎。
            String operable = PrivShell.componentOperableLabel();
            if (!operable.isEmpty()) {
                noteView.setText(operable + "可操作，请谨慎操作");
                noteView.setVisibility(View.VISIBLE);
            } else {
                noteView.setVisibility(View.GONE);
            }
            return;
        }
        if (!limitedLabel.isEmpty()) {
            // 识别到哪个通道就写哪个：Shizuku / Dhizuku 都只能看
            noteView.setText(limitedLabel + " 只可预览，无法操作");
        } else if (!PrivShell.available()) {
            noteView.setText("开启 Root 或 Shizuku 才能更改组件。");
        } else {
            noteView.setText("当前通道无法更改组件状态，改用 Root 后开关可用。");
        }
        noteView.setVisibility(View.VISIBLE);
    }

    /** 一次读全四类组件；未导出、已停用的也一起读，后面按状态标注。 */
    private List<List<Comp>> scan() {
        List<List<Comp>> out = new ArrayList<>(GROUP_COUNT);
        for (int i = 0; i < GROUP_COUNT; i++) {
            out.add(new ArrayList<>());
        }
        if (TextUtils.isEmpty(pkg)) {
            return out;
        }
        PackageInfo pi;
        try {
            pi = getPackageManager().getPackageInfo(pkg,
                    PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
                            | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS
                            | PackageManager.MATCH_DISABLED_COMPONENTS);
        } catch (Throwable t) {
            return out;
        }
        if (pi == null) {
            return out;
        }
        if (pi.activities != null) {
            for (ActivityInfo ai : pi.activities) {
                add(out.get(0), ai, 0);
            }
        }
        if (pi.services != null) {
            for (ServiceInfo si : pi.services) {
                add(out.get(1), si, 1);
            }
        }
        if (pi.receivers != null) {
            for (ActivityInfo ai : pi.receivers) {
                add(out.get(2), ai, 2);
            }
        }
        if (pi.providers != null) {
            for (ProviderInfo pr : pi.providers) {
                add(out.get(3), pr, 3);
            }
        }
        for (int i = 0; i < GROUP_COUNT; i++) {
            Collections.sort(out.get(i), (a, b) -> a.shortName.compareToIgnoreCase(b.shortName));
        }
        attachAdvice(out);
        return out;
    }

    /** 后台线程补齐离线建议：四类组件共用同一套类名匹配。 */
    private void attachAdvice(List<List<Comp>> out) {
        try {
            ComponentAdviceEngine engine = ComponentAdviceEngine.get(this);
            if (engine == null) {
                return;
            }
            Set<String> launchers = findLauncherComponents();
            Set<String> bootReceivers = findBootReceivers();
            for (int g = 0; g < GROUP_COUNT; g++) {
                for (Comp c : out.get(g)) {
                    if (c == null || TextUtils.isEmpty(c.full)) {
                        continue;
                    }
                    boolean boot = c.group == 2 && bootReceivers.contains(c.full);
                    c.advice = engine.match(c.full, launchers.contains(c.full), boot);
                }
            }
        } catch (Throwable ignored) {
            // 规则资源读取失败时保持原列表，不影响组件显示和开关
        }
    }

    /** 当前包声明的主桌面入口（含多别名启动入口）。 */
    private Set<String> findLauncherComponents() {
        Set<String> out = new HashSet<>();
        try {
            PackageManager pm = getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            main.setPackage(pkg);
            List<ResolveInfo> list = pm.queryIntentActivities(main,
                    PackageManager.MATCH_DISABLED_COMPONENTS);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri != null && ri.activityInfo != null
                            && pkg.equals(ri.activityInfo.packageName)
                            && !TextUtils.isEmpty(ri.activityInfo.name)) {
                        out.add(ri.activityInfo.name);
                    }
                }
            }
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch != null && launch.getComponent() != null) {
                String cls = launch.getComponent().getClassName();
                if (!TextUtils.isEmpty(cls)) {
                    out.add(cls);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 当前包里接收开机广播的接收器。 */
    private Set<String> findBootReceivers() {
        Set<String> out = new HashSet<>();
        try {
            PackageManager pm = getPackageManager();
            String[] actions = {Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_LOCKED_BOOT_COMPLETED};
            for (String action : actions) {
                Intent boot = new Intent(action);
                boot.setPackage(pkg);
                List<ResolveInfo> list = pm.queryBroadcastReceivers(boot,
                        PackageManager.MATCH_DISABLED_COMPONENTS);
                if (list == null) {
                    continue;
                }
                for (ResolveInfo ri : list) {
                    if (ri != null && ri.activityInfo != null
                            && pkg.equals(ri.activityInfo.packageName)
                            && !TextUtils.isEmpty(ri.activityInfo.name)) {
                        out.add(ri.activityInfo.name);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private void add(List<Comp> bucket, ComponentInfo ci, int group) {
        if (ci == null || TextUtils.isEmpty(ci.name)) {
            return;
        }
        // 提供者列表偶尔带别的包的记录，按包名筛掉，别把别人的算进来
        if (!TextUtils.isEmpty(ci.packageName) && !pkg.equals(ci.packageName)) {
            return;
        }
        Comp c = new Comp();
        c.full = ci.name;
        c.shortName = shortCls(ci.name);
        c.group = group;
        c.declared = ci.enabled;
        c.enabled = effective(c);
        bucket.add(c);
    }

    /** 组件当前实际是否启用：运行期 enabled 设置优先，没设过就看清单里声明的状态。 */
    private boolean effective(Comp c) {
        int st;
        try {
            st = getPackageManager().getComponentEnabledSetting(new ComponentName(pkg, c.full));
        } catch (Throwable t) {
            return c.declared;
        }
        if (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            return true;
        }
        if (st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                || st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                || st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED) {
            return false;
        }
        return c.declared;
    }

    // ---------------- 渲染 ----------------

    /** 攒一下再画：搜索时连续输入只重建最后一次。 */
    private void scheduleRender() {
        ui.removeCallbacks(renderTask);
        ui.postDelayed(renderTask, 120);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        ui.removeCallbacks(renderTask);
        super.onDestroy();
    }

    private void render() {
        if (listBox == null) {
            return;
        }
        listBox.removeAllViews();
        java.util.Arrays.fill(bodies, null);
        java.util.Arrays.fill(arrows, null);
        sdkBody = null;
        sdkArrow = null;
        sdkBuilt = false;
        if (loading) {
            listBox.addView(hint("正在读取组件…"));
            return;
        }
        int total = 0;
        for (List<Comp> g : groups) {
            total += g.size();
        }
        if (total == 0) {
            setHeaderNote(headView, "");
            listBox.addView(hint(TextUtils.isEmpty(pkg) ? "没有拿到应用信息" : "这个应用没有声明组件"));
            return;
        }
        final String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        int shown = 0;
        int totalAnn = 0;
        for (List<Comp> g : groups) {
            for (Comp c : g) {
                if (c != null && c.advice != null) {
                    totalAnn++;
                }
            }
        }
        int hitAnn = 0;
        List<SdkInfo> sdkHitsNow = new ArrayList<>();
        if (!q.isEmpty()) {
            for (SdkInfo s : sdks) {
                if (s != null && s.matches(q)) {
                    sdkHitsNow.add(s);
                }
            }
        }
        for (int g = 0; g < GROUP_COUNT; g++) {
            // SDK 分组固定插在服务（1）和广播接收器（2）之间
            if (g == 2) {
                addSdkGroup(q, sdkHitsNow);
            }
            // 扫描还没回来时 groups 是空的，按空组处理，避免越界
            List<Comp> all = g < groups.size() ? groups.get(g) : new ArrayList<>();
            List<Comp> hits = new ArrayList<>();
            for (Comp c : all) {
                if (q.isEmpty() || matches(c, q)) {
                    hits.add(c);
                    if (c.advice != null) {
                        hitAnn++;
                    }
                }
            }
            // 搜索时把一条都没命中的分组藏掉，列表只剩有结果的
            if (!q.isEmpty() && hits.isEmpty()) {
                continue;
            }
            boolean open = q.isEmpty() ? expanded[g] : true;
            listBox.addView(groupRow(g, all.size(), hits.size(), open, q.isEmpty()));
            // 行只在展开时才建（折叠组先留空容器）：微信这类几百个组件的应用，
            // 进页面把四组全建出来会有一次明显停顿；展开再建，点开是同一帧出结果
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            hitsOf.set(g, hits);
            built[g] = false;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            bodies[g] = body;
            listBox.addView(body);
            if (open) {
                fillBody(g);
            }
            shown += hits.size();
        }
        if (shown == 0 && (q.isEmpty() || !sdkLoaded || sdkHitsNow.isEmpty())) {
            listBox.addView(hint("没有匹配的组件"));
        }
        String summary;
        if (q.isEmpty()) {
            summary = "共 " + total + " 个组件 · 已标注 " + totalAnn + " 个";
        } else {
            summary = "匹配 " + shown + " / " + total + " 个组件";
            if (hitAnn > 0) {
                summary += " · 已标注 " + hitAnn;
            }
        }
        setHeaderNote(headView, summary);
    }

    /** 补建某一组的行：只在第一次展开时执行，之后展开/收起只切可见性。 */
    private void fillBody(int g) {
        LinearLayout body = g >= 0 && g < GROUP_COUNT ? bodies[g] : null;
        if (body == null || built[g]) {
            return;
        }
        built[g] = true;
        List<Comp> hits = g < hitsOf.size() ? hitsOf.get(g) : new ArrayList<>();
        for (Comp c : hits) {
            body.addView(compRow(c));
        }
    }

    /** 搜索命中：短名（含拼音首字母/全拼）、完整类名、组件建议文字、所属 SDK 的文字都算。 */
    private boolean matches(Comp c, String q) {
        String full = c.full == null ? "" : c.full.toLowerCase(Locale.US);
        if (full.contains(q) || com.jin.freeze.core.SearchMatch.matchesText(c.shortName, q)) {
            return true;
        }
        if (c.advice != null && com.jin.freeze.core.SearchMatch.matchesText(c.advice.searchText(), q)) {
            return true;
        }
        for (SdkInfo s : sdks) {
            if (s != null && s.ownsComponent(c.full)
                    && com.jin.freeze.core.SearchMatch.matchesText(s.searchText(), q)) {
                return true;
            }
        }
        return false;
    }

    /** SDK 分组：标题、展开状态和懒建行逻辑与四类组件保持一致。 */
    private void addSdkGroup(String q, List<SdkInfo> hits) {
        boolean searching = q != null && !q.isEmpty();
        sdkHits = hits == null ? new ArrayList<>() : hits;
        if (searching && sdkLoaded && sdkHits.isEmpty()) {
            return;
        }
        final int total = sdks.size();
        final int shown = searching ? sdkHits.size() : total;
        final boolean canToggle = !searching;
        final boolean open = searching || sdkExpanded;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12));
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);

        String count = searching && shown != total
                ? shown + "/" + total : String.valueOf(total);
        TextView name = Ui.text(this, "SDK (" + count + ")", 14, Ui.TEXT_PRIMARY, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = Ui.text(this, open ? "▾" : "▸", 12, Ui.TEXT_SECONDARY, false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = Ui.dp(this, 6);
        row.addView(arrow, alp);
        sdkArrow = arrow;

        row.setOnClickListener(v -> {
            if (!canToggle) {
                return;
            }
            sdkExpanded = !sdkExpanded;
            if (sdkExpanded) {
                fillSdkBody();
            }
            if (sdkBody != null) {
                sdkBody.setVisibility(sdkExpanded ? View.VISIBLE : View.GONE);
            }
            if (sdkArrow != null) {
                sdkArrow.setText(sdkExpanded ? "▾" : "▸");
            }
        });
        listBox.addView(row);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(open ? View.VISIBLE : View.GONE);
        sdkBody = body;
        sdkBuilt = false;
        listBox.addView(body);
        if (open) {
            fillSdkBody();
        }
    }

    /** 首次展开 SDK 分组时才创建行，与组件分组一致。 */
    private void fillSdkBody() {
        if (sdkBody == null || sdkBuilt) {
            return;
        }
        sdkBuilt = true;
        if (!sdkLoaded) {
            sdkBody.addView(sdkHint("正在扫描 SDK…"));
            return;
        }
        if (sdkResult != null && !sdkResult.rulesLoaded) {
            sdkBody.addView(sdkHint("请先点击上方「下载全部应用规则」"));
            return;
        }
        if (sdkResult != null && !sdkResult.apkReadable) {
            sdkBody.addView(sdkHint("无法读取安装包，跳过 SDK 扫描"));
            return;
        }
        boolean searching = query != null && !query.trim().isEmpty();
        List<SdkInfo> list = searching ? sdkHits : sdks;
        if (list.isEmpty()) {
            String msg = "未识别到已知 SDK";
            if (sdkResult != null && sdkResult.partial) {
                msg += "（部分 DEX 未读取）";
            }
            sdkBody.addView(sdkHint(msg));
            return;
        }
        for (SdkInfo s : list) {
            if (s != null) {
                sdkBody.addView(sdkRow(s));
            }
        }
        if (sdkResult != null && sdkResult.partial) {
            sdkBody.addView(sdkHint("部分 DEX 未读取，结果可能不完整"));
        }
    }

    /** SDK 分组内的细分类小标题，如「广告 (6)」「分析追踪 (2)」。 */
    private View sdkCategoryHeader(String category, int count) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 2));
        TextView title = Ui.text(this, category + " (" + count + ")", 12,
                Ui.TEXT_SECONDARY, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** 一个紧凑 SDK 主项行：标题（名称+展开箭头+分类标签）一行 + 已停用/关联组件数一行，不显示图标和长描述。 */
    private View sdkRow(final SdkInfo s) {
        final List<Comp> owned = sdkComps(s);
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);

        final boolean expandable = !owned.isEmpty();
        final boolean opened = expandable && sdkRowExpanded.contains(s.id);

        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        row.setBackgroundResource(R.drawable.bg_menu_item);

        int disabled = 0;
        for (Comp c : owned) {
            if (c != null && !c.enabled) {
                disabled++;
            }
        }

        LinearLayout textBox = new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = Ui.text(this, s.name, 14, Ui.TEXT_PRIMARY, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView expandArrow;
        if (expandable) {
            expandArrow = Ui.text(this, opened ? "▾" : "▸", 12, Ui.TEXT_SECONDARY, false);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.leftMargin = Ui.dp(this, 4);
            titleRow.addView(expandArrow, alp);
        } else {
            expandArrow = null;
        }

        if (!TextUtils.isEmpty(s.category)) {
            TextView badge = categoryBadge(s.category, sdkCategoryColor(s.category));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = Ui.dp(this, 8);
            titleRow.addView(badge, blp);
        }
        textBox.addView(titleRow);

        String summaryText = owned.isEmpty()
                ? "未关联组件"
                : "已停用 " + disabled + "/" + owned.size();
        TextView summaryView = Ui.text(this, summaryText, 11, Ui.TEXT_SECONDARY, false);
        summaryView.setSingleLine(true);
        summaryView.setEllipsize(TextUtils.TruncateAt.END);
        summaryView.setPadding(0, Ui.dp(this, 2), 0, 0);
        textBox.addView(summaryView);

        row.addView(textBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        outer.addView(row);

        final LinearLayout childBox = new LinearLayout(this);
        childBox.setOrientation(LinearLayout.VERTICAL);
        childBox.setVisibility(opened ? View.VISIBLE : View.GONE);
        if (opened) {
            addSdkChildren(childBox, s, owned);
        }
        outer.addView(childBox);

        if (expandable) {
            row.setClickable(true);
            row.setOnClickListener(v -> {
                boolean nowOpen = !sdkRowExpanded.contains(s.id);
                if (nowOpen) {
                    sdkRowExpanded.add(s.id);
                } else {
                    sdkRowExpanded.remove(s.id);
                }
                childBox.removeAllViews();
                if (nowOpen) {
                    addSdkChildren(childBox, s, owned);
                }
                childBox.setVisibility(nowOpen ? View.VISIBLE : View.GONE);
                if (expandArrow != null) {
                    expandArrow.setText(nowOpen ? "▾" : "▸");
                }
                render();
            });
        }
        return outer;
    }

    /** 主 SDK 展开后的子页：顶部总开关，下面是该 SDK 关联的组件，可逐个停用/启用。 */
    private void addSdkChildren(LinearLayout box, SdkInfo s, List<Comp> owned) {
        if (box == null || owned == null || owned.isEmpty()) {
            return;
        }
        box.addView(sdkMasterRow(s, owned));
        for (Comp c : owned) {
            if (c != null) {
                box.addView(sdkChildRow(c, s));
            }
        }
    }

    /** 子页顶部总开关：一键停用/启用当前 SDK 关联的全部组件。 */
    private View sdkMasterRow(final SdkInfo s, final List<Comp> owned) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8));
        row.setBackgroundResource(R.drawable.bg_menu_item);

        int enabled = 0;
        for (Comp c : owned) {
            if (c != null && c.enabled) {
                enabled++;
            }
        }

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(this, "总开关", 13, Ui.TEXT_PRIMARY, true);
        left.addView(title);
        TextView summary = Ui.text(this, "已停用 " + (owned.size() - enabled) + "/" + owned.size()
                + " 个组件", 11, Ui.TEXT_SECONDARY, false);
        summary.setPadding(0, Ui.dp(this, 2), 0, 0);
        left.addView(summary);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        android.widget.FrameLayout touch = new android.widget.FrameLayout(this);
        touch.setClickable(true);
        touch.setOnClickListener(v -> toggleSdk(s));
        View sw = switchView(enabled > 0);
        android.widget.FrameLayout.LayoutParams swlp = new android.widget.FrameLayout.LayoutParams(
                Ui.dp(this, 30), Ui.dp(this, 14));
        swlp.gravity = Gravity.CENTER;
        touch.addView(sw, swlp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Ui.dp(this, 38), Ui.dp(this, 28));
        slp.leftMargin = Ui.dp(this, 8);
        row.addView(touch, slp);
        return row;
    }

    private View sdkChildRow(final Comp c, final SdkInfo s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 30), Ui.dp(this, 5), Ui.dp(this, 4), Ui.dp(this, 5));
        row.setBackgroundResource(R.drawable.bg_menu_item);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView typeBadge = categoryBadge(GROUPS[c.group], Ui.TEXT_SECONDARY);
        titleRow.addView(typeBadge);
        TextView name = Ui.text(this, c.shortName, 13, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = Ui.dp(this, 6);
        titleRow.addView(name, nlp);
        left.addView(titleRow);

        TextView full = Ui.text(this, c.full, 11, Ui.TEXT_SECONDARY, false);
        full.setSingleLine(true);
        full.setEllipsize(TextUtils.TruncateAt.START);
        full.setPadding(0, Ui.dp(this, 2), 0, 0);
        left.addView(full);
        ComponentDescriptionStore.Entry syncedDesc = fullDescriptions.get(c.full);
        String compDesc = syncedDesc != null && !TextUtils.isEmpty(syncedDesc.description)
                ? syncedDesc.description
                : (s == null ? "" : s.componentDescription(c.full));
        String compEffect = syncedDesc != null && !TextUtils.isEmpty(syncedDesc.effect)
                ? syncedDesc.effect
                : (s == null ? "" : s.componentEffect(c.full));
        if (!TextUtils.isEmpty(compDesc)) {
            TextView dv = Ui.text(this, compDesc, 11, Ui.TEXT_SECONDARY, false);
            dv.setLineSpacing(Ui.dp(this, 1), 1f);
            dv.setMaxLines(4);
            dv.setEllipsize(TextUtils.TruncateAt.END);
            dv.setPadding(0, Ui.dp(this, 2), 0, 0);
            left.addView(dv);
            if (!TextUtils.isEmpty(compEffect)) {
                TextView ev = Ui.text(this, "禁用后：" + compEffect, 11, Ui.TEXT_SECONDARY, false);
                ev.setLineSpacing(Ui.dp(this, 1), 1f);
                ev.setMaxLines(3);
                ev.setEllipsize(TextUtils.TruncateAt.END);
                ev.setPadding(0, Ui.dp(this, 1), 0, 0);
                left.addView(ev);
            }
        } else if (c.advice != null) {
            left.addView(adviceView(c.advice));
        }
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Ui.dp(this, 30), Ui.dp(this, 14));
        slp.leftMargin = Ui.dp(this, 10);
        row.addView(switchView(c.enabled), slp);

        row.setClickable(true);
        row.setOnClickListener(v -> toggle(c, !c.enabled));
        return row;
    }

    private TextView categoryBadge(String text, int color) {
        TextView badge = Ui.text(this, text, 10, color, true);
        badge.setSingleLine(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(this, 4));
        bg.setColor(Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)));
        badge.setBackground(bg);
        badge.setPadding(Ui.dp(this, 5), Ui.dp(this, 1), Ui.dp(this, 5), Ui.dp(this, 1));
        return badge;
    }

    private int sdkCategoryColor(String category) {
        if ("广告".equals(category) || "崩溃上报".equals(category)) {
            return Ui.color(this, R.color.danger);
        }
        if ("分析追踪".equals(category) || "风控与隐私".equals(category)) {
            return Ui.color(this, R.color.star_default);
        }
        if ("推送".equals(category) || "定位与围栏".equals(category)) {
            return Ui.color(this, R.color.blue);
        }
        return Ui.TEXT_SECONDARY;
    }

    /** 当前应用中归属于这个 SDK 的组件。 */
    private List<Comp> sdkComps(SdkInfo s) {
        List<Comp> out = new ArrayList<>();
        if (s == null) {
            return out;
        }
        for (List<Comp> g : groups) {
            for (Comp c : g) {
                if (c != null && s.ownsComponent(c.full)) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    /** SDK 行开关：关 = 停用其关联组件；开 = 恢复启用其关联组件。 */
    private void toggleSdk(final SdkInfo s) {
        if (!canToggle) {
            JinToast.show(this, limitedLabel.isEmpty()
                    ? "开启 Root 或 Shizuku 才能更改组件"
                    : limitedLabel + " 只可预览，无法操作");
            return;
        }
        if (sdkToggling) {
            return;
        }
        final List<Comp> owned = sdkComps(s);
        if (owned.isEmpty()) {
            JinToast.show(this, "该 SDK 没有可在组件页停用的组件");
            return;
        }
        boolean anyEnabled = false;
        for (Comp c : owned) {
            if (c.enabled) {
                anyEnabled = true;
                break;
            }
        }
        final boolean enable = !anyEnabled;
        final List<Comp> targets = new ArrayList<>();
        for (Comp c : owned) {
            if (c.enabled != enable) {
                targets.add(c);
            }
        }
        if (targets.isEmpty()) {
            return;
        }
        sdkToggling = true;
        JinToast.show(this, (enable ? "正在启用 " : "正在停用 ")
                + targets.size() + " 个组件…");
        new Thread(() -> {
            try {
                StringBuilder batch = new StringBuilder();
                for (Comp c : targets) {
                    if (TextUtils.isEmpty(c.full)) {
                        continue;
                    }
                    batch.append("pm ").append(enable ? "enable " : "disable ")
                            .append("--user ").append(userId).append(' ')
                            .append(shellQuote(pkg + "/" + c.full)).append("; ");
                }
                if (batch.length() > 0) {
                    PrivShell.exec(batch.toString(), 60);
                }
                int ok = 0;
                int fail = 0;
                for (Comp c : targets) {
                    boolean now = effective(c);
                    if (now != enable) {
                        runComponentCli(c, enable);
                        now = effective(c);
                    }
                    c.enabled = now;
                    if (now == enable) {
                        ok++;
                    } else {
                        fail++;
                    }
                }
                final int okFinal = ok;
                final int failFinal = fail;
                runOnUiThread(() -> {
                    sdkToggling = false;
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    render();
                    if (failFinal == 0) {
                        JinToast.show(this, (enable ? "已启用 " : "已停用 ") + okFinal + " 个组件");
                    } else {
                        JinToast.show(this, "已处理 " + okFinal + " 个，"
                                + failFinal + " 个未生效");
                    }
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    sdkToggling = false;
                    if (!isFinishing() && !isDestroyed()) {
                        JinToast.show(this, "系统拒绝了这次改动");
                    }
                });
            }
        }, "jin-sdk-toggle").start();
    }

    /** 当前组件归属的 SDK 名称；共享组件可能归属多个，最多显示 3 个。 */
    private String sdkOwners(String fullClassName) {
        if (sdks.isEmpty() || TextUtils.isEmpty(fullClassName)) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (SdkInfo s : sdks) {
            if (s != null && s.ownsComponent(fullClassName)) {
                if (count > 0) {
                    sb.append(" / ");
                }
                sb.append(s.name);
                count++;
                if (count >= 3) {
                    break;
                }
            }
        }
        return sb.toString();
    }

    /** 分组标题行：「活动 (58)」+ 右侧展开箭头；点一下展开/收起该组。 */
    private View groupRow(final int g, int total, int hits, boolean open, boolean canToggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // 补 4dp：栏目标题和上面的黑标题左缘对齐（正文 14dp + 4dp = 标题的 18dp）
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12));
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);

        // 搜索时写成「3/58」，一眼看出这一组共几个、命中几个
        String count = total == hits ? String.valueOf(total) : hits + "/" + total;
        TextView name = Ui.text(this, GROUPS[g] + " (" + count + ")", 14, Ui.TEXT_PRIMARY, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = Ui.text(this, open ? "▾" : "▸", 12, Ui.TEXT_SECONDARY, false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = Ui.dp(this, 6);
        row.addView(arrow, alp);

        arrows[g] = arrow;
        row.setOnClickListener(v -> {
            // 搜索状态下分组被强制展开，点标题不折叠
            if (!canToggle) {
                return;
            }
            expanded[g] = !expanded[g];
            if (expanded[g]) {
                // 折叠组之前没建行，第一次展开时补上（只补一次）
                fillBody(g);
            }
            if (bodies[g] != null) {
                bodies[g].setVisibility(expanded[g] ? View.VISIBLE : View.GONE);
            }
            arrow.setText(expanded[g] ? "▾" : "▸");
        });
        return row;
    }

    /** 一个组件：短名 + 完整类名，右侧只有开关（关掉就是停用，不再另标文字）。 */
    private View compRow(Comp c) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 7), Ui.dp(this, 4), Ui.dp(this, 7));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        TextView name = Ui.text(this, c.shortName, 13, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);

        TextView full = Ui.text(this, c.full, 11, Ui.TEXT_SECONDARY, false);
        full.setSingleLine(true);
        full.setEllipsize(TextUtils.TruncateAt.START);
        full.setPadding(0, Ui.dp(this, 2), 0, 0);
        left.addView(full);
        ComponentDescriptionStore.Entry descEntry = fullDescriptions.get(c.full);
        if (descEntry != null && (!TextUtils.isEmpty(descEntry.description)
                || !TextUtils.isEmpty(descEntry.effect))) {
            if (!TextUtils.isEmpty(descEntry.description)) {
                TextView dv = Ui.text(this, descEntry.description, 11, Ui.TEXT_SECONDARY, false);
                dv.setLineSpacing(Ui.dp(this, 1), 1f);
                dv.setMaxLines(4);
                dv.setEllipsize(TextUtils.TruncateAt.END);
                dv.setPadding(0, Ui.dp(this, 2), 0, 0);
                left.addView(dv);
            }
            if (!TextUtils.isEmpty(descEntry.effect)) {
                TextView ev = Ui.text(this, "禁用后：" + descEntry.effect, 11, Ui.TEXT_SECONDARY, false);
                ev.setLineSpacing(Ui.dp(this, 1), 1f);
                ev.setMaxLines(3);
                ev.setEllipsize(TextUtils.TruncateAt.END);
                ev.setPadding(0, Ui.dp(this, 1), 0, 0);
                left.addView(ev);
            }
        } else if (c.advice != null) {
            left.addView(adviceView(c.advice));
        }
        String sdkOwner = sdkOwners(c.full);
        if (!sdkOwner.isEmpty()) {
            TextView owner = Ui.text(this, "所属 SDK：" + sdkOwner, 11, Ui.TEXT_SECONDARY, false);
            owner.setPadding(0, Ui.dp(this, 2), 0, 0);
            owner.setMaxLines(2);
            owner.setEllipsize(TextUtils.TruncateAt.END);
            left.addView(owner);
        }
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右侧开关：蓝=启用、灰=停用。整行也能点，点哪儿都是切这一个组件
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Ui.dp(this, 30), Ui.dp(this, 14));
        slp.leftMargin = Ui.dp(this, 10);
        row.addView(switchView(c.enabled), slp);

        row.setClickable(true);
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setOnClickListener(v -> toggle(c, !c.enabled));
        return row;
    }

    /** 行内离线建议：彩色等级标签 + SDK/分类 + 具体说明。 */
    private View adviceView(ComponentAdvice advice) {
        int color;
        if (advice.level == ComponentAdvice.LEVEL_SUGGEST_DISABLE) {
            color = Ui.color(this, R.color.danger);
        } else if (advice.level == ComponentAdvice.LEVEL_OPTIONAL) {
            color = Ui.color(this, R.color.star_default);
        } else {
            color = Ui.color(this, R.color.success);
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.TOP);
        box.setPadding(0, Ui.dp(this, 3), 0, 0);

        TextView badge = Ui.text(this, advice.levelLabel(), 10, color, true);
        badge.setSingleLine(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(this, 4));
        bg.setColor(Color.argb(28, Color.red(color), Color.green(color), Color.blue(color)));
        badge.setBackground(bg);
        badge.setPadding(Ui.dp(this, 5), Ui.dp(this, 1), Ui.dp(this, 5), Ui.dp(this, 1));
        box.addView(badge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView info = Ui.text(this, advice.detailText(), 11, Ui.TEXT_SECONDARY, false);
        info.setLineSpacing(Ui.dp(this, 1), 1f);
        info.setMaxLines(4);
        info.setEllipsize(TextUtils.TruncateAt.END);
        info.setPadding(Ui.dp(this, 6), 0, 0, 0);
        box.addView(info, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return box;
    }

    /**
     * 简单风格开关：横向圆角轨道 + 白色圆钮。
     * 开=主题蓝、钮靠右；关=浅灰、钮靠左（图给的是竖向的，这里按正常横向画）。
     */
    private View switchView(boolean on) {
        final int h = Ui.dp(this, 14);
        android.widget.FrameLayout track = new android.widget.FrameLayout(this);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        bg.setCornerRadius(h / 2f);
        bg.setColor(on ? Ui.color(this, R.color.blue) : 0xFFC6C9CE);
        track.setBackground(bg);

        View knob = new View(this);
        android.graphics.drawable.GradientDrawable kb =
                new android.graphics.drawable.GradientDrawable();
        kb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        kb.setColor(0xFFFFFFFF);
        knob.setBackground(kb);

        int size = h - Ui.dp(this, 4);
        android.widget.FrameLayout.LayoutParams klp =
                new android.widget.FrameLayout.LayoutParams(size, size);
        klp.gravity = Gravity.CENTER_VERTICAL | (on ? Gravity.END : Gravity.START);
        int edge = Ui.dp(this, 2);
        klp.leftMargin = edge;
        klp.rightMargin = edge;
        track.addView(knob, klp);
        return track;
    }

    /** 停用 / 启用一枚组件：先走单独转义的 pm，Root 下失败再直调 IPackageManager，回来按真值重画。 */
    private void toggle(final Comp c, final boolean enable) {
        if (TextUtils.isEmpty(pkg) || TextUtils.isEmpty(c.full)) {
            return;
        }
        if (!canToggle) {
            JinToast.show(this, limitedLabel.isEmpty()
                    ? "开启 Root 或 Shizuku 才能更改组件"
                    : limitedLabel + " 只可预览，无法操作");
            return;
        }
        final String cmd = "pm " + (enable ? "enable " : "disable ")
                + "--user " + userId + " " + shellQuote(pkg + "/" + c.full);
        JinToast.show(this, enable ? "正在启用…" : "正在停用…");
        new Thread(() -> {
            PrivShell.exec(cmd, 15);
            boolean now = effective(c);
            if (now != enable) {
                // pm 失败或没真正生效时，Root 身份直接调 IPackageManager，不再经过 shell 解析组件名
                runComponentCli(c, enable);
                now = effective(c);
            }
            final boolean ok = now == enable;
            final boolean state = now;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!ok) {
                    JinToast.show(this, "系统拒绝了这次改动");
                    return;
                }
                // 不猜结果：重新读一次真值，再重画
                c.enabled = state;
                render();
                JinToast.show(this, (c.enabled ? "已启用 " : "已停用 ") + c.shortName);
            });
        }, "jin-component-toggle").start();
    }

    /** Root 通道兜底：CLASSPATH 指向本 APK 起短命 app_process，以 uid 0 调 IPackageManager。 */
    private void runComponentCli(Comp c, boolean enable) {
        if (!PrivShell.rootLike()) {
            return;
        }
        String apk;
        try {
            apk = getApplicationInfo().sourceDir;
        } catch (Throwable t) {
            return;
        }
        if (TextUtils.isEmpty(apk)) {
            return;
        }
        String cmd = "CLASSPATH=" + shellQuote(apk)
                + " app_process /system/bin com.jin.freeze.lite.ComponentCli "
                + shellQuote(pkg) + " " + shellQuote(c.full)
                + " " + userId + " " + (enable ? "1" : "2");
        PrivShell.exec(cmd, 15);
    }

    /** 组件名等参数统一用单引号包住，避免 $ 被 su -c 的 shell 当成变量展开。 */
    private static String shellQuote(String s) {
        if (s == null) {
            return "''";
        }
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private TextView hint(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT_SECONDARY, false);
        t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
        return t;
    }

    /** SDK 分组内的提示文字：左侧与上方「SDK (N)」分组标题对齐。 */
    private TextView sdkHint(String text) {
        TextView t = hint(text);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16));
        return t;
    }

    /** 组件名只留最后一段。 */
    private static String shortCls(String cls) {
        if (cls == null) {
            return "";
        }
        int dot = cls.lastIndexOf('.');
        return dot >= 0 ? cls.substring(dot + 1) : cls;
    }
}