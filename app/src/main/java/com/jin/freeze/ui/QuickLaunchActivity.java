package com.jin.freeze.ui;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.relay.RelayConfig;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;

import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.LaunchTarget;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.SuspendSupport;
import com.jin.freeze.core.lsp.SwipeFreeze;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.jin.freeze.core.auth.root.RootFreeze;

/**
 * 桌面快捷方式的启动中转：快捷方式 Intent 只带 key，这里取回真实目标再启动。
 * 导出页面直接 startActivity，未导出页面按「root 强启」开关走 su。
 * <p>静默口径照 Hail 的 ApiActivity：整页是全屏透明的空壳（{@code Theme.Jin.Trampoline}，
 * 不铺底、不画预览窗、无进出动画），不做任何窗口尺寸把戏 —— 窗口一旦变成 floating / 1×1，
 * 桌面就会退回「应用打开」那套图标放大动画，看着像凚被整个拉起来了。
 * 空壳只是留在 top 让自定义提示能上屏，不加它反而是后台弹不出提示。
 */
public class QuickLaunchActivity extends Activity {

    public static final String EXTRA_KEY = "key";
    /** 静态/动态快捷方式：打开冻结列表 / 对名单整批冻结 / 整批解冻。 */
    public static final String ACTION_OPEN_FREEZE_LIST = "com.jin.freeze.action.OPEN_FREEZE_LIST";
    public static final String ACTION_FREEZE_ALL = "com.jin.freeze.action.FREEZE_ALL";
    public static final String ACTION_UNFREEZE_ALL = "com.jin.freeze.action.UNFREEZE_ALL";
    /** 自身快捷方式：无动画打开原本的半屏列表，与长按图标「打开列表」同链。 */
    public static final String ACTION_OPEN_PANEL_FLOAT = "com.jin.freeze.action.OPEN_PANEL_FLOAT";
    /** 旧版自绘悬浮入口的 action：仅用于兼容已 pin 的桌面图标，现按 OPEN_PANEL_FLOAT 同链处理。 */
    public static final String ACTION_OPEN_PANEL_OVERLAY = "com.jin.freeze.action.OPEN_PANEL_OVERLAY";
    /** 自身快捷方式：开 / 关隐藏应用（与磁贴同一个开关，临时关闭保留账本）。 */
    public static final String ACTION_HIDE_ON = "com.jin.freeze.action.HIDE_ON";
    public static final String ACTION_HIDE_OFF = "com.jin.freeze.action.HIDE_OFF";
    /** 自身快捷方式：开 / 关白名单总开关。 */
    public static final String ACTION_WL_ON = "com.jin.freeze.action.WL_ON";
    public static final String ACTION_WL_OFF = "com.jin.freeze.action.WL_OFF";
    /** 自身快捷方式：只锁屏 / 冻结全部再锁屏。 */
    public static final String ACTION_LOCK = "com.jin.freeze.action.LOCK";
    public static final String ACTION_LOCK_FREEZE = "com.jin.freeze.action.LOCK_FREEZE";

    /**
     * 只对勾选分组下的应用执行（「凚自身快捷方式」用）。
     * 不带这个 extra 就是整份名单全量执行，与桌面自带的一键冻结/解冻完全一致。
     *
     * <p>必须是 {@code String[]}：快捷方式的 Intent 会被系统转成 PersistableBundle，
     * {@code ArrayList<String>} 属于不支持的类型，build() 时直接抛
     * 「Bad value in PersistableBundle」，整个进程崩掉。
     */
    public static final String EXTRA_TAGS = "tags";
    /**
     * 只对指定实例键执行（桌面大文件夹小组件的压制/解禁按钮用）。
     * 与 {@link #EXTRA_TAGS} 同样只是先收窄名单，后面的冻结保护、分身、暂停/停用通道
     * 和结果核对全部复用整批逻辑。
     */
    public static final String EXTRA_KEYS = "keys";

    /**
     * 与列表一致：勾了「去掉 toast 提示」后不再弹任何短提示。
     * 2026-12-10 用户口径「给我恢复之前的 196 的」——照 2.10.26（v196）原样用系统文本 toast。
     */
    private void toast(CharSequence text) {
        if (getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.HIDE_TOASTS, false)) {
            return;
        }
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dispatchIntent();
    }

    /**
     * 小组件 item 点击也走 ACTION_LAUNCH：收壳时顺手刷新桌面大文件夹，
     * 让刚解冻的应用图标从灰变彩。普通快捷方式带不带这个 extra，不增加开销。
     */
    @Override
    public void finish() {
        try {
            Intent in = getIntent();
            if (in != null && in.getBooleanExtra(
                    com.jin.freeze.widget.JinFolderWidgetProvider.EXTRA_FROM_WIDGET, false)) {
                com.jin.freeze.widget.JinFolderWidgetService.invalidateCloneStateCache();
                com.jin.freeze.widget.JinFolderWidgetProvider.refreshAll(this);
            }
        } catch (Throwable ignored) {
        }
        super.finish();
    }

    /**
     * 空壳还在 top 时（清单里是 singleInstance）再点一次图标走这里。
     * 不转发的话第二次点击会被当成就地复用、动作被吞掉。
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        dispatchIntent();
    }

    /** 按 action 分发：壳只负责执行，执行完自己收掉。 */
    private void dispatchIntent() {
        String action = getIntent() == null ? null : getIntent().getAction();
        if (ACTION_FREEZE_ALL.equals(action) || ACTION_UNFREEZE_ALL.equals(action)) {
            silentShell();
            // 先收壳、重活丢工作线程：2026-12-10 实测（90da6fe 逐帧录屏）——
            // quitShell 后 onCreate 立即返回 = 零白卡；finish 后仍同步占住主线程 400ms = 白卡播满。
            // 提示按系统标准做法用 Toast.makeText（同 Hail / 2.10.26），见 capsule。
            quitShell();
            runAsync(new Runnable() {
                @Override public void run() {
                    handleBatchAction(ACTION_FREEZE_ALL.equals(action));
                }
            });
            return;
        }
        if (ACTION_HIDE_ON.equals(action) || ACTION_HIDE_OFF.equals(action)
                || ACTION_WL_ON.equals(action) || ACTION_WL_OFF.equals(action)) {
            silentShell();
            quitShell();
            runAsync(new Runnable() {
                @Override public void run() {
                    handleSwitchAction(action);
                }
            });
            return;
        }
        if (ACTION_LOCK.equals(action) || ACTION_LOCK_FREEZE.equals(action)) {
            // 锁屏不需要提示（屏都熄了），跑完直接收壳
            silentShell();
            quitShell();
            runAsync(new Runnable() {
                @Override public void run() {
                    handleLockAction(ACTION_LOCK_FREEZE.equals(action));
                }
            });
            return;
        }
        if (ACTION_OPEN_FREEZE_LIST.equals(action)) {
            // 快捷方式打开的是半屏形态；半屏/全屏/隐藏后台已合并为同一个主界面，
            // 这里强制半屏并把「隐藏最近任务」交给主界面运行时同步任务属性。
            Intent open = new Intent(this, FreezeListActivity.class)
                    .putExtra(FreezeListActivity.EXTRA_FORCE_PANEL, true)
                    // 从快捷方式进列表也走一次权限检查：Shizuku 未授权时自动申请，
                    // 否则用户只从快捷方式进来会一直不在 Shizuku 的授权列表里
                    .putExtra(FreezeListActivity.EXTRA_CHECK_PRIV, true)
                    // 与桌面图标入口一致：半屏是透明窗口，先清掉旧任务里残留的页面
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            if (getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                    .getBoolean(com.jin.freeze.core.PrefKeys.HIDE_RECENTS, false)) {
                open.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            }
            startActivity(open);
            finish();
            return;
        }
        if (ACTION_OPEN_PANEL_FLOAT.equals(action) || ACTION_OPEN_PANEL_OVERLAY.equals(action)) {
            // 旧版自绘悬浮入口已下线，已 pin 的图标仍按同一条链路打开原本半屏，避免落到「冻结全部」。
            // 第③版：透明壳立即收掉，服务补授悬浮窗权限后以无动画 Intent 拉起原本半屏，
            // 原页面在窗口 attach 后把窗口类型切成 TYPE_APPLICATION_OVERLAY，像悬浮层直接弹出。
            silentShell();
            Intent launch = new Intent(this, FloatPanelService.class)
                    .putExtra(FloatPanelService.EXTRA_FROM_SHORTCUT, true);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(launch);
            } else {
                startService(launch);
            }
            quitShell();
            return;
        }
        if (ShortcutPin.ACTION_LAUNCH.equals(action)) {
            String pkgKey = getIntent().getStringExtra(ShortcutPin.KEY_PACKAGE);
            if (pkgKey != null && !pkgKey.isEmpty()) {
                launchApp(pkgKey);
                return;
            }
            // 早期版本建的页面级快捷方式：action 借用了「整个应用」那个，但只带 EXTRA_KEY。
            // 这里不 return，让它落到下面的 key 分支，老图标照样能点开。
        }
        String key = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_KEY);
        LaunchTarget.Target t = LaunchTarget.launchKeyTarget(this, key);
        if (t == null) {
            toast("目标已不存在");
            finish();
            return;
        }
        // 双开页面快捷方式：直接按目标用户走分身启动，不能当主用户打开（否则落到双开选择框）
        if (!t.shell() && t.user != 0) {
            launchClonePage(t);
            return;
        }
        // 冻结/暂停状态下的应用：先走同步解冻通道，再直接打开（不把透明壳留在屏幕上等线程）
        if (!t.shell() && blockedLocal(t.pkg)) {
            thawAndLaunch(t);
            return;
        }
        finishWith(t);
    }

    /** 双开页面快捷方式：按 Target.user 直接拉起，带 JIN_OPEN 跳过暂停确认。 */
    private void launchClonePage(final LaunchTarget.Target t) {
        com.jin.freeze.core.LaunchTarget.rememberClone(this, t.pkg, true);
        if (com.jin.freeze.core.AuthMode.isDhizuku(this)) {
            toast("打开分身需要 Root 或 Shizuku 权限，请先打开凚完成授权");
            finish();
            return;
        }
        boolean keepIcon = getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON, false);
        boolean pause = com.jin.freeze.core.FreezeStyle.usePause(
                this, com.jin.freeze.core.AppKey.instanceKey(t.pkg, t.user), t.pkg, keepIcon);
        if (pause) {
            SuspendSupport.cliBatch(this, java.util.Collections.singletonList(t.pkg), null, false, t.user);
        }
        String comp = t.pkg + "/" + t.cls;
        String cmd = (pause ? "" : "pm enable --user " + t.user + " " + t.pkg + " >/dev/null 2>&1; ")
                + "am start --user " + t.user + " -n " + comp
                + " --ez " + LaunchTarget.EXTRA_JIN_OPEN + " true";
        // 与主应用快捷方式一致：同步等启动完成，QuickLaunchActivity 不落第一帧，
        // 桌面图标放大动画会被目标窗口直接接替，不会“放大→回桌面→再打开”。
        PrivShell.Result r = PrivShell.execFast(cmd, 5);
        boolean failed = r == null || r.timeout || r.code == -1 || r.out == null
                || r.out.contains("Error") || r.out.contains("Exception");
        if (failed) {
            toast("分身页面启动失败，请确认凚的 Root / Shizuku 权限已授权");
        } else {
            thawCompanions(t.pkg);
        }
        finish();
    }

    /** 纯包名：兼容快捷方式里的「pkg@999」分身实例键。 */
    private static String packagePart(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    /** 实例用户号：主用户 0，双开/分身是 999 等。 */
    private static int userIdPart(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        if (at >= 0) {
            try {
                return Integer.parseInt(key.substring(at + 1).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    /** 快捷方式热路径的冻结判断：只看本地 enabled + 暂停缓存，不在主线程跑 dumpsys。 */
    private boolean blockedLocal(String pkg) {
        if (!LaunchTarget.enabled(this, pkg)) {
            return true;
        }
        if (DhizukuGate.onlyFast(this)) {
            return Boolean.TRUE.equals(SuspendSupport.suspendedOne(pkg));
        }
        return SuspendSupport.cached(this).contains(pkg);
    }

    /** 解冻主用户的一个包：走 SuspendSupport（pm + CLI 兜底），Dhizuku-only 走取消暂停。 */
    private void thawMain(String pkg) {
        if (DhizukuGate.onlyFast(this)) {
            SuspendSupport.unsuspend(pkg);
        } else {
            // pm unsuspend 只能撤 pm 自己建的暂停；凚的 root 通道/锁屏/划卡建的是
            // suspender=com.android.shell，必须由 SuspendSupport 按真值再用 CLI 撤一次
            SuspendSupport.unsuspend(pkg);
            PrivShell.exec("pm enable --user 0 " + pkg, 30);
        }
    }

    /**
     * 快捷方式热路径同步解冻（对齐 Hail 的 ApiActivity）：
     * 暂停直接走 Shizuku binder / 一次 CLI 的真值撤销，仅当确实被停用时才补 pm enable，
     * 不再先 pm unsuspend 再反复 dumpsys 轮询。成功即清掉本地暂停缓存，下次点开直接走普通快路径。
     */
    private boolean thawMainSync(String pkg, boolean disabled, boolean suspended) {
        boolean ok = true;
        if (suspended) {
            PrivShell.Result r = SuspendSupport.unsuspendFast(this, pkg, 0);
            if (r == null || r.code != 0) {
                ok = false;
            } else {
                SuspendSupport.forget(this, pkg);
            }
        }
        if (disabled && !DhizukuGate.onlyFast(this)) {
            if (!SuspendSupport.enableFast(this, pkg, 0)) {
                ok = false;
            }
        }
        return ok;
    }

    /**
     * 主应用配了副应用时，从桌面图标 / 快捷方式 / 磁贴进来的启动也要把副应用一起解冻。
     *
     * <p>凚列表里点主应用本来就会连带解冻，但桌面这条路走的是这里：只解冻被点的那个包，
     * 副应用留在冻结里，表现就是「列表里点能解冻副应用，桌面点不行」。
     * 副应用一律丢后台，不挡启动。
     */
    private void thawCompanions(final String mainKey) {
        final List<String> subs = com.jin.freeze.core.CompanionPairs.subsOf(this, mainKey);
        if (subs.isEmpty()) {
            return;
        }
        new Thread(() -> {
            for (String sub : subs) {
                String subPkg = packagePart(sub);
                int subUser = userIdPart(sub);
                if (subPkg == null || subPkg.isEmpty() || subPkg.equals(packagePart(mainKey))) {
                    continue;
                }
                try {
                    if (DhizukuGate.onlyFast(this)) {
                        SuspendSupport.unsuspend(subPkg);
                    } else {
                        SuspendSupport.unsuspend(subPkg);
                        PrivShell.exec("pm enable --user " + subUser + " " + subPkg, 20);
                    }
                } catch (Throwable ignored) {
                }
            }
        }, "jin-thaw-subs").start();
    }

    /** 照搬 Hail 的 launchApp：冻结先解冻，再用系统启动入口拉起；分身按自己的用户启动。 */
    private void launchApp(String key) {
        final String pkg = packagePart(key);
        final int userId = userIdPart(key);
        if (pkg == null || !pkg.matches("[A-Za-z0-9._]+")) {
            toast("该应用没有可启动的界面");
            finish();
            return;
        }
        if (userId != 0) {
            launchCloneApp(pkg, userId);
            return;
        }
        // 照 Hail 的 launchApp：冻结判断/解冻/startActivity 全都在 onCreate 里同步完成，
        // 壳还没进可见帧就把目标应用拉起来，桌面不会先播一段快捷图标放大动画。
        // 判断只用本地状态（PackageManager enabled + 自己的暂停缓存），不在热路径 dumpsys。
        boolean disabled = !LaunchTarget.enabled(this, pkg);
        boolean suspended = DhizukuGate.onlyFast(this)
                ? Boolean.TRUE.equals(SuspendSupport.suspendedOne(pkg))
                : SuspendSupport.cached(this).contains(pkg);
        boolean blocked = disabled || suspended;
        boolean clone = LaunchTarget.hasClone(this, pkg);
        if (!blocked && !clone) {
            Intent launch = LaunchTarget.appLaunchIntent(this, pkg);
            if (launch == null) {
                toast("该应用没有可启动的界面");
            } else {
                startActivity(launch);
                notifyLiteShortcut(pkg, false);
            }
            finish();
            return;
        }
        if (blocked) {
            boolean ok = thawMainSync(pkg, disabled, suspended);
            if (!clone) {
                Intent launch = LaunchTarget.appLaunchIntent(this, pkg);
                if (launch == null) {
                    toast("该应用没有可启动的界面");
                } else if (!ok) {
                    toast("解冻失败，无法打开");
                } else {
                    startActivity(launch);
                    notifyLiteShortcut(pkg, true);
                }
                finish();
                return;
            }
            if (ok && !com.jin.freeze.core.AuthMode.isDhizuku(this)) {
                Intent launch = LaunchTarget.appLaunchIntent(this, pkg);
                if (launch != null && shellStartMain(pkg, launch)) {
                    thawCompanions(pkg);
                    notifyLiteShortcut(pkg, true);
                    finish();
                    return;
                }
            }
        }
        new Thread(() -> {
            final boolean wasBlocked = disabled || suspended;
            if (wasBlocked) {
                thawMain(pkg);
                for (int i = 0; i < 20; i++) {
                    if (LaunchTarget.enabled(this, pkg) && !stillSuspended(pkg)) {
                        break;
                    }
                    SystemClock.sleep(120);
                }
            }
            final Intent launch = LaunchTarget.appLaunchIntent(this, pkg);
            final boolean hasCloneNow = LaunchTarget.hasClone(this, pkg);
            boolean started = false;
            // 这个包在 999 有双开时，直接 startActivity 会被 HyperOS 弹「主应用/双开」选择框：
            // 用 shell 明确 --user 0 启动，点一次就进主应用。没有双开仍走系统直启，保速度。
            if (hasCloneNow && launch != null && !com.jin.freeze.core.AuthMode.isDhizuku(this)) {
                started = shellStartMain(pkg, launch);
            }
            final boolean explicit = started;
            runOnUiThread(() -> {
                if (explicit) {
                    notifyLiteShortcut(pkg, wasBlocked);
                    finish();
                    return;
                }
                if (launch == null) {
                    toast("该应用没有可启动的界面");
                    finish();
                    return;
                }
                startActivity(launch);
                notifyLiteShortcut(pkg, wasBlocked);
                finish();
            });
        }, "jin-launch-app").start();
    }

    /** shell 明确以主用户启动，带 JIN_OPEN 标记（避免双开选择框与暂停提示）。 */
    private boolean shellStartMain(final String pkg, final Intent launch) {
        if (launch == null || launch.getComponent() == null) {
            return false;
        }
        String comp = launch.getComponent().flattenToShortString();
        PrivShell.Result r = PrivShell.execFast("am start --user 0 -n " + comp
                + " --ez " + LaunchTarget.EXTRA_JIN_OPEN + " true", 15);
        return r != null && !r.timeout && r.out != null
                && !r.out.contains("Error") && !r.out.contains("Exception");
    }

    /** 分身快捷方式：在它自己的用户空间撤销暂停/启用，再用 am start --user 拉起。 */
    private void launchCloneApp(String pkg, int userId) {
        com.jin.freeze.core.LaunchTarget.rememberClone(this, pkg, true);
        // 分身必须借 root / Shizuku 才能跨用户启动，没授权时给出明确提示而不是静默退出
        if (com.jin.freeze.core.AuthMode.isDhizuku(this)) {
            toast("打开分身需要 Root 或 Shizuku 权限，请先打开凚完成授权");
            finish();
            return;
        }
        boolean keepIcon = getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON, false);
        boolean pause = com.jin.freeze.core.FreezeStyle.usePause(
                this, com.jin.freeze.core.AppKey.instanceKey(pkg, userId), pkg, keepIcon);
        if (pause) {
            SuspendSupport.cliBatch(this, java.util.Collections.singletonList(pkg), null, false, userId);
        }
        // am start 的 -p 隐式解析在 --user 999 下解析不到已停用/刚启用的分身（实测报 unable to resolve），
        // 要改成 resolve-activity + 显式 -n；先 pm enable，再解析，最后 am start，全部放在一次 su 里。
        String cmd = (pause ? "" : "pm enable --user " + userId + " " + pkg + " >/dev/null 2>&1; ")
                + "comp=$(cmd package resolve-activity --brief --user " + userId
                + " -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p " + pkg
                + " | tail -n 1); "
                + "am start --user " + userId + " -n \"$comp\""
                + " --ez " + LaunchTarget.EXTRA_JIN_OPEN + " true";
        // 与主应用一样同步执行：QuickLaunchActivity 在 onCreate 里等分身穿好任务再返回，
        // 不先落透明帧，避免桌面把快捷方式图标放大过渡后撤回主页再打开。
        PrivShell.Result start = PrivShell.execFast(cmd, 5);
        boolean failed = start == null || start.timeout || start.code == -1 || start.out == null
                || start.out.contains("Error") || start.out.contains("Exception")
                || start.out.contains("No activity") || start.out.contains("Unknown");
        if (failed) {
            // 合并命令异常时退回旧的两段解析，尽量把分身打开
            String comp = resolveCloneComponent(pkg, userId);
            if (comp != null) {
                start = PrivShell.execFast("am start --user " + userId + " -n " + comp
                        + " --ez " + LaunchTarget.EXTRA_JIN_OPEN + " true", 4);
                failed = start == null || start.timeout || start.code == -1 || start.out == null
                        || start.out.contains("Error") || start.out.contains("Exception");
            }
        }
        if (failed) {
            toast("分身启动失败，请确认凚的 Root / Shizuku 权限已授权");
        }
        finish();
    }

    /** 在分身用户下解析启动组件（「包/类」）；解析不到返回 null。 */
    private String resolveCloneComponent(String pkg, int userId) {
        // 注意必须带 -a/-c/-p：resolve-activity 的位置参数是 URI，不是包名
        PrivShell.Result r = PrivShell.execFast("cmd package resolve-activity --brief --user "
                + userId + " -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "
                + pkg + " | tail -n 1", 10);
        String out = r.out == null ? "" : r.out.trim();
        if (out.contains("/")) {
            return out;
        }
        Intent i = LaunchTarget.appLaunchIntent(this, pkg);
        return i == null || i.getComponent() == null ? null
                : i.getComponent().flattenToShortString();
    }

    private void finishWith(LaunchTarget.Target t) {
        finishWith(t, false);
    }

    private void finishWith(LaunchTarget.Target t, boolean wasBlocked) {
        // 主用户页面快捷方式：包有双开时，系统直接 startActivity 同样会弹选择框。
        // 这里用 shell 明确 --user 0 打开这个页面；没双开的包继续走原来的快路径。
        if (!t.shell() && t.user == 0 && LaunchTarget.hasClone(this, t.pkg)
                && !com.jin.freeze.core.AuthMode.isDhizuku(this)) {
            final String pkg = t.pkg;
            PrivShell.Result r = PrivShell.execFast("am start --user 0 -n "
                    + t.pkg + "/" + t.cls
                    + " --ez " + LaunchTarget.EXTRA_JIN_OPEN + " true", 5);
            boolean ok = r != null && !r.timeout && !r.out.contains("Error")
                    && !r.out.contains("Exception");
            if (ok) {
                thawCompanions(pkg);
                notifyLiteShortcut(pkg, wasBlocked);
                finish();
            } else {
                fallbackFinishWith(t, wasBlocked);
            }
            return;
        }
        fallbackFinishWith(t, wasBlocked);
    }

    private void fallbackFinishWith(LaunchTarget.Target t, boolean wasBlocked) {
        int result = LaunchTarget.launch(this, t, true);
        if (result != LaunchTarget.OK) {
            toast(LaunchTarget.problemText(result));
        } else {
            // 主应用起来了，副应用在后台一起解冻（与凚列表里的联动一致）
            thawCompanions(t.pkg);
            notifyLiteShortcut(t.pkg, wasBlocked);
        }
        finish();
    }

    /** 快捷方式免解已并入无感跳转：启动前确实解冻过，就通知常驻进程按统一回冻延时回冻。 */
    private void notifyLiteShortcut(final String pkg, boolean wasBlocked) {
        if (!wasBlocked || pkg == null || pkg.isEmpty()) {
            return;
        }
        if (!RelayConfig.relayJumpEnabled(this)) {
            return;
        }
        final Context app = getApplicationContext();
        com.jin.freeze.JinApp.IO.execute(() -> SwipeFreeze.notifyShortcutThawed(app, pkg));
    }

    /** 页面快捷方式解冻：同样在 onCreate 里同步完成，不把壳留在屏幕上等后台线程。 */
    private void thawAndLaunch(LaunchTarget.Target t) {
        if (t.pkg == null || !t.pkg.matches("[A-Za-z0-9._]+")) {
            toast("目标已不存在");
            finish();
            return;
        }
        boolean disabled = !LaunchTarget.enabled(this, t.pkg);
        boolean suspended = DhizukuGate.onlyFast(this)
                ? Boolean.TRUE.equals(SuspendSupport.suspendedOne(t.pkg))
                : SuspendSupport.cached(this).contains(t.pkg);
        boolean ok = thawMainSync(t.pkg, disabled, suspended);
        if (!ok) {
            toast("解冻失败，无法打开");
            finish();
            return;
        }
        finishWith(t, true);
    }

    /** 包当前是否仍处于暂停态（查系统真值，不看缓存）。 */
    private boolean stillSuspended(String pkg) {
        try {
            return Boolean.TRUE.equals(SuspendSupport.suspendedOne(pkg));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 一键冻结 / 一键解冻：照抄 Hail 的 ApiActivity 的结果语义，在工作线程里同步跑完再弹提示。
     *
     * <p>执行位置与 Hail 的差别（2026-12-10 实测定案）：Hail 的 setListFrozen 本身只要十几毫秒，
     * 放在 onCreate 里同步跑完再 finish 都来得及；凚的整批冻结要 400~560ms，同步占住主线程会把
     * 落地壳的收壳拖到动画播完，白卡片挂满屏。所以 quitShell() 先收壳、本方法在工作线程跑，
     * 主线程立刻空出来走完生命周期（纯收壳实测零白卡）。
     *
     * <p>提示按系统标准做法：{@code Toast.makeText}（同 Hail 的 HUI.showToast、同 2.10.26）。
     */
    private void handleBatchAction(final boolean freeze) {
        String result;
        try {
            result = setListFrozen(freeze);
        } catch (Throwable t) {
            result = null;
        }
        // 桌面大文件夹小组件的压制/解禁：整批执行完再刷新小组件（收壳时的刷新发生在执行前）
        try {
            if (getIntent() != null && getIntent().getBooleanExtra(
                    com.jin.freeze.widget.JinFolderWidgetProvider.EXTRA_FROM_WIDGET, false)) {
                com.jin.freeze.widget.JinFolderWidgetService.invalidateCloneStateCache();
                com.jin.freeze.widget.JinFolderWidgetProvider.refreshAll(getApplicationContext());
            }
        } catch (Throwable ignored) {
        }
        final String r = result;
        final String note = protectNote;
        final String text;
        if (r == null) {
            // 用户口径：没冻上就是本来没什么可冻的，别报「失败」吓人
            text = freeze ? "无需冻结" : "无需解冻";
        } else if ("EMPTY".equals(r)) {
            // 勾的分组下一个应用都没有：别报「已全部冻结」，不然像是执行过了
            text = "这些分组下没有应用";
        } else if (!note.isEmpty()) {
            // 有保护跳过：注明原因；全部被跳过时只显示原因
            text = ("0".equals(r) ? "" : (freeze ? "已全部冻结" : "已全部解冻")) + note;
        } else {
            text = "0".equals(r)
                    ? (freeze ? "无需冻结" : "无需解冻")
                    : (freeze ? "已全部冻结" : "已全部解冻");
        }
        notifyAndQuit(text);
    }

    /** 收壳之后的结果反馈：读 hide_toasts，走系统 toast（后台可入队，见 capsule）。 */
    private void notifyAndQuit(CharSequence text) {
        if (getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.HIDE_TOASTS, false)) {
            return;
        }
        capsule(text);
    }

    /**
     * 提示照抄 Hail 的 {@code HUI.showToast}：系统 {@code Toast.makeText} + {@code show()}，
     * 位置就是系统默认位置，不设 gravity（2026-12-10 用户口径「就按照系统的来」）。
     *
     * <p>不用 TYPE_TOAST 自绘窗口：那种窗口要求「挂的那一刻应用还在前台」，凚的快捷方式是
     * 先收壳再干活，窗口经常挂不上——logcat 实测 NotificationService 直接
     * 「Blocking custom toast ... not in the foreground」，表现就是桌面经常不显示 toast。
     * 系统文本 toast 后台也能入队（{@code ensureToastChannel} 已放开通知权限）。
     *
     * <p>Hail 在 ApiActivity 的 onCreate 里同步弹，天然在主线程；这里可能在工作线程回调，
     * Toast 必须在有 Looper 的线程构建，所以先投主 Looper 再弹。
     */
    private void capsule(final CharSequence text) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                try {
                    android.widget.Toast.makeText(getApplicationContext(), text,
                            android.widget.Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {
                    // 提示挂不上也不能影响收壳/冻结
                }
            }
        });
    }

    /**
     * 立即收壳，必须在任何耗时工作之前调用。
     *
     * <p>白卡片的停留时长就是落地壳把生命周期走完的时长：桌面点快捷方式时 MIUI 播
     * 「图标放大成窗口」（HyperHero）的打开动画，落地壳拖着不收，动画就播完变成白卡片；
     * 收壳一快动画立刻取消（launcher 日志里 HyperHeroTag 'real close for IconEncode'）。
     * 2026-12-10 实测（90da6fe，逐帧录屏 + events 日志）：Hail 的 ApiActivity onCreate 只要
     * 13~22ms、创建到 finish 40~83ms，白卡片一闪即逝；凚把整批冻结同步放在 finish() 之前，
     * onCreate 437~560ms，白卡片足足挂 2 秒多。
     *
     * <p>所以 finish() 提到干活之前、重活丢工作线程（见 runAsync）：
     * finish() 走 ActivityClient 同步 binder，这行返回时系统已登记「壳要没了」，动画当场取消；
     * 主线程立刻空出来走完生命周期（实测 onCreate 25ms 内返回 = 零白卡），
     * 冻结在工作线程照旧同步跑完。
     */
    private void quitShell() {
        finish();
        overridePendingTransition(0, 0);
    }

    /**
     * 重活丢工作线程，主线程立刻空出来把落地壳的生命周期走完。
     * 提示统一走 {@link #capsule}（系统 Toast，任意线程可调）。
     */
    private void runAsync(final Runnable work) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ensureToastChannel();
                    work.run();
                } catch (Throwable ignored) {
                    // 快捷方式链路没有可交互的界面，异常吞掉，别把工作线程炸没
                }
            }
        }, "jin-quicklaunch").start();
    }

    /**
     * 系统 Toast 非前台入队会走 checkCanEnqueueToast：通知权限被拒且非前台时直接拦下
     * （实测 logcat：NotificationService: Suppressing toast from package com.jin.freeze
     * by user request；该机 POST_NOTIFICATION appops 为 ignore）。
     * 用 root/Shizuku 把自家 appops 放开（PrivShell 与 pm 同一把钥匙的通道），
     * 放开后系统 Toast 在壳收掉、应用转后台后照样能弹。进程内只补一次。
     */
    private static void ensureToastChannel() {
        if (toastOpEnsured.getAndSet(true)) {
            return;
        }
        try {
            // 声明 + grant 才算「通知已启用」（areNotificationsEnabledForPackage 查的是权限），
            // appops 只是权限的执行层，两个都放才稳
            com.jin.freeze.core.PrivShell.exec(
                    "pm grant com.jin.freeze android.permission.POST_NOTIFICATIONS"
                            + " && appops set com.jin.freeze POST_NOTIFICATION allow"
                            + " && appops set --uid com.jin.freeze POST_NOTIFICATION allow", 5);
        } catch (Throwable ignored) {
            // 没有 root/Shizuku 时冻结本身也跑不了，提示退化为静默可接受
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean toastOpEnsured =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * 空壳窗口：整页透明、摸不到也拿不到焦点。
     *
     * <p>不缩成 1×1、也不加 floating —— 与 Hail 的 ApiActivity 一样保持全屏透明，
     * 桌面才会按「无窗口」处理，不给图标放大那套打开动画。触摸直接落到下层的桌面，
     * 留在 top 只是为了执行期间进程算前台，提示能上屏。
     */
    private void silentShell() {
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
    }

    /**
     * 锁屏两条：压制并锁屏 = 先整批压制，解禁并锁屏 = 先整批解禁，然后熄屏。
     *
     * <p>批量处理是阻塞执行完才锁的：先锁屏的话进程会被立刻压到后台，
     * pm 那一串还没跑完就断了，用户解锁回来发现一半应用没处理上。
     * quitShell() 已在分发前收壳，耗时不会拖住桌面动画。
     */
    private void handleLockAction(final boolean freezeFirst) {
        // 与 Hail 的 lockScreen 一致：同步跑完，窗口不留帧、桌面不播打开动画。
        try {
            setListFrozen(freezeFirst);
        } catch (Throwable ignored) {
            // 批量失败也照样锁屏，锁屏本身不该被前面的事拖住
        }
        final boolean ok = com.jin.freeze.core.LockScreen.lock(this);
        if (!ok) {
            // 壳已收掉，自绘提示画不出来；走系统 Toast（ensureToastChannel 已放开 appops）
            capsule("锁屏失败，需要 root 或 Shizuku");
        }
    }

    /**
     * 自身快捷方式里的两个总开关：开/关隐藏应用、开/关白名单。
     * 与快捷设置磁贴同一份实现（{@link SwitchActions}），跑完用系统 toast 报结果。
     */
    private void handleSwitchAction(final String action) {
        final boolean hide = ACTION_HIDE_ON.equals(action) || ACTION_HIDE_OFF.equals(action);
        final boolean on = ACTION_HIDE_ON.equals(action) || ACTION_WL_ON.equals(action);
        // 勾了分组就只处理这些分组下的应用（2026-12-13 用户口径）
        String[] tagIds = getIntent() == null ? null
                : getIntent().getStringArrayExtra(EXTRA_TAGS);
        final Set<String> tags = new HashSet<>();
        if (tagIds != null) {
            java.util.Collections.addAll(tags, tagIds);
        }
        final boolean scoped = !tags.isEmpty();
        // 与 handleBatchAction 同口径：quitShell() 已先收壳，这里同步跑完只补提示。
        String text;
        try {
            if (hide) {
                text = com.jin.freeze.core.SwitchActions.setHideMode(this, on, tags)
                        ? (on ? (scoped ? "已隐藏分组内应用" : "已开启隐藏应用")
                        : (scoped ? "已恢复分组内应用" : "已关闭隐藏应用"))
                        : "当前权限不支持隐藏应用";
            } else {
                com.jin.freeze.core.SwitchActions.setWhitelist(this, on, tags);
                text = on ? (scoped ? "已加入白名单" : "已开启白名单")
                        : (scoped ? "已移出白名单" : "已关闭白名单");
            }
        } catch (Throwable t) {
            text = hide ? "隐藏开关执行失败" : "白名单开关执行失败";
        }
        notifyAndQuit(text);
    }

    /** 最近一次整批冻结的保护跳过摘要（「（充电保护中，禁止压制）」等），空 = 无跳过。 */
    private volatile String protectNote = "";

    /** 白名单判定：实例键（分身 pkg@user）或包名任一命中即算，与底部列表页同口径。 */
    private static boolean isWhitelisted(boolean whiteOn, Set<String> whiteKeys,
                                         String key, int userId) {
        if (!whiteOn || whiteKeys == null || whiteKeys.isEmpty()) {
            return false;
        }
        if (whiteKeys.contains(key)) {
            return true;
        }
        String pkg = packagePart(key);
        return pkg != null && userId == 0 && whiteKeys.contains(pkg);
    }

    /** 暂停前把「目前确实处于停用态」的包先 enable（与底部 enableBeforeSuspend 同口径）。 */
    private boolean enableDisabledBeforePause(List<String> pausePkgs) {
        if (pausePkgs == null || pausePkgs.isEmpty()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec("pm list packages -d --user 0", 30);
        if (r == null || r.timeout || r.out == null) {
            return false;
        }
        Set<String> disabled = new HashSet<>();
        for (String line : r.out.split("\n")) {
            String t = line.trim();
            if (t.startsWith("package:")) {
                disabled.add(t.substring("package:".length()).trim());
            }
        }
        StringBuilder script = new StringBuilder();
        int n = 0;
        for (String p : pausePkgs) {
            if (disabled.contains(p)) {
                script.append("pm enable --user 0 ").append(p).append(" >/dev/null 2>&1; ");
                n++;
            }
        }
        if (n == 0) {
            return false;
        }
        PrivShell.exec(script.toString(), Math.max(30, 10 + n));
        return true;
    }

    private static void countProtectSkip(java.util.Map<String, Integer> c, String reason) {
        if (reason == null) {
            return;
        }
        Integer n = c.get(reason);
        c.put(reason, n == null ? 1 : n + 1);
    }

    private static String protectNoteText(java.util.Map<String, Integer> c) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : c.entrySet()) {
            int n = e.getValue() == null ? 0 : e.getValue();
            if (n <= 0) {
                continue;
            }
            String r = e.getKey();
            if (com.jin.freeze.core.FreezeProtect.REASON_CHARGING.equals(r)) {
                sb.append("（充电保护中，禁止压制）");
                continue;
            }
            String word = com.jin.freeze.core.FreezeProtect.REASON_FOREGROUND.equals(r)
                    ? "前台" : com.jin.freeze.core.FreezeProtect.reasonText(r);
            if (word == null || word.isEmpty()) {
                word = r;
            }
            sb.append("（已跳过").append(word).append("的 ").append(n).append(" 个）");
        }
        return sb.toString();
    }

    /**
     * 桌面快捷方式的一键冻结 / 一键解冻：整份名单全量执行。
     * 不看白名单、不看分组页 / 搜索框；分身实例键（pkg@999 等）按各自 user 执行；
     * 冻结方式跟随「冻结后是否保留桌面图标」：保留时优先 pm suspend，
     * 否则 disable-user，被 ROM 拦住停用时再降级 suspend。
     * 返回值语义照搬 Hail：null = 一个都没成功；1 个 = 应用名；多个 = 数量字符串。
     */
    private Set<String> resolveShortcutPkgs(SharedPreferences sp) {
        Set<String> pkgs = new HashSet<>(sp.getStringSet("pkgs", new HashSet<>()));
        // 自身快捷方式可以只对某几个分组生效：按分组索引挑出实例键，剩下的照旧走整批逻辑
        // （冻结保护、分身、暂停/停用通道、执行后核对全都不用重写）。
        String[] tagIds = getIntent() == null
                ? null : getIntent().getStringArrayExtra(EXTRA_TAGS);
        if (tagIds != null && tagIds.length > 0) {
            Set<String> want = new HashSet<>();
            java.util.Collections.addAll(want, tagIds);
            pkgs.retainAll(com.jin.freeze.core.TagIndex.keysInTags(this, want));
            if (pkgs.isEmpty()) {
                return null;
            }
        }
        // 桌面小组件：只对配置里选中的应用执行；空列表也收窄成空，不能回落到整份名单
        if (getIntent() != null && getIntent().hasExtra(EXTRA_KEYS)) {
            String[] keys = getIntent().getStringArrayExtra(EXTRA_KEYS);
            Set<String> want = new HashSet<>();
            if (keys != null) {
                java.util.Collections.addAll(want, keys);
            }
            pkgs.retainAll(want);
            if (pkgs.isEmpty()) {
                return null;
            }
        }
        return pkgs;
    }

    private BatchPlan prepareBatchPlan(boolean freeze, SharedPreferences sp, Set<String> pkgs) {
        boolean keepIcon = sp.getBoolean(com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON, false);
        // 用户标记隐藏的实例键：快捷方式冻结/解冻都不动它们；冻结时改走隐藏
        Set<String> hiddenKeys = com.jin.freeze.core.HideSupport.hiddenIntentKeys(this);
        PackageManager pm = getPackageManager();
        List<String> mainPkgs = new ArrayList<>();
        List<String> cloneTodo = new ArrayList<>(); // 分身实例键 pkg@N
        for (String key : pkgs) {
            String pkg = packagePart(key);
            if (pkg == null || !pkg.matches("[A-Za-z0-9._]+")) {
                continue;
            }
            if (userIdPart(key) != 0) {
                cloneTodo.add(key);
            } else {
                mainPkgs.add(pkg);
            }
        }
        // 暂停态对「冻结」来说等同于已到位；对「解冻」来说必须再撤一次暂停。
        // 这里查真值而不是读缓存：快捷方式可能在别的进程/版本里暂停过，缓存会漏。
        Set<String> suspendedBefore = SuspendSupport.suspendedAmong(mainPkgs);
        // 白名单：与底部按钮同一口径（开关开启时跳过白名单；关闭时照常冻结）。
        // 2026-12-15 路 A 对齐：原来快捷方式不看白名单，会把白名单应用也冻上。
        final boolean whiteOn = com.jin.freeze.core.Whitelist.enabled(this);
        final Set<String> whiteKeys = whiteOn
                ? com.jin.freeze.core.Whitelist.keys(this) : java.util.Collections.<String>emptySet();
        List<String> todo = new ArrayList<>();      // 主用户包名
        for (String pkg : mainPkgs) {
            if (hiddenKeys.contains(pkg)) {
                // 隐藏项：冻结时恢复隐藏（不再停用/暂停），解冻时保持不动
                if (freeze) {
                    com.jin.freeze.core.HideSupport.hide(this, pkg, 0);
                }
                continue;
            }
            if (freeze && isWhitelisted(whiteOn, whiteKeys, pkg, 0)) {
                continue;
            }
            boolean suspended = suspendedBefore.contains(pkg);
            // 已经是目标状态的不再执行 pm：重复整批调用是原来耗时的主要来源之一
            Boolean enabled = enabledOf(pm, pkg);
            if (freeze ? (suspended || (enabled != null && !enabled))
                    : (enabled != null && enabled && !suspended)) {
                continue;
            }
            todo.add(pkg);
        }
        // 主副联动：与底部按钮同一口径——冻结主应用时，把配了映射的副应用一并冻结。
        if (freeze) {
            Set<String> have = new HashSet<>(todo);
            List<String> pendingSubs = new ArrayList<>();
            for (String p : new ArrayList<>(todo)) {
                for (String subKey : com.jin.freeze.core.CompanionPairs.subsOf(this, p)) {
                    if (have.contains(subKey)) {
                        continue;
                    }
                    String subPkg = packagePart(subKey);
                    if (subPkg == null || !subPkg.matches("[A-Za-z0-9._]+")) {
                        continue;
                    }
                    if (isWhitelisted(whiteOn, whiteKeys, subKey, userIdPart(subKey))) {
                        continue;
                    }
                    have.add(subKey);
                    if (userIdPart(subKey) != 0) {
                        if (!cloneTodo.contains(subKey)) {
                            cloneTodo.add(subKey);
                        }
                    } else if (!todo.contains(subPkg) && !pendingSubs.contains(subPkg)) {
                        pendingSubs.add(subPkg);
                    }
                }
            }
            // 副应用若不在本次名单里，暂停真值还没查过：缺失的合起来只查一次壳命令，
            // 不再在循环里逐个 suspendedAmong（每个一次 dumpsys）
            Set<String> subSusp = new HashSet<>(suspendedBefore);
            List<String> needQuery = new ArrayList<>();
            for (String subPkg : pendingSubs) {
                if (!mainPkgs.contains(subPkg)) {
                    needQuery.add(subPkg);
                }
            }
            if (!needQuery.isEmpty()) {
                subSusp.addAll(SuspendSupport.suspendedAmong(needQuery));
            }
            for (String subPkg : pendingSubs) {
                boolean suspended = subSusp.contains(subPkg);
                Boolean en = enabledOf(pm, subPkg);
                if (!suspended && !(en != null && !en)) {
                    todo.add(subPkg);
                }
            }
        }
        // 分身也按真值跳过已到位的；读不到状态时照常执行（pm 本身幂等）
        Map<String, boolean[]> cloneBefore = cloneStates(cloneTodo);
        List<String> cloneRun = new ArrayList<>();
        for (String key : cloneTodo) {
            if (hiddenKeys.contains(key)) {
                if (freeze) {
                    com.jin.freeze.core.HideSupport.hide(this, packagePart(key), userIdPart(key));
                }
                continue;
            }
            boolean[] st = cloneBefore.get(key);
            if (st != null) {
                boolean installed = st[0];
                boolean enabled = st[1];
                boolean suspended = st[2];
                if (!installed) {
                    continue;
                }
                if (freeze ? (!enabled || suspended) : (enabled && !suspended)) {
                    continue;
                }
            }
            cloneRun.add(key);
        }
        BatchPlan plan = new BatchPlan();
        plan.keepIcon = keepIcon;
        plan.hiddenKeys = hiddenKeys;
        plan.mainPkgs = mainPkgs;
        plan.suspendedBefore = suspendedBefore;
        plan.whiteOn = whiteOn;
        plan.whiteKeys = whiteKeys;
        plan.todo = todo;
        plan.cloneRun = cloneRun;
        return plan;
    }

    private static final class BatchPlan {
        boolean keepIcon;
        Set<String> hiddenKeys;
        List<String> mainPkgs;
        Set<String> suspendedBefore;
        boolean whiteOn;
        Set<String> whiteKeys;
        List<String> todo;
        List<String> cloneRun;
    }
    private void revokeCloneSuspensions(List<String> cloneRun) {
        if (!cloneRun.isEmpty()) {
        // 分身同理：按各自的用户用一个 CLI 进程撤销暂停
        java.util.Map<Integer, List<String>> byUser = new java.util.HashMap<>();
        for (String key : cloneRun) {
            int uid = userIdPart(key);
            List<String> group = byUser.get(uid);
            if (group == null) {
                group = new ArrayList<>();
                byUser.put(uid, group);
            }
            group.add(packagePart(key));
        }
        for (java.util.Map.Entry<Integer, List<String>> e : byUser.entrySet()) {
            SuspendSupport.cliBatch(this, e.getValue(), null, false, e.getKey());
        }
        }
    }

    private String setListFrozen(boolean freeze) {
        SharedPreferences sp = getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE);
        Set<String> pkgs = resolveShortcutPkgs(sp);
        if (pkgs == null) {
            return "EMPTY";
        }
        BatchPlan plan = prepareBatchPlan(freeze, sp, pkgs);
        boolean keepIcon = plan.keepIcon;
        Set<String> hiddenKeys = plan.hiddenKeys;
        List<String> mainPkgs = plan.mainPkgs;
        Set<String> suspendedBefore = plan.suspendedBefore;
        boolean whiteOn = plan.whiteOn;
        Set<String> whiteKeys = plan.whiteKeys;
        List<String> todo = plan.todo;
        List<String> cloneRun = plan.cloneRun;
        PackageManager pm = getPackageManager();
        final boolean dhizuku = DhizukuGate.only(this);
        if (dhizuku) {
            cloneRun.clear();
        }
        // 冻结保护：磁贴/快捷方式一键冻结同样生效（充电 / 有通知）。
        // 这里是 Dhizuku 等通道的主要冻结入口，之前漏了保护，充电中照样整批压下去。
        protectNote = "";
        if (freeze && whiteOn && !whiteKeys.isEmpty()) {
            int skippedWhite = 0;
            for (String pkg : mainPkgs) {
                if (!hiddenKeys.contains(pkg)
                        && isWhitelisted(whiteOn, whiteKeys, pkg, 0)
                        && (suspendedBefore.contains(pkg) || Boolean.FALSE.equals(enabledOf(pm, pkg)))) {
                    // 已在目标态的不算跳过（否则提示误导）
                    continue;
                }
                if (!hiddenKeys.contains(pkg) && isWhitelisted(whiteOn, whiteKeys, pkg, 0)) {
                    skippedWhite++;
                }
            }
            if (skippedWhite > 0) {
                protectNote = "（已跳过白名单 " + skippedWhite + " 个）";
            }
        }
        if (freeze) {
            java.util.Map<String, Integer> c = new java.util.LinkedHashMap<>();
            Set<String> fgSkip = com.jin.freeze.core.FreezeProtect.foregroundSkipKeys(this);
            Set<String> visSkip = com.jin.freeze.core.FreezeProtect.visibleWindowKeys(this);
            java.util.Map<String, String> extra = com.jin.freeze.core.FreezeProtect.extraProtectReasons(this);
            for (String p : new ArrayList<>(todo)) {
                String r = com.jin.freeze.core.FreezeProtect.skipReason(this, p, extra);
                if (r == null && !fgSkip.isEmpty() && fgSkip.contains(p)) {
                    r = com.jin.freeze.core.FreezeProtect.REASON_FOREGROUND;
                } else if (r == null && !visSkip.isEmpty() && visSkip.contains(p)) {
                    r = com.jin.freeze.core.FreezeProtect.REASON_VISIBLE;
                }
                if (r == null) {
                    continue;
                }
                todo.remove(p);
                countProtectSkip(c, r);
            }
            for (String k : new ArrayList<>(cloneRun)) {
                String r = com.jin.freeze.core.FreezeProtect.skipReason(this, k, extra);
                if (r == null && !fgSkip.isEmpty() && fgSkip.contains(k)) {
                    r = com.jin.freeze.core.FreezeProtect.REASON_FOREGROUND;
                } else if (r == null && !visSkip.isEmpty() && visSkip.contains(k)) {
                    r = com.jin.freeze.core.FreezeProtect.REASON_VISIBLE;
                }
                if (r == null) {
                    continue;
                }
                cloneRun.remove(k);
                countProtectSkip(c, r);
            }
            String pn = protectNoteText(c);
            if (!pn.isEmpty()) {
                protectNote = pn;
            }
        }
        if (todo.isEmpty() && cloneRun.isEmpty()) {
            // 与 Hail 同语义：没有需要处理的应用 → i=0 → 提示「已冻结：0」
            return "0";
        }
        // 一次 su + 限并发跑完整批：pm 每条都要拉起一个 app_process，
        // 串行几十条是秒级；并发 8 路能把整批压到一秒左右
        StringBuilder cmd = new StringBuilder();
        // 按每应用偏好分组：暂停组走 suspend，冻结组走 disable-user（Dhizuku 只能暂停）。
        // 解冻时 todo 全部都要撤（暂停态撤暂停 + 停用态 enable），不分组。
        List<String> pauseTodo = new ArrayList<>();
        List<String> disableTodo = new ArrayList<>();
        if (freeze) {
            for (String p : todo) {
                if (dhizuku || com.jin.freeze.core.FreezeStyle.usePause(this, p, p, keepIcon)) {
                    pauseTodo.add(p);
                } else {
                    disableTodo.add(p);
                }
            }
        }
        // 保留桌面图标时暂停必须走 CLI（suspender=com.android.shell）：
        // root 下 pm suspend 的身份是 root，会把暂停记成不存在的包名，点灰图标时系统界面崩溃
        boolean cliSuspend = freeze && !pauseTodo.isEmpty() && PrivShell.mode() == PrivShell.Mode.ROOT;
        if (!todo.isEmpty() && !dhizuku && !cliSuspend) {
            // 暂停组（非 root）：pm suspend；冻结组：pm disable-user；解冻：unsuspend + enable
            for (String p : (freeze ? disableTodo : todo)) {
                if (freeze) {
                    cmd.append(com.jin.freeze.core.auth.root.RootFreeze.backgroundFreezeJob(this, p, 0,
                            "pm disable-user --user 0 " + p));
                } else {
                    cmd.append("pm enable --user 0 ").append(p).append(" >/dev/null 2>&1 & ");
                }
            }
            for (String p : pauseTodo) {
                cmd.append("pm suspend --user 0 ").append(p).append(" >/dev/null 2>&1 & ");
            }
            if (!freeze) {
                // 2026-12-15 优化：只对「本来就在暂停态」的包 pm unsuspend；停用态（disabled-user）
                // 的包没被 suspend 过，对它们 pm unsuspend 只会打一行 "No change is needed" 空转。
                for (String p : todo) {
                    if (suspendedBefore.contains(p)) {
                        cmd.append("pm unsuspend --user 0 ").append(p).append(" >/dev/null 2>&1 & ");
                    }
                }
            }
            cmd.append("wait; ");
        }
        // 分身：一律停用，不跟「保留桌面图标」走暂停通道。
        // 部分 ROM（MIUI 双开）会拒绝给 user 999 暂停，批量里又没有弹框可确认，
        // 于是主用户冻上、分身一个不少全漏掉；停用各版本都放行，且与列表里单冻分身一致。
        for (String key : cloneRun) {
            String pkg = packagePart(key);
            int userId = userIdPart(key);
            if (freeze) {
                cmd.append(com.jin.freeze.core.auth.root.RootFreeze.backgroundFreezeJob(this, pkg, userId,
                        "pm disable-user --user " + userId + " " + pkg));
            } else {
                // 两条命令都放进同一组里整体后台执行，避免 ; 把 & 只绑到后半句
                cmd.append("{ pm unsuspend --user ").append(userId).append(' ').append(pkg)
                        .append("; pm enable --user ").append(userId).append(' ').append(pkg)
                        .append("; } >/dev/null 2>&1 & ");
            }
        }
        if (!cloneRun.isEmpty()) {
            cmd.append("wait");
        }
        // 暂停前先 enable 当前确实停用的包（与底部 enableBeforeSuspend 同口径）：
        // 避免 HyperOS 桌面按「已启用」把图标刷回彩色、把后面的暂停置灰覆盖掉。
        if (freeze && !pauseTodo.isEmpty() && !dhizuku) {
            enableDisabledBeforePause(pauseTodo);
        }
        // 偏好暂停 + root：暂停组交给同一个 CLI 进程（身份 com.android.shell）
        if (cliSuspend) {
            java.util.Map<String, String> labels = new java.util.HashMap<>();
            for (String p : pauseTodo) {
                labels.put(p, labelOf(pm, p));
            }
            // 2026-12-15：快捷方式暂停同样走 cliBatchForceStop，暂停后在同一 CLI 进程里 force-stop
            SuspendSupport.cliBatchForceStop(this, pauseTodo, labels, 0, null);
        }
        PrivShell.Result result = cmd.length() == 0 ? null : PrivShell.exec(cmd.toString(), 120);
        if (!freeze && !todo.isEmpty()) {
            // 主用户暂停是 com.android.shell 身份，pm unsuspend 静默失败，按真值再用 CLI 撤一次。
            // 2026-12-15 优化：只对「解冻前确实处于暂停态」的包调 unsuspendBatch，
            // 停用态（disabled-user）的包没被 suspend 过，传进去只会白跑一轮 pm unsuspend。
            List<String> suspTodo = new ArrayList<>();
            for (String p : todo) {
                if (suspendedBefore.contains(p)) {
                    suspTodo.add(p);
                }
            }
            if (!suspTodo.isEmpty()) {
                SuspendSupport.unsuspendBatch(this, suspTodo);
            }
        }
        revokeCloneSuspensions(cloneRun);
        if (dhizuku) {
            // 没有 shell：主用户逐包走 Dhizuku 暂停/取消暂停
            for (String p : todo) {
                if (freeze) {
                    SuspendSupport.suspend(this, p, labelOf(pm, p));
                } else {
                    SuspendSupport.unsuspend(p);
                }
            }
        }
        // 执行完统一核对真实状态：既拿失败数，也不依赖 pm 的文本输出
        Set<String> suspendedAfter = SuspendSupport.suspendedAmong(todo);
        if (freeze) {
            // 停用被 ROM 拦住（仍可启用且未进入暂停）的包，自动改走 pm suspend
            List<String> retry = new ArrayList<>();
            for (String pkg : todo) {
                Boolean enabled = enabledOf(pm, pkg);
                if (enabled != null && enabled && !suspendedAfter.contains(pkg)) {
                    retry.add(pkg);
                }
            }
            if (!retry.isEmpty()) {
                // 逐包走 SuspendSupport：有 Shizuku 时用 SuspendDialogInfo 定制提示框，
                // 没有时退回带 --dialogMessage 的 pm suspend
                for (String p : retry) {
                    SuspendSupport.suspend(this, p, labelOf(pm, p));
                }
                Set<String> again = SuspendSupport.suspendedAmong(retry);
                if (!again.isEmpty()) {
                    suspendedAfter.addAll(again);
                }
            }
            // 把真正进入暂停的包记进缓存，列表刷新与下次解冻都靠它
            SuspendSupport.remember(this, suspendedAfter);
        } else {
            Set<String> next = SuspendSupport.cached(this);
            next.removeAll(todo);
            next.addAll(suspendedAfter);
            SuspendSupport.replace(this, next);
        }
        String out = result == null || result.out == null ? "" : result.out.trim();
        if (!out.isEmpty()) {
            android.util.Log.w("JinPm", "shortcut batch " + (freeze ? "freeze" : "unfreeze")
                    + " raw output:\n" + out);
        }
        // 与 Hail 一致：统计真正生效的个数，1 个时提示应用名
        int ok = 0;
        String name = "";
        for (String pkg : todo) {
            Boolean enabled = enabledOf(pm, pkg);
            boolean done = freeze
                    ? ((enabled != null && !enabled) || suspendedAfter.contains(pkg))
                    : (enabled != null && enabled && !suspendedAfter.contains(pkg));
            if (done) {
                ok++;
                name = labelOf(pm, pkg);
                // 冻结成功的包落偏好：暂停组记 pause、冻结组记 freeze（Dhizuku 全是暂停）
                if (freeze) {
                    com.jin.freeze.core.FreezeStyle.set(this, pkg,
                            (dhizuku || pauseTodo.contains(pkg))
                                    ? com.jin.freeze.core.FreezeStyle.PAUSE
                                    : com.jin.freeze.core.FreezeStyle.FREEZE);
                }
            }
        }
        // 本轮写入的冻结方式偏好同步给 Xposed 层（锁屏/划卡/后台定时读取）
        if (freeze) {
            com.jin.freeze.core.sync.FreezeSync.syncAsync(this);
        }
        if (!cloneRun.isEmpty()) {
            Map<String, boolean[]> cloneAfter = cloneStates(cloneRun);
            if (freeze) {
                // 并发那一刀偶尔会被系统拒一次：还处于启用态的分身单独补冻一遍再核对，
                // 否则主用户成功、分身漏冻也会被提示成「已全部冻结」
                List<String> stuck = new ArrayList<>();
                for (String key : cloneRun) {
                    boolean[] st = cloneAfter.get(key);
                    if (st != null && st[0] && st[1] && !st[2]) {
                        stuck.add(key);
                    }
                }
                if (!stuck.isEmpty()) {
                    StringBuilder retry = new StringBuilder();
                    for (String key : stuck) {
                        int uid = userIdPart(key);
                        String pkg = packagePart(key);
                        String base = "pm disable-user --user " + uid + " " + pkg;
                        retry.append(com.jin.freeze.core.auth.root.RootFreeze.batchFreezeCommand(
                                this, pkg, uid, base)).append(" ; ");
                    }
                    PrivShell.exec(retry.toString(), 60);
                    cloneAfter = cloneStates(cloneRun);
                }
            }
            for (String key : cloneRun) {
                boolean[] st = cloneAfter.get(key);
                boolean done;
                if (st == null) {
                    // 查不到状态时不误报失败：命令已经执行过，pm 本身幂等
                    done = true;
                } else {
                    done = freeze ? (!st[1] || st[2]) : (st[1] && !st[2]);
                }
                if (done) {
                    ok++;
                    name = labelOf(pm, packagePart(key));
                }
            }
        }
        if (ok == 0) {
            return null;
        }
        return ok == 1 ? name : String.valueOf(ok);
    }

    /**
     * 批量读分身实例的真实状态：实例键 → {是否已安装, 是否启用, 是否暂停}。
     * 读 dumpsys package 里对应「User N:」那一行；读不到的键不出现在返回值里。
     */
    private Map<String, boolean[]> cloneStates(List<String> keys) {
        Map<String, boolean[]> out = new java.util.HashMap<>();
        if (keys == null || keys.isEmpty()) {
            return out;
        }
        StringBuilder cmd = new StringBuilder();
        for (String key : keys) {
            String pkg = packagePart(key);
            int userId = userIdPart(key);
            if (pkg == null) {
                continue;
            }
            cmd.append("echo -n '").append(key).append(" '; ")
                    .append("dumpsys package ").append(pkg)
                    .append(" 2>/dev/null | grep -m1 'User ").append(userId).append(":' || true; ");
        }
        if (cmd.length() == 0) {
            return out;
        }
        PrivShell.Result r = PrivShell.exec(cmd.toString(), 40);
        if (r.out == null) {
            return out;
        }
        for (String line : r.out.split("\n")) {
            int sp = line.indexOf(' ');
            if (sp <= 0) {
                continue;
            }
            String key = line.substring(0, sp).trim();
            if (!line.contains("User ")) {
                continue;
            }
            boolean installed = line.contains("installed=true");
            // PackageUserState.enabled：0=默认、1=启用；2/3/4 都是停用态
            boolean enabled = line.contains("enabled=0") || line.contains("enabled=1");
            boolean suspended = line.contains("suspended=true");
            out.put(key, new boolean[]{installed, enabled, suspended});
        }
        return out;
    }

    private String labelOf(PackageManager pm, String pkg) {
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    /** null 表示查不到，交给 pm 执行并按结果判定成败。 */
    private Boolean enabledOf(PackageManager pm, String pkg) {
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            return info.enabled;
        } catch (Exception e) {
            return null;
        }
    }
}