package com.jin.freeze.ui;

import android.content.Intent;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.jin.freeze.R;
import com.jin.freeze.core.PermissionBackup;
import com.jin.freeze.core.PrivShell;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 权限管理：长按图标 → 应用管理里的「权限管理」。
 *
 * <p>移植自搞机助手「玩机综合区 → 权限与后台」的单应用部分：电池优化白名单 +
 * 四个真正影响后台存活的 appops。原版用 su；这里统一走 {@link PrivShell}：
 * Root 优先，其次已授权的 Shizuku（shell/root 身份）；纯免 root 与 Dhizuku
 * 不提供 shell 写入能力，页面只给提示，不摆一排点了没反应的开关。
 *
 * <p>持久化口径：所有改动直接写系统 appops / deviceidle 配置，立即生效；同时把用户
 * 主动改过的目标值留一份本地恢复副本（{@link PermissionBackup}），重新打开凚拿到
 * Root / Shizuku 后补偿一次，用于系统重启后恢复原设定。页面展示仍从系统实时回读。
 */
public class PermissionManageActivity extends JinPanelActivity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_LABEL = "label";

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private static final String[] OPS = {
            "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND", "WAKE_LOCK", "START_FOREGROUND"
    };
    private static final String[] OP_LABELS = {"后台运行", "后台启动链", "唤醒锁", "前台服务"};

    private String pkg = "";
    private String appLabel = "";
    private TextView status;
    private LinearLayout rowsBox;
    private final Map<String, String> modes = new HashMap<>();

    private boolean shellOk;
    private boolean whitelisted;
    private boolean busy;
    private String channel = "";

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("权限管理");
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));

        Intent in = getIntent();
        pkg = in == null ? "" : in.getStringExtra(EXTRA_PKG);
        appLabel = in == null ? "" : in.getStringExtra(EXTRA_LABEL);
        if (pkg == null) {
            pkg = "";
        }
        if (TextUtils.isEmpty(appLabel)) {
            appLabel = pkg;
        }

        addAppHeader(body, pkg, appLabel);
        status = note("正在读取系统权限状态…");
        status.setVisibility(View.GONE);
        // 参照组件页说明行：这句状态文字与上面图标/名称头部松开一点(6dp)，
        // 左缘补 4dp 与头部图标左缘对齐(head 左内边距 4dp，图标是第一个子元素)
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Ui.dp(this, 6);
        sLp.leftMargin = Ui.dp(this, 4);
        body.addView(status, sLp);

        rowsBox = new LinearLayout(this);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(rowsBox);

        IO.execute(this::load);
    }

    private void load() {
        // id 是真正的能力探测：Root 返回 uid=0，Shizuku 通常返回 uid=2000(shell)，
        // Dhizuku / 未授权时 PrivShell.exec 直接返回失败。不靠「界面显示已授权」猜。
        PrivShell.Result probe = PrivShell.exec("id", 6);
        if (probe == null || probe.code != 0 || probe.out == null
                || !probe.out.contains("uid=")) {
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                shellOk = false;
                status.setVisibility(View.VISIBLE);
                status.setText("当前没有可用的特权 shell：需要 Root 或已授权 Shizuku。");
                rowsBox.removeAllViews();
                rowsBox.addView(note("本页只认系统真实状态，不保存本地开关副本；授权后可重新进入管理。"));
            });
            return;
        }

        // 之前设置过且系统重启后被还原：拿到权限先按本地目标值补写一次，再回读展示。
        PermissionBackup.restoreIfNeeded(this);
        final String label = PrivShell.label();
        final boolean wl = readWhitelisted();
        final Map<String, String> now = readOps();
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            shellOk = true;
            channel = label;
            whitelisted = wl;
            modes.clear();
            modes.putAll(now);
            status.setVisibility(View.VISIBLE);
            status.setText("当前权限；" + channel + "\n重启后，打开凚且获得Shizuku，即可恢复原设置。");
            renderRows();
        });
    }

    private boolean readWhitelisted() {
        PrivShell.Result r = PrivShell.exec("dumpsys deviceidle whitelist", 15);
        if (r == null || r.out == null) {
            return false;
        }
        for (String line : r.out.split("\n")) {
            String[] parts = line.trim().split(",");
            if (parts.length >= 2 && parts[1].trim().equals(pkg)) {
                return true;
            }
        }
        return false;
    }

    /** 一次查回四个关键操作，返回 OP → allow/ignore/default。 */
    private Map<String, String> readOps() {
        Map<String, String> map = new HashMap<>();
        StringBuilder sb = new StringBuilder();
        for (String op : OPS) {
            sb.append("echo \"@@").append(op).append("@@$(appops get ").append(pkg).append(' ')
                    .append(op).append(" 2>/dev/null | tr '\\n' ' ')\"; ");
        }
        PrivShell.Result r = PrivShell.exec(sb.toString(), 20);
        String out = r == null ? "" : (r.out == null ? "" : r.out);
        for (String line : out.split("\n")) {
            String s = line.trim();
            if (!s.startsWith("@@")) {
                continue;
            }
            int end = s.indexOf("@@", 2);
            if (end <= 2) {
                continue;
            }
            String op = s.substring(2, end);
            map.put(op, parseMode(s.substring(end + 2).trim()));
        }
        return map;
    }

    private static String parseMode(String s) {
        if (s == null || s.isEmpty()) {
            return "default";
        }
        int i = s.indexOf(':');
        String rest = i >= 0 ? s.substring(i + 1).trim() : s;
        int sp = rest.indexOf(' ');
        if (sp > 0) {
            rest = rest.substring(0, sp);
        }
        int sc = rest.indexOf(';');
        if (sc > 0) {
            rest = rest.substring(0, sc);
        }
        rest = rest.trim().toLowerCase(Locale.US);
        if (rest.equals("allow") || rest.equals("ignore") || rest.equals("deny")) {
            return rest;
        }
        return "default";
    }

    private void renderRows() {
        rowsBox.removeAllViews();
        if (!shellOk) {
            return;
        }
        rowsBox.addView(Ui.sectionTitle(this, "电池优化"));
        rowsBox.addView(opRow("电池优化白名单",
                whitelisted ? "已加入，不受 Doze 后台限制" : "未加入，息屏后会被系统限制",
                whitelisted,                       // 开=已加入白名单
                () -> toggleWhitelist(!whitelisted)));

        rowsBox.addView(Ui.sectionTitle(this, "后台权限"));
        for (int i = 0; i < OPS.length; i++) {
            final String op = OPS[i];
            String mode = modes.get(op);
            if (mode == null) {
                mode = "default";
            }
            final String target = "allow".equals(mode) ? "ignore" : "allow";
            rowsBox.addView(opRow(OP_LABELS[i], opDesc(op, mode),
                    "allow".equals(mode),          // 开=允许，关=禁止
                    () -> setOp(op, target)));
        }
    }

    private static String opDesc(String op, String mode) {
        // 四项后台权限的小字统一用大白话：当前允许/禁止 + 这项具体允许做什么。
        String act;
        switch (op) {
            case "RUN_IN_BACKGROUND":     act = "在后台运行"; break;
            case "RUN_ANY_IN_BACKGROUND": act = "被拉起"; break;
            case "WAKE_LOCK":             act = "阻止设备休眠"; break;
            case "START_FOREGROUND":      act = "启动前台服务"; break;
            default:                      act = null; break;
        }
        if (act != null) {
            switch (mode) {
                case "allow":
                    return "当前允许，允许" + act;
                case "ignore":
                case "deny":
                    return "当前禁止，不允许" + act;
                default:
                    return "当前默认，跟随系统策略";
            }
        }
        switch (mode) {
            case "allow":
                return "当前允许，不受该项限制";
            case "ignore":
                return "当前禁止，后台会被系统限制";
            case "deny":
                return "当前拒绝";
            default:
                return "当前默认，跟随系统策略";
        }
    }

    private void toggleWhitelist(final boolean target) {
        if (busy) {
            return;
        }
        busy = true;
        status.setText("正在写入系统设置…");
        IO.execute(() -> {
            PrivShell.Result r = PrivShell.exec(
                    "dumpsys deviceidle whitelist " + (target ? "+" : "-") + pkg, 15);
            final boolean now = readWhitelisted();
            final boolean ok = now == target && r != null && r.code == 0;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    busy = false;
                    return;
                }
                busy = false;
                if (ok) {
                    whitelisted = now;
                    PermissionBackup.saveWhitelist(this, pkg, now);
                    status.setText("当前通道：" + channel + " · 已写入系统设置，重启保留。");
                    renderRows();
                    JinToast.show(this, target ? "已加入电池优化白名单" : "已移出白名单");
                } else {
                    renderRows();
                    JinToast.show(this, "未生效，请确认当前通道有权限修改系统设置", Toast.LENGTH_LONG);
                }
            });
        });
    }

    private void setOp(final String op, final String target) {
        if (busy) {
            return;
        }
        busy = true;
        status.setText("正在写入系统设置…");
        IO.execute(() -> {
            PrivShell.Result r = PrivShell.exec("appops set " + pkg + " " + op + " " + target, 15);
            final Map<String, String> now = readOps();
            final boolean ok = target.equals(now.get(op)) && r != null && r.code == 0;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    busy = false;
                    return;
                }
                busy = false;
                modes.clear();
                modes.putAll(now);
                if (ok) {
                    PermissionBackup.saveOp(this, pkg, op, target);
                    status.setText("当前通道：" + channel + " · 已写入系统设置，重启保留。");
                    renderRows();
                    JinToast.show(this, "已写入，重启后仍保留");
                } else {
                    renderRows();
                    JinToast.show(this, "写入未生效（该权限可能被系统固定）", Toast.LENGTH_LONG);
                }
            });
        });
    }

    private TextView note(String text) {
        TextView t = Ui.text(this, text, 11, Ui.TEXT_SECONDARY, false);
        // 行距对齐组件页那两行灰字（「共 N 个组件」+「Root可操作…」）：
        // 那两行中间是 2dp 下内边距 + 4dp 上内边距 = 6dp，这里单条折行的状态文字补同样的 6dp
        t.setLineSpacing(Ui.dp(this, 6), 1f);
        t.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    /** 一行权限：左侧标题+说明，右侧滑块开关（组件页同款）；整行可点切换。 */
    private View opRow(String title, String desc, boolean on, Runnable click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // 与应用详情的字段行同一套对齐：左侧补 6dp，与分组标题(leftMargin 6dp)左缘齐
        row.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), 0, Ui.dp(this, 8));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(Ui.text(this, title, 14, Ui.TEXT_PRIMARY, false));
        TextView d = Ui.text(this, desc, 11, Ui.TEXT_SECONDARY, false);
        d.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.topMargin = Ui.dp(this, 3);
        left.addView(d, dl);
        row.addView(left, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右侧滑块开关：与组件页 compRow 同一套（开=主题蓝、关=浅灰）
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Ui.dp(this, 30), Ui.dp(this, 14));
        slp.leftMargin = Ui.dp(this, 10);
        row.addView(switchView(on), slp);

        row.setClickable(true);
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setOnClickListener(v -> click.run());
        return row;
    }

    /** 简单风格开关：横向圆角轨道 + 白色圆钮（照搬组件页 ComponentListActivity.switchView）。 */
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
}