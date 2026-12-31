package com.jin.freeze.ui;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.shizuku.ShizukuGate;
import com.jin.freeze.core.shizuku.ShizukuInstantStop;
import com.jin.freeze.core.shizuku.ShizukuLite;

/** Shizuku 特权设置区（状态行、划卡/锁屏/后台定时开关及其回调）组件。 */
final class ShizukuZoneUi {

    private ShizukuZoneUi() {
    }

static void addShizukuZoneSection(final FreezeListActivity host, LinearLayout box) {
        Object[] __autoOut_autoOpt708_3 = new Object[9];
        autoOpt708_3(host, box, __autoOut_autoOpt708_3);
        final View statusDot = (View) __autoOut_autoOpt708_3[0];
        final TextView status = (TextView) __autoOut_autoOpt708_3[1];
        LinearLayout[] lockRows = (LinearLayout[]) __autoOut_autoOpt708_3[2];
        LinearLayout[] bgRows = (LinearLayout[]) __autoOut_autoOpt708_3[3];
        LinearLayout swipeRow = (LinearLayout) __autoOut_autoOpt708_3[4];
        LinearLayout swipeChild = (LinearLayout) __autoOut_autoOpt708_3[5];
        LinearLayout lockRow = (LinearLayout) __autoOut_autoOpt708_3[6];
        LinearLayout[] instantRows = (LinearLayout[]) __autoOut_autoOpt708_3[7];
        Object[] __autoOut_autoOpt731_2 = new Object[1];
        autoOpt731_2(host, bgRows, box, lockRow, lockRows, swipeChild, swipeRow,
                instantRows, __autoOut_autoOpt731_2);
        final View[] controls = (View[]) __autoOut_autoOpt731_2[0];
        if (!ShizukuGate.available(host)) {
            setShizukuZoneEnabled(host, controls, false);
            host.setStatusDotColor(statusDot, host.DOT_RED);
            status.setText("Shizuku 未运行，服务暂不可用");
            return;
        }
        // 专属shizuku 与 专属LSPosed 互不排斥：Shizuku 在就正常可用
        ShizukuLite.syncAsync(host);
        status.postDelayed(() -> host.refreshShizukuStatus(status, statusDot), 800);
        // UserService 起不来时会切到 app_process 守护，启动需要几秒，多刷新两次
        status.postDelayed(() -> host.refreshShizukuStatus(status, statusDot), 2600);
        status.postDelayed(() -> host.refreshShizukuStatus(status, statusDot), 6000);
    }

static void autoOpt725_0(final FreezeListActivity host, final TextView status, final View statusDot, final LinearLayout swipeChild, final boolean swipeOn, final LinearLayout swipeRow, final TextView swipeSummary) {
        swipeSummary.setText(TagSelectionSummary.swipe(host));
        swipeChild.addView(host.tagRowView(swipeSummary, false));
        swipeChild.setVisibility(swipeOn ? View.VISIBLE : View.GONE);
        swipeRow.setOnClickListener(v -> {
            boolean next = !ShizukuLite.enabled(host);
            Runnable apply = () -> {
                ShizukuLite.setEnabled(host, next);
                host.okSetValue(v, next ? "已开启" : "已关闭", null);
                swipeChild.setVisibility(next ? View.VISIBLE : View.GONE);
                ShizukuLite.syncAsync(host);
                status.postDelayed(() -> host.refreshShizukuStatus(status, statusDot), 600);
            };
            if (next) {
                host.showEnableHint("sz_swipe", host.szSwipeHint(), apply, null);
            } else {
                apply.run();
            }
        });
    }

static void autoOpt708_3(final FreezeListActivity host, final LinearLayout box, final Object[] __autoOut_autoOpt708_3) {
        LinearLayout statusBox = host.statusRow(host.DOT_YELLOW);
        final View statusDot = statusBox.getChildAt(0);
        final TextView status = (TextView) statusBox.getChildAt(1);
        status.setText("服务：读取中…");
        statusBox.setOnClickListener(v -> host.showShizukuStatusDialog());
        box.addView(statusBox);

        LinearLayout[] instantRows = buildShizukuInstantRows(host, status, statusDot);
        box.addView(instantRows[0]);
        box.addView(instantRows[1]);

        LinearLayout[] swipeRows = buildShizukuSwipeRows(host, status, statusDot);
        LinearLayout[] lockRows = buildShizukuLockRows(host, status, statusDot);
        LinearLayout[] bgRows = buildShizukuBgRows(host, status, statusDot);

        LinearLayout swipeRow = swipeRows[0];
        LinearLayout swipeChild = swipeRows[1];
        LinearLayout lockRow = lockRows[0];
        __autoOut_autoOpt708_3[0] = statusDot;
        __autoOut_autoOpt708_3[1] = status;
        __autoOut_autoOpt708_3[2] = lockRows;
        __autoOut_autoOpt708_3[3] = bgRows;
        __autoOut_autoOpt708_3[4] = swipeRow;
        __autoOut_autoOpt708_3[5] = swipeChild;
        __autoOut_autoOpt708_3[6] = lockRow;
        __autoOut_autoOpt708_3[7] = instantRows;
    }

static void autoOpt696_2(final FreezeListActivity host, final LinearLayout lockRow, final Object[] __autoOut_autoOpt696_2) {
        host.szLockNameBox = lockRow;

        LinearLayout lockChild = host.createVerticalBox();
        lockChild.setTag("ok_raw");
        lockChild.setPadding(Ui.dp(host, 42), 0, 0, Ui.dp(host, 4));
        TextView lockSummary = host.createSecondaryTextLabel();
        lockSummary.setSingleLine(true);
        lockSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lockSummary.setText(TagSelectionSummary.lock(host));
        LinearLayout lockTagRow = host.tagRowView(lockSummary, true);
        lockChild.addView(lockTagRow);

        lockChild.addView(PrivilegeSliderRow.delaySliderRow(host, "锁屏后延时", ShizukuLite.lockDelaySeconds(host),
                false, 0, s -> {
                    ShizukuLite.setLockDelaySeconds(host, s);
                    ShizukuLite.syncAsync(host);
                }));
        lockChild.addView(host.lockUnfreezeRows());
        __autoOut_autoOpt696_2[0] = lockChild;
    }

static void autoOpt698_3(final FreezeListActivity host, final boolean bgOn, final Object[] __autoOut_autoOpt698_3) {
        host.szBgNameBox = null;

        LinearLayout bgChild = host.createVerticalBox();
        bgChild.setTag("ok_raw");
        bgChild.setPadding(Ui.dp(host, 42), 0, 0, Ui.dp(host, 4));
        TextView bgSummary = host.createSecondaryTextLabel();
        bgSummary.setSingleLine(true);
        bgSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bgSummary.setText(TagSelectionSummary.bg(host));
        LinearLayout bgTagRow = host.tagRowView(bgSummary, host.TAG_MODE_BG);
        bgChild.addView(bgTagRow);

        bgChild.addView(PrivilegeSliderRow.delaySliderRow(host, "退到后台后延时", ShizukuLite.bgDelaySeconds(host),
                false, 0, s -> {
                    ShizukuLite.setBgDelaySeconds(host, s);
                    ShizukuLite.syncAsync(host);
                }));
        bgChild.setVisibility(bgOn ? View.VISIBLE : View.GONE);
        __autoOut_autoOpt698_3[0] = bgChild;
    }

static void autoOpt731_2(final FreezeListActivity host, final LinearLayout[] bgRows, final LinearLayout box, final LinearLayout lockRow, final LinearLayout[] lockRows, final LinearLayout swipeChild, final LinearLayout swipeRow, final LinearLayout[] instantRows, final Object[] __autoOut_autoOpt731_2) {
        LinearLayout lockChild = lockRows[1];
        LinearLayout bgRow = bgRows[0];
        LinearLayout bgChild = bgRows[1];
        box.addView(swipeRow);
        box.addView(swipeChild);
        box.addView(bgRow);
        box.addView(bgChild);
        box.addView(lockRow);
        box.addView(lockChild);

        final View[] controls = {instantRows[0], instantRows[1], swipeRow, swipeChild,
                lockRow, lockChild, bgRow, bgChild};
        __autoOut_autoOpt731_2[0] = controls;
    }

    static LinearLayout[] buildShizukuInstantRows(final FreezeListActivity host,
                                                   final TextView status, final View statusDot) {
        final boolean supported = ShizukuInstantStop.supported();
        final boolean compat = ShizukuInstantStop.compatMode(host);
        final boolean on = supported && ShizukuLite.instantStopEnabled(host);
        final String title = compat ? "即止(Shizuku)" : "即停(Shizuku)";
        final LinearLayout row = host.okRow(R.drawable.ic_qp_shizuku,
                title, null,
                !supported ? "本机不支持" : (on ? "已开启" : "已关闭"),
                on ? Ui.color(host, R.color.blue) : null, null);

        LinearLayout child = host.createVerticalBox();
        child.setTag("ok_raw");
        child.setPadding(Ui.dp(host, 42), 0, 0, Ui.dp(host, 2));

        TextView tagSummary = host.createSecondaryTextLabel();
        tagSummary.setSingleLine(true);
        tagSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tagSummary.setText(host.tombLiteController.tombTagSummaryText());
        child.addView(host.tagRowView(tagSummary, host.TAG_MODE_TOMB));

        TextView exemptSummary = host.createSecondaryTextLabel();
        exemptSummary.setSingleLine(true);
        exemptSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        exemptSummary.setText(host.tombLiteController.tombExemptSummary());
        LinearLayout exemptRow = host.tombLiteController.tombSubRowView(
                "不执行即停的应用", exemptSummary,
                () -> host.tombManagerController.showTombExemptManager());
        exemptRow.setTag("ok_raw");
        child.addView(exemptRow);

        TextView systemSummary = host.createSecondaryTextLabel();
        systemSummary.setSingleLine(true);
        systemSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        systemSummary.setText(host.tombLiteController.tombSystemSummary());
        LinearLayout systemRow = host.tombLiteController.tombSubRowView(
                "执行即停的系统应用", systemSummary,
                () -> host.tombManagerController.showTombSystemDialog());
        systemRow.setTag("ok_raw");
        child.addView(systemRow);
        host.tombLiteController.setShizukuSummaryViews(exemptSummary, systemSummary);
        child.setVisibility(on ? View.VISIBLE : View.GONE);

        row.setOnClickListener(v -> {
            if (!supported) {
                host.toast("本机不支持" + title);
                return;
            }
            boolean next = !ShizukuLite.instantStopEnabled(host);
            Runnable apply = () -> {
                ShizukuLite.setInstantStopEnabled(host, next);
                host.okSetValue(v, next ? "已开启" : "已关闭",
                        next ? Ui.color(host, R.color.blue) : null);
                child.setVisibility(next ? View.VISIBLE : View.GONE);
                host.rebindCells();
                ShizukuLite.syncAsync(host);
                status.postDelayed(() -> host.refreshShizukuStatus(status, statusDot), 600);
            };
            if (next) {
                host.showEnableHint("sz_instant", host.szInstantHint(), apply, null);
            } else {
                apply.run();
            }
        });
        return new LinearLayout[]{row, child};
    }

static LinearLayout[] buildShizukuSwipeRows(final FreezeListActivity host, final TextView status, final View statusDot) {
        // 划卡冻结 / 暂停
        final boolean swipeOn = ShizukuLite.enabled(host);
        final LinearLayout swipeRow = host.okRow(R.drawable.ic_qp_shizuku,
                host.channelActionName("划卡"), null,
                swipeOn ? "已开启" : "已关闭",
                swipeOn ? Ui.color(host, R.color.blue) : null, null);
        host.szSwipeNameBox = swipeRow;

        LinearLayout swipeChild = host.createVerticalBox();
        swipeChild.setTag("ok_raw");
        swipeChild.setPadding(Ui.dp(host, 42), 0, 0, Ui.dp(host, 2));
        TextView swipeSummary = host.createSecondaryTextLabel();
        swipeSummary.setSingleLine(true);
        swipeSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        autoOpt725_0(host, status, statusDot, swipeChild, swipeOn, swipeRow, swipeSummary);
        return new LinearLayout[]{swipeRow, swipeChild};
    }

static LinearLayout[] buildShizukuBgRows(final FreezeListActivity host, final TextView status, final View statusDot) {
        // 后台定时冻结：同样跑在 Shizuku 常驻服务里，凚退出或被冻结也继续执行
        final boolean bgOn = ShizukuLite.bgEnabled(host);
        final LinearLayout bgRow = host.okRow(R.drawable.ic_qp_shizuku,
                "后台定时", null,
                bgOn ? "已开启" : "已关闭",
                bgOn ? Ui.color(host, R.color.blue) : null, null);
        Object[] __autoOut_autoOpt698_3 = new Object[1];
        host.autoOpt698_3(bgOn, __autoOut_autoOpt698_3);
        LinearLayout bgChild = (LinearLayout) __autoOut_autoOpt698_3[0];
        bgRow.setOnClickListener(v -> {
            boolean next = !ShizukuLite.bgEnabled(host);
            Runnable apply = () -> {
                ShizukuLite.setBgEnabled(host, next);
                host.okSetValue(v, next ? "已开启" : "已关闭", null);
                bgChild.setVisibility(next ? View.VISIBLE : View.GONE);
                ShizukuLite.syncAsync(host);
                status.postDelayed(() -> host.refreshShizukuStatus(status, statusDot), 600);
            };
            if (next) {
                host.showEnableHint("sz_bg", host.szBgHint(), apply, null);
            } else {
                apply.run();
            }
        });
        return new LinearLayout[]{bgRow, bgChild};
    }

static LinearLayout[] buildShizukuLockRows(final FreezeListActivity host, final TextView status, final View statusDot) {
        // 锁屏冻结 / 暂停
        final boolean lockOn = ShizukuLite.lockEnabled(host);
        final LinearLayout lockRow = host.okRow(R.drawable.ic_qp_shizuku,
                host.channelActionName("锁屏"), null,
                lockOn ? "已开启" : "已关闭",
                lockOn ? Ui.color(host, R.color.blue) : null, null);
        Object[] __autoOut_autoOpt696_2 = new Object[1];
        host.autoOpt696_2(lockRow, __autoOut_autoOpt696_2);
        LinearLayout lockChild = (LinearLayout) __autoOut_autoOpt696_2[0];
        lockChild.setVisibility(lockOn ? View.VISIBLE : View.GONE);
        lockRow.setOnClickListener(v -> {
            boolean next = !ShizukuLite.lockEnabled(host);
            Runnable apply = () -> {
                ShizukuLite.setLockEnabled(host, next);
                host.okSetValue(v, next ? "已开启" : "已关闭", null);
                lockChild.setVisibility(next ? View.VISIBLE : View.GONE);
                ShizukuLite.syncAsync(host);
                status.postDelayed(() -> host.refreshShizukuStatus(status, statusDot), 600);
            };
            if (next) {
                host.showEnableHint("sz_lock", host.szLockHint(), apply, null);
            } else {
                apply.run();
            }
        });
        return new LinearLayout[]{lockRow, lockChild};
    }

static void setShizukuZoneEnabled(final FreezeListActivity host, View[] controls, boolean enabled) {
        for (View v : controls) {
            host.setEnabledDeep(v, enabled);
        }
    }

static String shizukuFeatureHint(final FreezeListActivity host, String title, String action) {
        return "「" + title + "」\n"
                + "·作用：" + action + "，按勾选的分组生效。\n"
                + "·提示：该功能使用Shizuku(shell)进程，无需凚在后台也可执行；";
    }

static boolean shizukuZoneAvailable(final FreezeListActivity host) {
        return !AuthMode.DHIZUKU.equals(AuthMode.get(host))
                && ShizukuGate.installed(host) && ShizukuGate.authorized()
                && ShizukuGate.available(host);
    }
}
