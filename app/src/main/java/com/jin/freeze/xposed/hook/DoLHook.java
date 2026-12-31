package com.jin.freeze.xposed.hook;

import com.jin.freeze.core.OplusCompat;
import com.jin.freeze.xposed.runtime.HookDiag;
import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.JinHookConfig;
import com.jin.freeze.xposed.runtime.HookKit;
import com.jin.freeze.xposed.runtime.ProcessFreezer;
import com.jin.freeze.xposed.runtime.RefreezeScheduler;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 活体解冻（DoL）：照抄 Thanox 的 ActivityStartHookRegistry。
 *
 * Hook 点：com.android.server.wm.ActivityStarter.executeRequest（hookBefore），
 * args[0] 是 ActivityStarter.Request，字段：intent / userId / resultTo / callingPackage / activityInfo。
 *
 * 逻辑（与 Thanox 一致）：
 * - activityInfo 已解析且带 FLAG_SUSPENDED（suspend 冻结）→ 清掉该标记后放行；
 * - activityInfo 为空（disable-user 冻结导致解析失败）→ 先启用应用，最多等 300ms，
 *   再调用 Request.resolveActivity(supervisor) 重新解析，让这次启动能继续。
 * 只解冻、不回冻，回冻交给划卡/锁屏两条通道。
 * 例外：默认（所有相关开关关闭）从桌面点暂停（置灰）图标时，也真解暂停
 * （与列表打开一致），避免只放行一次后应用回后台又被当作暂停应用处理。
 */
public final class DoLHook {

    private static final String ACTIVITY_STARTER = "com.android.server.wm.ActivityStarter";
    private static final int FLAG_SUSPENDED = 0x40000000;
    private static final long ENABLE_TIMEOUT_MS = 300L;
    /**
     * enable 已改成带 DONT_KILL_APP（JinFreeze.setState），PMS 不再补发
     * `Killing <pid>: change <pkg>`，所以只需要极短的缓冲等 PMS 内部缓存翻新；
     * 之前等 300ms 仍会被更晚到达的 kill 打断（实测 369ms），不如从根上不产生 kill。
     */
    private static final long ENABLE_SETTLE_MS = 50L;
    /** 清 suspend 标记后等后台解暂停收尾的最长时间；超时也放行，避免卡 system_server 主线程。 */
    private static final long UNSUSPEND_WAIT_MS = 450L;
    /**
     * 启用后重解析的重试次数与间隔。真机实测：pm enable 之后立刻 resolve-activity
     * 常常仍然返回 No activity found，隔几十毫秒才恢复，所以一次失败不能直接放行。
     */
    private static final int RESOLVE_RETRY = 8;
    private static final long RESOLVE_GAP_MS = 30L;
    /** 同一线程上多个 executeRequest 重载嵌套时只处理一次，避免重复解冻。 */
    private static final ThreadLocal<Boolean> IN_EXECUTE_REQUEST = new ThreadLocal<>();

    private DoLHook() {
    }

    public static void install(ClassLoader classLoader, HookKit kit) {
        // 能力标记：本版模块支持「凚自身发起的启动直接走 DoL 放行」。
        // system_server 重启后才会写入新标记；应用据此决定是否走秒开快路径，避免旧 Hook 未加载时误触发暂停确认框。
        try {
            java.io.FileOutputStream fos = new java.io.FileOutputStream("/data/system/jin_freeze_dol_self");
            try {
                fos.write("1".getBytes());
            } finally {
                fos.close();
            }
        } catch (Throwable ignored) {
        }
        Class<?> starter = findClass(ACTIVITY_STARTER, classLoader);
        if (starter == null) {
            kit.log("DoL：找不到 " + ACTIVITY_STARTER);
            return;
        }
        // Oplus/ColorOS 会在 ActivityStarter 里增加 executeRequest 重载，
        // 只挂参数最多的那个可能挂到实际启动不走的重载；该品牌机型改为挂全部含 Request 的重载。
        // 其他机型继续沿用原来的单入口挂法，保持原行为不变。
        if (OplusCompat.isOplus()) {
            int hooked = hookAllExecuteRequest(starter, kit);
            if (hooked > 0) {
                kit.log("DoL Hook: executeRequest x" + hooked);
                hookPrestart(classLoader, kit);
                hookOplusPrestart(classLoader, kit);
                hookOplusEarlyStart(classLoader, kit);
                return;
            }
            kit.log("DoL：Oplus 未找到含 Request 的 executeRequest，退回默认入口");
        }
        Method target = findMostArgs(starter, "executeRequest");
        if (target == null) {
            kit.log("DoL：找不到 executeRequest");
            return;
        }
        hookExecuteRequest(target, kit);
        hookPrestart(classLoader, kit);
        if (OplusCompat.isOplus()) {
            hookOplusPrestart(classLoader, kit);
            hookOplusEarlyStart(classLoader, kit);
        }
        kit.log("DoL Hook: executeRequest");
    }

    private static int hookAllExecuteRequest(Class<?> starter, HookKit kit) {
        int count = 0;
        for (Method method : starter.getDeclaredMethods()) {
            if (!"executeRequest".equals(method.getName()) || method.getParameterCount() == 0) {
                continue;
            }
            boolean hasRequest = false;
            for (Class<?> type : method.getParameterTypes()) {
                if (type != null && "com.android.server.wm.ActivityStarter$Request".equals(type.getName())) {
                    hasRequest = true;
                    break;
                }
            }
            if (!hasRequest) {
                continue;
            }
            if (hookExecuteRequest(method, kit)) {
                count++;
            }
        }
        return count;
    }

    private static boolean hookExecuteRequest(Method target, HookKit kit) {
        return kit.hook(target, (thisObj, args, proceed) -> {
            if (Boolean.TRUE.equals(IN_EXECUTE_REQUEST.get())) {
                return proceed.run();
            }
            IN_EXECUTE_REQUEST.set(Boolean.TRUE);
            try {
                handle(thisObj, args, kit);
            } catch (Throwable t) {
                kit.log("DoL 异常: " + t);
                HookDiag.fail("dol", null, "executeRequest err=" + t);
            } finally {
                IN_EXECUTE_REQUEST.remove();
            }
            return proceed.run();
        });
    }

    /**
     * HyperOS 点桌面图标时会在 ActivityStarter 之前先触发预启动进程。
     * 如果等 executeRequest 里再启用，预启动进程已经按禁用态创建，ContentProvider 没装上，
     * WorkManager 等初始化缺失，酷安这类应用首次启动会直接崩掉（第二次点才正常）。
     * 在 PreStartingManager 收到图标按下的最早入口先把包切回 ENABLED，保证预启动进程按启用态启动。
     */
    private static void hookPrestart(ClassLoader classLoader, HookKit kit) {
        try {
            Class<?> cls = findClass("com.android.server.wm.PreStartingManager", classLoader);
            if (cls == null) {
                kit.log("DoL 预启动：找不到 PreStartingManager");
                return;
            }
            Method target = null;
            for (Method m : cls.getDeclaredMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if ("loadBitmapIfNeeded".equals(m.getName())
                        && p.length == 3 && p[0] == String.class
                        && p[1] == int.class && p[2] == boolean.class) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                kit.log("DoL 预启动：找不到 loadBitmapIfNeeded(String,int,boolean)");
                return;
            }
            kit.hook(target, (thisObj, args, proceed) -> {
                try {
                    prestartEnable(args, kit);
                } catch (Throwable t) {
                    kit.log("DoL 预启动异常: " + t);
                }
                return proceed.run();
            });
            kit.log("DoL Hook: PreStartingManager.loadBitmapIfNeeded");
        } catch (Throwable t) {
            kit.log("DoL 预启动 Hook 失败: " + t);
        }
    }

    private static final ThreadLocal<Boolean> IN_OPLUS_PRESTART = new ThreadLocal<>();

    /**
     * ColorOS/Oplus 在 ActivityStarter.executeRequest 之前先走 OplusPreStartController，
     * 检测到暂停态直接跳 SuspendedAppActivity 二次确认页。这里在它检查前先解暂停，
     * 让置灰图标和列表打开都直接进入原启动流程。
     */
    private static void hookOplusPrestart(ClassLoader classLoader, HookKit kit) {
        try {
            String className = null;
            Class<?> cls = null;
            for (String candidate : new String[]{
                    "com.android.server.wm.OplusPreStartController",
                    "com.android.server.wm.OplusPreStartingController",
                    "com.android.server.wm.OplusPreStartControllerExt",
                    "com.android.server.wm.OplusPreStartManager",
                    "com.android.server.wm.OplusPreStartingManager",
                    "com.oplus.server.wm.OplusPreStartController",
                    "com.oplus.server.wm.OplusPreStartingController",
                    "com.android.server.am.OplusPreStartController",
                    "com.oplus.server.am.OplusPreStartController",
                    "com.android.server.OplusPreStartController",
                    "com.oplus.os.OplusPreStartController"
            }) {
                Class<?> found = findClass(candidate, classLoader);
                if (found != null) {
                    cls = found;
                    className = candidate;
                    break;
                }
            }
            if (cls == null) {
                kit.log("DoL Oplus 预启动：找不到 OplusPreStartController");
                return;
            }
            int count = 0;
            for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (!"preStartActivity".equals(m.getName()) || m.getParameterCount() == 0) {
                        continue;
                    }
                    boolean ok = kit.hook(m, (thisObj, args, proceed) -> {
                        if (Boolean.TRUE.equals(IN_OPLUS_PRESTART.get())) {
                            return proceed.run();
                        }
                        IN_OPLUS_PRESTART.set(Boolean.TRUE);
                        try {
                            oplusPrestartBefore(args, kit);
                        } catch (Throwable t) {
                            kit.log("DoL Oplus 预启动异常: " + t);
                        } finally {
                            IN_OPLUS_PRESTART.remove();
                        }
                        return proceed.run();
                    });
                    if (ok) {
                        count++;
                        kit.log("DoL Oplus 预启动 Hook: " + c.getName() + "." + m.getName());
                    }
                }
            }
            if (count == 0) {
                kit.log("DoL Oplus 预启动：未找到 preStartActivity 方法（" + className + "）");
            }
        } catch (Throwable t) {
            kit.log("DoL Oplus 预启动 Hook 失败: " + t);
        }
    }

    private static final ThreadLocal<Boolean> IN_OPLUS_EARLY = new ThreadLocal<>();

    /**
     * ColorOS 的二次确认不一定等到 ActivityStarter.executeRequest 才做：实测执行到
     * OplusPreStartController 时，部分入口仍会先按旧 suspend 态弹确认。这里直接挂
     * ActivityTaskManagerService 所有带 Intent 的 startActivity* 入口，在 system_server
     * 做任何暂停判断之前先把凚名单内应用真正解暂停，保证后面的 Oplus 预启动确认、
     * executeRequest 以及桌面启动流程看到的都是非暂停态。
     * 仅 Oplus 机型启用，其它 ROM 不挂。
     */
    private static void hookOplusEarlyStart(ClassLoader classLoader, HookKit kit) {
        try {
            Class<?> atms = findClass("com.android.server.wm.ActivityTaskManagerService", classLoader);
            if (atms == null) {
                kit.log("DoL Oplus 早拦截：找不到 ActivityTaskManagerService");
                return;
            }
            int count = 0;
            for (Method m : atms.getDeclaredMethods()) {
                if (!m.getName().startsWith("startActivity")) {
                    continue;
                }
                boolean hasIntent = false;
                for (Class<?> p : m.getParameterTypes()) {
                    if (p == Intent.class) {
                        hasIntent = true;
                        break;
                    }
                }
                if (!hasIntent) {
                    continue;
                }
                int argc = m.getParameterCount();
                boolean ok = kit.hook(m, (thisObj, args, proceed) -> {
                    boolean owner = !Boolean.TRUE.equals(IN_OPLUS_EARLY.get());
                    if (owner) {
                        IN_OPLUS_EARLY.set(Boolean.TRUE);
                        try {
                            oplusEarlyBefore(args);
                        } catch (Throwable t) {
                            android.util.Log.w("JinDoL", "Oplus 早拦截异常: " + t);
                        }
                    }
                    try {
                        return proceed.run();
                    } finally {
                        if (owner) {
                            IN_OPLUS_EARLY.remove();
                        }
                    }
                });
                if (ok) {
                    count++;
                    kit.log("DoL Oplus 早拦截 Hook: " + m.getName() + "/" + argc);
                }
            }
            if (count == 0) {
                kit.log("DoL Oplus 早拦截：ActivityTaskManagerService 没有可挂的 startActivity");
            }
        } catch (Throwable t) {
            kit.log("DoL Oplus 早拦截 Hook 失败: " + t);
        }
    }

    private static void oplusEarlyBefore(Object[] args) {
        if (args == null || args.length == 0) {
            return;
        }
        Intent intent = findIntentArg(args);
        if (intent == null) {
            return;
        }
        Object request = findRequestOnly(args);
        ActivityInfo ai = null;
        int reqUser = -1;
        if (request != null) {
            try {
                Object v = getField(request, "activityInfo");
                if (v instanceof ActivityInfo) {
                    ai = (ActivityInfo) v;
                }
                Object u = getField(request, "userId");
                if (u instanceof Integer) {
                    reqUser = (Integer) u;
                }
            } catch (Throwable ignored) {
            }
        }
        String pkg = null;
        ComponentName cn = intent.getComponent();
        if (cn != null) {
            pkg = cn.getPackageName();
        }
        if (isEmptyPkg(pkg)) {
            pkg = intent.getPackage();
        }
        if (isEmptyPkg(pkg) && ai != null) {
            pkg = ai.packageName;
        }
        if (isEmptyPkg(pkg) && (intent.getData() != null || intent.getAction() == Intent.ACTION_VIEW)) {
            ActivityInfo resolved = JinFreeze.resolveIntent(intent, 0);
            if (resolved != null) {
                pkg = resolved.packageName;
                ai = resolved;
            }
        }
        if (isEmptyPkg(pkg)) {
            return;
        }
        List<Integer> users = JinHookConfig.listedUsers(pkg);
        if (users.isEmpty()) {
            return;
        }
        int targetUser = users.contains(0) ? 0 : users.get(0);
        if (reqUser >= 0 && users.contains(reqUser)) {
            targetUser = reqUser;
        } else {
            for (Object arg : args) {
                if (arg instanceof Integer && users.contains(arg)) {
                    targetUser = (Integer) arg;
                    break;
                }
            }
        }
        boolean launcherStart = Intent.ACTION_MAIN.equals(intent.getAction())
                || intent.hasCategory(Intent.CATEGORY_LAUNCHER);
        boolean jinSelfOpen = intent.getBooleanExtra(
                com.jin.freeze.core.LaunchTarget.EXTRA_JIN_OPEN, false);
        boolean shortcutStart = intent.getBooleanExtra(
                com.jin.freeze.core.LaunchTarget.EXTRA_SHORTCUT_LAUNCH, false);
        // 与 DoL 同口径：桌面点置灰图标、凚列表/快捷方式打开、静默打开和网页免解链
        // 先真解暂停；其它来源保持原逻辑交给 executeRequest。
        boolean allow = launcherStart || jinSelfOpen || shortcutStart
                || JinHookConfig.silentOpenEnabled()
                || JinHookConfig.linkThawEnabled();
        if (!allow) {
            return;
        }
        boolean suspended = JinFreeze.isSuspendedNow(pkg, targetUser);
        boolean disabled = !JinFreeze.isEnabledNow(pkg, targetUser);
        android.util.Log.i("JinDoL", "early " + pkg + " u=" + targetUser
                + " susp=" + suspended + " dis=" + disabled
                + " main=" + launcherStart + " jin=" + jinSelfOpen);
        if (!suspended && !disabled) {
            return;
        }
        if (ai != null) {
            makeLaunchable(ai);
        }
        long t0 = SystemClock.uptimeMillis();
        if (disabled) {
            JinFreeze.enableForLaunch(pkg, targetUser);
        }
        java.util.concurrent.Future<?> unfreeze = JinFreeze.unfreezeNowAsync(pkg, targetUser);
        try {
            unfreeze.get(UNSUSPEND_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
        boolean s2 = JinFreeze.isSuspendedNow(pkg, targetUser);
        boolean d2 = !JinFreeze.isEnabledNow(pkg, targetUser);
        if (s2 || d2) {
            try {
                unfreeze.get(200, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (Throwable ignored) {
            }
            s2 = JinFreeze.isSuspendedNow(pkg, targetUser);
            d2 = !JinFreeze.isEnabledNow(pkg, targetUser);
        }
        android.util.Log.i("JinDoL", "early-done " + pkg + " u=" + targetUser
                + " susp=" + s2 + " dis=" + d2 + " ms=" + (SystemClock.uptimeMillis() - t0));
        if (s2 || d2) {
            HookDiag.fail("dol", pkg, "OPPO早拦截后仍冻结 susp=" + s2 + " dis=" + d2);
        } else {
            HookDiag.hit("dol", pkg, "OPPO早拦截解冻 ms=" + (SystemClock.uptimeMillis() - t0));
        }
    }

    private static Intent findIntentArg(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg instanceof Intent) {
                return (Intent) arg;
            }
        }
        for (Object arg : args) {
            if (arg != null && "com.android.server.wm.ActivityStarter$Request".equals(
                    arg.getClass().getName())) {
                try {
                    Object v = getField(arg, "intent");
                    if (v instanceof Intent) {
                        return (Intent) v;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static Object findRequestOnly(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg != null && "com.android.server.wm.ActivityStarter$Request".equals(
                    arg.getClass().getName())) {
                return arg;
            }
        }
        return null;
    }

    private static void oplusPrestartBefore(Object[] args, HookKit kit) {
        if (args == null || args.length == 0) {
            return;
        }
        Intent intent = findIntentArg(args);
        if (intent == null) {
            return;
        }
        String pkg = null;
        ComponentName cn = intent.getComponent();
        if (cn != null) {
            pkg = cn.getPackageName();
        }
        if (isEmptyPkg(pkg)) {
            pkg = intent.getPackage();
        }
        if (isEmptyPkg(pkg)) {
            return;
        }
        List<Integer> users = JinHookConfig.listedUsers(pkg);
        if (users.isEmpty()) {
            return;
        }
        int targetUser = users.contains(0) ? 0 : users.get(0);
        boolean launcherStart = Intent.ACTION_MAIN.equals(intent.getAction())
                || intent.hasCategory(Intent.CATEGORY_LAUNCHER);
        boolean jinSelfOpen = intent.getBooleanExtra(
                com.jin.freeze.core.LaunchTarget.EXTRA_JIN_OPEN, false);
        boolean shortcutStart = intent.getBooleanExtra(
                com.jin.freeze.core.LaunchTarget.EXTRA_SHORTCUT_LAUNCH, false);
        // 与 DoL 同口径：桌面点置灰图标（默认也会真解暂停）、凚列表/快捷方式打开、
        // 静默打开和网页免解链都先解暂停；其它来源保持原逻辑交给 executeRequest。
        boolean allow = launcherStart || jinSelfOpen || shortcutStart
                || JinHookConfig.silentOpenEnabled()
                || JinHookConfig.linkThawEnabled();
        if (!allow) {
            return;
        }
        boolean suspended = JinFreeze.isSuspendedNow(pkg, targetUser);
        boolean disabled = !JinFreeze.isEnabledNow(pkg, targetUser);
        if (!suspended && !disabled) {
            return;
        }
        java.util.concurrent.Future<?> unfreeze = JinFreeze.unfreezeNowAsync(pkg, targetUser);
        try {
            unfreeze.get(UNSUSPEND_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
        android.util.Log.i("JinDoL", "prestart " + pkg + " u=" + targetUser
                + " susp=" + suspended + " dis=" + disabled);
        kit.log("DoL Oplus 预启动解暂停: " + pkg + " user=" + targetUser
                + " launcher=" + launcherStart + " jinOpen=" + jinSelfOpen
                + " suspended=" + suspended + " disabled=" + disabled);
        HookDiag.hit("dol", pkg, "OPPO预启动解暂停 user=" + targetUser
                + " susp=" + suspended + " dis=" + disabled);
    }

    private static void prestartEnable(Object[] args, HookKit kit) {
        if (args == null || args.length == 0 || !(args[0] instanceof String)) {
            return;
        }
        String pkg = (String) args[0];
        if (pkg.isEmpty()) {
            return;
        }
        List<Integer> users = JinHookConfig.listedUsers(pkg);
        if (users.isEmpty()) {
            return;
        }
        // HyperOS 对分身启动也会走到这里，但传入的 userId 仍是 0；同包同时有主用户和分身时
        // 无法从这里判断点的是哪一个。宁可不提前启用，也不要误把主用户解冻；真正的
        // executeRequest 阶段会带正确的 userId（如 999）再启用并重解析。
        if (users.size() > 1) {
            return;
        }
        int userId = users.contains(0) ? 0 : users.get(0);
        if (JinFreeze.isEnabledNow(pkg, userId)) {
            return;
        }
        JinFreeze.enableForLaunch(pkg, userId);
        kit.log("DoL 预启动提前启用: " + pkg + " user=" + userId);
        HookDiag.hit("dol", pkg, "预启动提前启用 user=" + userId);
    }

    private static void handle(Object starterObj, Object[] args, HookKit kit) throws Exception {
        if (args == null || args.length == 0) {
            return;
        }
        Object request = findRequestArg(args);
        if (request == null) {
            return;
        }
        Intent intent = (Intent) getField(request, "intent");
        if (intent == null) {
            return;
        }
        Object userObj = getField(request, "userId");
        int userId = userObj instanceof Integer ? (Integer) userObj : 0;
        ActivityInfo activityInfo = (ActivityInfo) getField(request, "activityInfo");
        // 不再只认显式 component：流体云/网页/应用间跳转很多是只带 package 或隐式 scheme，
        // executeRequest 之前 component 仍是 null，只认 component 会直接跳过导致冻结应用拉不起来。
        String pkg = null;
        ComponentName cn = intent.getComponent();
        if (cn != null) {
            pkg = cn.getPackageName();
        }
        if (isEmptyPkg(pkg)) {
            pkg = intent.getPackage();
        }
        if (isEmptyPkg(pkg) && activityInfo != null) {
            pkg = activityInfo.packageName;
        }
        ActivityInfo resolvedEarly = null;
        if (isEmptyPkg(pkg) && (intent.getData() != null || intent.getDataString() != null
                || intent.getAction() == Intent.ACTION_VIEW
                || intent.getPackage() != null)) {
            resolvedEarly = JinFreeze.resolveIntent(intent, userId);
            if (resolvedEarly != null) {
                pkg = resolvedEarly.packageName;
            }
        }
        if (isEmptyPkg(pkg)) {
            return;
        }
        if (activityInfo == null && resolvedEarly != null) {
            activityInfo = resolvedEarly;
        }
        List<Integer> users = JinHookConfig.listedUsers(pkg);
        if (users.isEmpty()) {
            return;
        }
        int targetUser = users.contains(userId) ? userId : users.get(0);
        // 即停Lite：启动前先把冻住的进程解冻，否则被冻结进程无法响应启动
        if (JinHookConfig.tombEnabled()) {
            ProcessFreezer.thaw(pkg, targetUser);
        }
        // 解冻放行由三个开关共用：静默打开（点置灰图标）、网页免解链启动
        // （网页/scheme/推送等任意来源，全局免适配，2.10.45 起），以及「桌面始终显示」
        // 打开时的桌面图标启动（2.10.46 补：图标既然一直摆着，点开就必须真解冻，
        // 否则只有 QueryShield 伪造的启用态，系统里包还是停用，凚列表对不上、
        // 应用退出后进程被杀，再从列表点启动就成了冷启动）
        boolean launcherStart = isFromLauncher(request, intent);
        // 无感跳转唤醒：仅应用间跳转（调用方是第三方应用，非桌面、非凚自身）触发，
        // 与网页免解链的「任意来源」区分开。命中后解冻并在退后台时自动回冻。
        boolean appJump = JinHookConfig.jumpThawEnabled() && !launcherStart
                && isThirdPartyCaller(request, intent);
        // 快捷方式免解已并入无感跳转：桌面图标 / 磁贴由 QuickLaunchActivity 中转并带 EXTRA_SHORTCUT_LAUNCH，
// 与凚列表自身打开区分；回冻延时不单独设档，统一走合并后的回冻滑块。
        boolean shortcutLaunch = intent != null && intent.getBooleanExtra(
                com.jin.freeze.core.LaunchTarget.EXTRA_SHORTCUT_LAUNCH, false);
        boolean shortcutStart = JinHookConfig.shortcutThawEnabled()
                && shortcutLaunch && isJinSelf(request);
        // 免解中继：拼多多等应用用显式组件（如 AlipayGphone/TransProcessPayActivity）拉起冻结应用，
        // 这类 Intent 带 component，无法由凚的 Manifest 入口接收；在系统启动前真解冻并保留原 Intent，
        // 既能让支付页直接打开，也能把结果正常回传给调用方。桥接例外里的包不处理。
        boolean relayStart = JinHookConfig.relayEnabled() && !launcherStart
                && isThirdPartyCaller(request, intent) && !JinHookConfig.relayException(pkg);
        // 凚列表/最近行自己发起启动：直接沿用 DoL 活体解冻，在 system_server 里抹掉暂停/启用标记后立即放行，
        // 不在应用侧等 root shell / pm 子进程；效果类似黑白门「增强服务」的直接启动变灰应用。
        // 带双开时列表改用 shell am start，调用方包名会变成 com.android.shell，所以再加一个
        // 凚专属的 Boolean extra 作为标记，保证仍按「凚自己打开」处理，不弹系统暂停确认框。
        boolean jinOpenMarked = intent != null && intent.getBooleanExtra(
                com.jin.freeze.core.LaunchTarget.EXTRA_JIN_OPEN, false);
        boolean jinSelfOpen = isJinSelf(request) || jinOpenMarked;
        boolean silentOpen = JinHookConfig.silentOpenEnabled();
        boolean linkThaw = JinHookConfig.linkThawEnabled();
        boolean launcherShow = JinHookConfig.launcherShowEnabled();
        // 暂停态判定：真实状态查询或本次解析出的 ApplicationInfo 带 FLAG_SUSPENDED。
        // （system_server 内经 IPackageManager 查回的 flags 可能被裁剪，所以两路都认。）
        boolean suspendedNow = JinFreeze.isSuspendedNow(pkg, targetUser)
                || (activityInfo != null && activityInfo.applicationInfo != null
                && (activityInfo.applicationInfo.flags & FLAG_SUSPENDED) != 0);
        // 默认（所有开关关闭）时从桌面点暂停（置灰）图标：系统会放行但 suspend 状态仍留在系统里，
        // 应用退回后台就又被当暂停应用处理（冻结/通知抑制）。所以默认也走真解暂停，
        // 回后台不再被暂停——旧「置灰图标后台即停」的只放行一次效果不能默认出现。
        boolean pausedLauncher = launcherStart && !silentOpen && !linkThaw
                && !JinHookConfig.jumpThawEnabled() && !JinHookConfig.shortcutThawEnabled()
                && !(launcherShow && launcherStart)
                && suspendedNow;
        String diagFeature = shortcutStart ? "shortcut"
                : jinSelfOpen ? "jin_open"
                : launcherStart ? (silentOpen ? "silent" : "dol")
                : appJump ? "jump"
                : linkThaw ? "link" : "dol";
        if (!silentOpen && !linkThaw
                && !appJump && !shortcutStart && !relayStart && !jinSelfOpen
                && !(launcherShow && launcherStart) && !pausedLauncher) {
            // 主应用本身没被冻（因此不会走下面的解冻分支）时，从桌面点它仍要联动解冻副应用
            if (launcherStart) {
                thawSubs(pkg, targetUser, kit);
            }
            return;
        }
        if (relayStart) {
            kit.log("DoL 免解中继放行: " + pkg + " user=" + targetUser
                    + " disabled=" + !JinFreeze.isEnabledNow(pkg, targetUser));
        }
        // 真停用（disable-user）时 QueryShield 会把入口伪造出来给桌面用，activityInfo
        // 因此可能非空；只按「activityInfo 为空」判断 disable-user 会漏掉这条路，
        // 表现就是「点开了但没解冻」。这里补一次真实状态查询。
        boolean disabledNow = !JinFreeze.isEnabledNow(pkg, targetUser);
        if (activityInfo != null && activityInfo.applicationInfo != null) {
            // 已有 activityInfo：本次启动本来就拿得到入口，只需要把暂停/停用这两层
            // 系统态在内存里抹平即可。
            //
            // 2026-12-09 定位的坑：这里绝不能调 resolveAgain ——
            // Request.resolveActivity 一旦解析失败，会把 request.activityInfo 直接写成
            // null，把系统已经给好的 ActivityInfo 抹掉，executeRequest 随即判
            // 「Activity class ... does not exist」（result code=-92），桌面就停在原地
            // 或跳「应用信息」。表现正是「点第一下打不开，再点一下才行」，且只在
            // 解析偶发失败时出现。启用后立刻解析本来就常常拿不到（真机实测：
            // pm enable 后马上 resolve-activity 返回 No activity found）。
            ApplicationInfo app = activityInfo.applicationInfo;
            if (!disabledNow) {
                // 暂停态以真实状态查询为准：桌面路径解析出来的 activityInfo 有时不带
                // FLAG_SUSPENDED（实测 dozzle 桌面点暂停图标即如此），只看 app.flags 会漏解暂停。
                boolean flagSusp = (app.flags & FLAG_SUSPENDED) != 0;
                if (flagSusp || suspendedNow) {
                    // 只清启动用的 suspend 标记，不在 system_server 主线程里做解暂停的重活
                    // （在 ActivityStarter 里同步调 PMS 可能卡死主线程，触发 Watchdog 重启系统）。
                    makeLaunchable(activityInfo);
                    // 真正解暂停放后台线程，但放行前短超时等它收尾：否则本次启动请求
                    // 仍带着旧的 suspend 状态被系统拦下，表现为「要点好几次才拉起」。
                    // 只等后台任务的 Future（最多 250ms），不在主线程同步调 PMS。
                    java.util.concurrent.Future<?> unfreeze = JinFreeze.unfreezeNowAsync(pkg, targetUser);
                    try {
                        unfreeze.get(UNSUSPEND_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                    } catch (Throwable ignored) {
                    }
                    String how = JinHookConfig.linkThawEnabled() ? "免解链"
                            : (JinHookConfig.silentOpenEnabled() ? "静默打开" : "桌面打开");
                    kit.log(how + "解暂停完成: " + pkg);
                    HookDiag.hit(diagFeature, pkg, "解暂停 " + how + " user=" + targetUser);
                }
                scheduleRefreeze(pkg, targetUser, appJump, shortcutStart, jinSelfOpen);
                thawSubs(pkg, targetUser, kit);
                return;
            }
            // 系统里仍是停用：真启用（凚列表才跟着变）。
            // 先第一时间把包状态改成 ENABLED，抢在 HyperOS 预启动进程创建之前，
            // 避免预启动进程按禁用态启动、ContentProvider/WorkManager 没初始化。
            JinFreeze.enableForLaunch(pkg, targetUser);
            kit.log("DoL 启用并沿用已有 activityInfo: " + pkg + " user=" + targetUser
                    + " fromLauncher=" + launcherStart);
            HookDiag.hit(diagFeature, pkg, "启用放行 user=" + targetUser
                    + " fromLauncher=" + launcherStart);
            waitEnabled(pkg, targetUser);
            JinFreeze.unfreezeNow(pkg, targetUser);
            waitEnabled(pkg, targetUser);
            makeLaunchable(activityInfo);
            refreshActivityInfo(request, intent, activityInfo, targetUser, kit);
            scheduleRefreeze(pkg, targetUser, appJump, shortcutStart, jinSelfOpen);
            thawSubs(pkg, targetUser, kit);
            return;
        }
        // 解析不到 ActivityInfo：disable-user 冻结让解析直接失败，先真启用再重新解析。
        // 只靠 QueryShield 伪造的话，系统状态不变，凚列表还显示冻结，应用退出后
        // 进程被杀，下次启动就是冷启动。
        kit.log("DoL 解冻并重新解析: " + pkg + " user=" + targetUser
                + " disabled=" + disabledNow + " aiNull=" + (activityInfo == null)
                + " fromLauncher=" + launcherStart);
        JinFreeze.unfreezeNow(pkg, targetUser);
        waitEnabled(pkg, targetUser);
        // 重试到解析出结果为止：启用后立刻解析经常还是旧态，一次失败就放行等于白解冻。
        for (int i = 0; i < RESOLVE_RETRY; i++) {
            resolveAgain(starterObj, request, pkg, kit);
            ActivityInfo again = (ActivityInfo) getField(request, "activityInfo");
            if (again != null) {
                makeLaunchable(again);
                break;
            }
            if (i + 1 < RESOLVE_RETRY) {
                SystemClock.sleep(RESOLVE_GAP_MS);
            }
        }
        // Request.resolveActivity 在部分 ROM/大体积应用上启用后仍返回 null 缓存，
        // 直接取 IPackageManager 的 ActivityInfo 写回请求，保证首次启动即可放行。
        ActivityInfo resolvedInfo = (ActivityInfo) getField(request, "activityInfo");
        if (resolvedInfo == null) {
            ActivityInfo direct = intent.getComponent() != null
                    ? JinFreeze.resolveComponent(intent.getComponent(), targetUser)
                    : JinFreeze.resolveIntent(intent, targetUser);
            if (direct != null) {
                makeLaunchable(direct);
                setField(request, "activityInfo", direct);
                if (intent.getComponent() == null && direct.name != null) {
                    intent.setComponent(new ComponentName(direct.packageName, direct.name));
                }
                kit.log("DoL 直取 activityInfo 成功: " + pkg + " " + direct.name);
            } else {
                kit.log("DoL 直取 activityInfo 失败: " + pkg);
            }
        }
        ActivityInfo finalInfo = (ActivityInfo) getField(request, "activityInfo");
        if (finalInfo != null) {
            HookDiag.hit(diagFeature, pkg, "重新解析放行 user=" + targetUser
                    + " disabled=" + disabledNow + " fromLauncher=" + launcherStart);
        } else {
            HookDiag.fail(diagFeature, pkg, "重新解析后仍无 activityInfo user=" + targetUser);
        }
        scheduleRefreeze(pkg, targetUser, appJump, shortcutStart, jinSelfOpen);
        thawSubs(pkg, targetUser, kit);
    }

    /** 从 executeRequest 参数里找到 ActivityStarter.Request（兼容 Oplus 重载的参数顺序）。 */
    private static Object findRequestArg(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg != null
                    && "com.android.server.wm.ActivityStarter$Request".equals(arg.getClass().getName())) {
                return arg;
            }
        }
        return args.length > 0 ? args[0] : null;
    }

    /**
     * 启用并清掉预启动残留进程后，向 PMS 重新取一份真实启用态的 ActivityInfo 覆盖请求。
     * 不调用 Request.resolveActivity（它解析失败会把 activityInfo 写成 null），只在直取成功时替换；
     * 失败则继续用已经 makeLaunchable 过的旧对象兜底。
     */
    private static void refreshActivityInfo(Object request, Intent intent, ActivityInfo old,
                                            int userId, HookKit kit) {
        ComponentName cn = intent != null ? intent.getComponent() : null;
        if (cn == null && old != null
                && old.packageName != null && old.name != null) {
            cn = new ComponentName(old.packageName, old.name);
        }
        if (cn == null) {
            return;
        }
        ActivityInfo fresh = JinFreeze.resolveComponent(cn, userId);
        if (fresh == null) {
            kit.log("DoL 启用后刷新 activityInfo 失败，沿用旧对象: " + cn.getPackageName());
            return;
        }
        makeLaunchable(fresh);
        setField(request, "activityInfo", fresh);
        if (intent != null && intent.getComponent() == null && fresh.name != null) {
            // 隐式 / 只带 package 的跳转（如流体云拉淘宝）解析成功后补成显式组件，防止放行后系统再解析失败
            intent.setComponent(new ComponentName(fresh.packageName, fresh.name));
        }
        kit.log("DoL 启用后刷新 activityInfo: " + (cn != null ? cn.getPackageName() : fresh.packageName));
    }

    private static boolean isEmptyPkg(String pkg) {
        return pkg == null || pkg.isEmpty();
    }

    /** 等 enable 生效：先轮询真值，再留一点缓冲让 PMS 把新状态同步到解析缓存。 */
    private static void waitEnabled(String pkg, int userId) {
        long deadline = SystemClock.elapsedRealtime() + ENABLE_TIMEOUT_MS;
        while (!JinFreeze.isEnabledNow(pkg, userId)
                && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(20);
        }
        if (ENABLE_SETTLE_MS > 0L) {
            SystemClock.sleep(ENABLE_SETTLE_MS);
        }
    }

    /**
     * 把已解析出来的 ActivityInfo 抹成「可启动」：清 suspend 标记、置 enabled。
     * 只改内存里的这一份（本次启动用），不动系统里的真实状态——真实状态由
     * JinFreeze.unfreezeNow / unmute 那条链路负责。
     */
    private static void makeLaunchable(ActivityInfo ai) {
        if (ai == null) {
            return;
        }
        setField(ai, "enabled", Boolean.TRUE);
        ApplicationInfo app = ai.applicationInfo;
        if (app == null) {
            return;
        }
        app.flags &= ~FLAG_SUSPENDED;
        setField(app, "enabled", Boolean.TRUE);
        setField(app, "enabledSetting", 0);
    }

    /**
     * 主应用解冻后，把它登记的副应用一起解冻。
     *
     * <p>从凚列表里点开主应用时本来就会连带解冻副应用，但桌面图标走的是这条 hook：
     * 只认 intent 里的那一个包，副应用留着冻结，用户看到的就是「桌面打开主应用，
     * 副应用没解冻」。这里补上同一套联动。
     *
     * <p>副应用的解冻一律丢后台：它们在这次启动路径上不挡任何东西，
     * 在 ActivityStarter 里同步做 PMS 操作容易把 system_server 主线程拖住。
     */
    private static void thawSubs(String pkg, int userId, HookKit kit) {
        String mainKey = userId == 0 ? pkg : pkg + "@" + userId;
        java.util.List<String> subs = JinHookConfig.subsOf(mainKey);
        if (subs.isEmpty()) {
            return;
        }
        for (String sub : subs) {
            String subPkg = packagePart(sub);
            int subUser = userIdPart(sub);
            if (subPkg.isEmpty() || (subPkg.equals(pkg) && subUser == userId)) {
                continue;
            }
            JinFreeze.unfreezeNowAsync(subPkg, subUser);
            kit.log("副应用随主应用解冻: " + sub);
            HookDiag.hit("dol", subPkg, "副应用随主应用解冻 user=" + subUser);
        }
    }

    /** 实例键里的包名部分（pkg@999 → pkg）。 */
    private static String packagePart(String key) {
        if (key == null) {
            return "";
        }
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    /** 实例键里的用户号（pkg@999 → 999，没有则 0）。 */
    private static int userIdPart(String key) {
        if (key != null) {
            int at = key.lastIndexOf('@');
            if (at > 0) {
                try {
                    return Integer.parseInt(key.substring(at + 1).trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 0;
    }

    /** 重新解析 activityInfo：清 suspend 标记 / 真启用之后都走一次，让本次启动拿到新状态。 */
    private static void resolveAgain(Object starterObj, Object request, String pkg, HookKit kit) {
        try {
            Object supervisor = getField(starterObj, "mSupervisor");
            Method resolve = null;
            for (Method method : request.getClass().getDeclaredMethods()) {
                if ("resolveActivity".equals(method.getName()) && method.getParameterCount() == 1) {
                    resolve = method;
                    break;
                }
            }
            if (resolve != null && supervisor != null) {
                resolve.setAccessible(true);
                resolve.invoke(request, supervisor);
                kit.log("DoL resolveActivity 完成: " + pkg);
            }
        } catch (Throwable t) {
            kit.log("DoL resolveActivity 失败 " + pkg + ": " + t);
        }
    }

    /**
     * 解冻后按来源登记回冻：
     * - 跳转唤醒（appJump）：用 jump_refreeze（默认 120 秒）；
     * - 网页免解链（link_thaw）：用 link_refreeze（默认不回冻）。
     * 静默打开/桌面图标启动不登记回冻，回冻仍交给划卡/锁屏通道。
     * 只有真正「本次执行了免解链或跳转唤醒解冻」才调度，避免影响其它通道。
     */
    private static void scheduleRefreeze(String pkg, int userId, boolean appJump,
                                        boolean shortcutStart, boolean listOpen) {
        if (listOpen && !shortcutStart) {
            // 从凚自己的列表/最近行打开：确实解冻并保持打开，不回冻；回冻仍交给划卡/锁屏通道
            return;
        }
        if (shortcutStart) {
            // 快捷方式有自己的档位（立即 / N 秒 / 不回冻），优先于另外两条
            RefreezeScheduler.schedule(pkg, userId,
                    JinHookConfig.shortcutRefreezeSeconds(), true,
                    RefreezeScheduler.REASON_SHORTCUT);
        } else if (appJump) {
            RefreezeScheduler.schedule(pkg, userId,
                    JinHookConfig.jumpRefreezeSeconds(), true);
        } else if (JinHookConfig.linkThawEnabled()) {
            RefreezeScheduler.schedule(pkg, userId,
                    JinHookConfig.linkRefreezeSeconds(), false);
        }
    }

    /**
     * 这次启动是不是「从桌面点图标」：callingPackage 是系统当前桌面，或者意图本身就是
     * 桌面入口（带 CATEGORY_LAUNCHER）。冻结管家没这一步——它在 Launcher 里自己适配入口；
     * 凚的桌面图标是 QueryShield 伪造出来的，点开时必须在启动路径上补真解冻。
     */
    private static boolean isFromLauncher(Object request, Intent intent) {
        if (intent != null && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            return true;
        }
        try {
            Object caller = getField(request, "callingPackage");
            if (!(caller instanceof String)) {
                return false;
            }
            String home = homePackage();
            return home != null && home.equals(caller);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 这次启动是不是凚自己发起的（快捷方式 / 磁贴都经 QuickLaunchActivity 中转）。 */
    private static boolean isJinSelf(Object request) {
        try {
            Object caller = getField(request, "callingPackage");
            return caller instanceof String && "com.jin.freeze".equals(caller);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 调用方是不是「第三方应用」：callingPackage 非空、不是凚自身、不是桌面。
     * 用于区分「应用间跳转」（购物拉起支付）与桌面图标启动/系统自身启动。
     * 取不到 callingPackage 时保守返回 false（不触发跳转唤醒，按原逻辑走）。
     */
    private static boolean isThirdPartyCaller(Object request, Intent intent) {
        try {
            Object caller = getField(request, "callingPackage");
            String c = caller instanceof String ? (String) caller : null;
            if (c == null || c.isEmpty()) {
                // callingPackage 取不到（PendingIntent / 系统代发）时，用意图特征兜底：
                // 显式指定组件且不是桌面入口的跳转，仍按应用间跳转处理，保证托管让路生效。
                return intent != null && intent.getComponent() != null
                        && !intent.hasCategory(Intent.CATEGORY_LAUNCHER);
            }
            if (c.equals("com.jin.freeze") || c.equals("android")) {
                return false;
            }
            String home = homePackage();
            return home == null || !home.equals(c);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 系统当前桌面包名（PackageManagerInternal.getHomeActivities）；取不到返回 null。 */
    private static volatile String homePackage;
    private static volatile boolean homeResolved;

    private static String homePackage() {
        // 只有真正解析成功才缓存：开机早期 PMI 还没注册时不要永久缓存 null
        if (homeResolved && homePackage != null) {
            return homePackage;
        }
        try {
            Object pmi = JinFreeze.packageManagerInternal();
            if (pmi != null) {
                for (Method method : pmi.getClass().getMethods()) {
                    if (!"getHomeActivities".equals(method.getName())
                            || method.getParameterCount() != 1) {
                        continue;
                    }
                    java.util.ArrayList<Object> out = new java.util.ArrayList<>();
                    method.invoke(pmi, out);
                    for (Object info : out) {
                        Object ai = getField(info, "activityInfo");
                        Object name = ai == null ? null : getField(ai, "packageName");
                        if (name instanceof String) {
                            homePackage = (String) name;
                            homeResolved = true;
                            break;
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
            // 查询失败就只认 CATEGORY_LAUNCHER 这一条判据
        }
        return homePackage;
    }

    /** 同名重载取参数最多的那个（与 Thanox XposedHelpersExt.findMethodWithMostArgs 一致）。 */
    private static Method findMostArgs(Class<?> clazz, String name) {
        Method best = null;
        for (Method method : clazz.getDeclaredMethods()) {
            if (!name.equals(method.getName())) {
                continue;
            }
            if (best == null || method.getParameterCount() > best.getParameterCount()) {
                best = method;
            }
        }
        return best;
    }

    private static Object getField(Object target, String name) throws Exception {
        Field field = null;
        Class<?> clazz = target.getClass();
        while (clazz != null && field == null) {
            try {
                field = clazz.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                clazz = clazz.getSuperclass();
            }
        }
        if (field == null) {
            return null;
        }
        field.setAccessible(true);
        return field.get(target);
    }

    /** 反射写字段（含父类）；写不进去就返回 false，调用方不依赖结果。 */
    private static boolean setField(Object target, String name, Object value) {
        if (target == null) {
            return false;
        }
        Field field = null;
        Class<?> clazz = target.getClass();
        while (clazz != null && field == null) {
            try {
                field = clazz.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                clazz = clazz.getSuperclass();
            }
        }
        if (field == null) {
            return false;
        }
        try {
            field.setAccessible(true);
            field.set(target, value);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Class<?> findClass(String name, ClassLoader classLoader) {
        try {
            return Class.forName(name, false, classLoader);
        } catch (Throwable t) {
            return null;
        }
    }
}