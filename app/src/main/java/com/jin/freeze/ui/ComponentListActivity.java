package com.jin.freeze.ui;

import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.PrivShell;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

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
        /** 清单里声明的 enabled（没有运行期覆盖时用它）。 */
        boolean declared;
        /** 当前实际是否启用（清单状态 + 运行期 enabled 设置）。 */
        boolean enabled;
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

    // ---------------- 读取 ----------------

    private void load() {
        loading = true;
        render();
        new Thread(() -> {
            List<List<Comp>> scanned = scan();
            boolean root = hasRootChannel();
            String limited = root ? "" : PrivShell.componentLimitedLabel();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                loading = false;
                canToggle = root;
                limitedLabel = limited;
                groups.clear();
                groups.addAll(scanned);
                updateNote();
                render();
            });
        }, "jin-components").start();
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
                add(out.get(0), ai);
            }
        }
        if (pi.services != null) {
            for (ServiceInfo si : pi.services) {
                add(out.get(1), si);
            }
        }
        if (pi.receivers != null) {
            for (ActivityInfo ai : pi.receivers) {
                add(out.get(2), ai);
            }
        }
        if (pi.providers != null) {
            for (ProviderInfo pr : pi.providers) {
                add(out.get(3), pr);
            }
        }
        for (int i = 0; i < GROUP_COUNT; i++) {
            Collections.sort(out.get(i), (a, b) -> a.shortName.compareToIgnoreCase(b.shortName));
        }
        return out;
    }

    private void add(List<Comp> bucket, ComponentInfo ci) {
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
        for (int g = 0; g < GROUP_COUNT; g++) {
            // 扫描还没回来时 groups 是空的，按空组处理，避免越界
            List<Comp> all = g < groups.size() ? groups.get(g) : new ArrayList<>();
            List<Comp> hits = new ArrayList<>();
            for (Comp c : all) {
                if (q.isEmpty() || matches(c, q)) {
                    hits.add(c);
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
        if (shown == 0) {
            listBox.addView(hint("没有匹配的组件"));
        }
        setHeaderNote(headView, q.isEmpty()
                ? "共 " + total + " 个组件"
                : "匹配 " + shown + " / " + total + " 个组件");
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

    /** 搜索命中：短名、完整类名都算。 */
    private static boolean matches(Comp c, String q) {
        String full = c.full == null ? "" : c.full.toLowerCase(Locale.US);
        String name = c.shortName == null ? "" : c.shortName.toLowerCase(Locale.US);
        return full.contains(q) || name.contains(q);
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

    /** 停用 / 启用一枚组件：走特权通道执行 pm disable|enable，回来按真值重画。 */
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
                + (userId > 0 ? "--user " + userId : "")
                + " " + pkg + "/" + c.full;
        JinToast.show(this, enable ? "正在启用…" : "正在停用…");
        new Thread(() -> {
            PrivShell.Result r = PrivShell.exec(cmd, 15);
            boolean ok = r != null && !r.timeout && r.code == 0;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!ok) {
                    JinToast.show(this, "系统拒绝了这次改动");
                    return;
                }
                // 不猜结果：重新读一次真值，再重画
                c.enabled = effective(c);
                render();
                JinToast.show(this, (c.enabled ? "已启用 " : "已停用 ") + c.shortName);
            });
        }, "jin-component-toggle").start();
    }

    private TextView hint(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT_SECONDARY, false);
        t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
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
