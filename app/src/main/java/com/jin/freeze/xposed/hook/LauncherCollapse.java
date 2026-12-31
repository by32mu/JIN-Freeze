package com.jin.freeze.xposed.hook;

import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.JinHookConfig;
import com.jin.freeze.xposed.runtime.ProcessFreezer;

import com.jin.freeze.core.lsp.SwipeFreeze;

import android.content.ComponentName;
import android.content.Intent;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 收敛冻结应用的多个桌面入口（2026-12-06 今日头条 5 图标）。
 *
 * 背景：今日头条这类带「换图标」功能的 app 会声明多个 LAUNCHER 入口
 * （MainActivity + ugIcon1/2、searchIcon1/2 变体）。凚冻结走「先 enable 再
 * suspend」或 disable→enable 循环时，桌面包可用事件会为全部启用中的
 * LAUNCHER 入口补图标，重复图标就此留在工作区；凚的查询层去重
 * （LauncherHideHook）只影响抽屉查询，清不掉已加入工作区的旧图标。
 *
 * 手法：凚名单内且已冻结的包，把「除默认启动 Activity 外」的 LAUNCHER
 * 入口逐个停用（system_server uid=1000 自身可改任意组件状态，root 之外
 * 的 Shizuku 通道做不到这一步，靠模块侧补齐）。桌面随后会按「组件停用」
 * 事件自动清掉指向这些组件的旧快捷方式，再冻结/解冻也不会补出新图标。
 * 应用自己的换图标功能需要某个变体时会重新启用它，不冲突。
 *
 * 载体：ProcessFreezer 已有的 30 秒配置复核线程（GUARD），每包每开机只
 * 处理一次；JinFreeze 冻结成功路径也会即时调一次。查询失败不算完成，
 * 下一轮复核重试。
 */
public final class LauncherCollapse {

    private static final String SELF = "com.jin.freeze";
    /** PackageManager.GET_MATCH_DISABLED_COMPONENTS：换图标变体通常是停用态，不带查不到。 */
    private static final int MATCH_DISABLED_COMPONENTS = 512;
    private static final int COMPONENT_ENABLED_STATE_DISABLED = 2;
    /** ActivityInfo.enabled：0=default 1=启用 2=停用。 */
    private static final int ENABLED_STATE_DISABLED = 2;

    /** 本开机已处理过（成功收敛或确认无多余入口）的实例键。 */
    private static final Set<String> DONE = new HashSet<>();

    /** 本开机已翻转过（死图标清理）的实例键：每包每开机只翻一次。 */
    private static final Set<String> FLIPPED = new HashSet<>();

    private LauncherCollapse() {
    }

    /** ProcessFreezer 的 30 秒复核线程调用：遍历名单，异常全部吞掉。 */
    public static void check() {
        try {
            JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
            if (snap == null || snap.packages.isEmpty()) {
                return;
            }
            for (String key : snap.packages) {
                if (key == null || DONE.contains(key)) {
                    continue;
                }
                int at = key.lastIndexOf('@');
                String pkg = at > 0 ? key.substring(0, at) : key;
                int userId = at > 0 ? parseIntSafe(key.substring(at + 1).trim()) : 0;
                if (pkg.isEmpty() || SELF.equals(pkg) || "android".equals(pkg)) {
                    DONE.add(key);
                    continue;
                }
                if (collapse(pkg, userId)) {
                    DONE.add(key);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 收敛一个包的多余 LAUNCHER 入口。
     *
     * @return true = 已处理完（停用了多余入口，或确认只有一个入口/无变化）；
     *         false = 查询失败，调用方可稍后重试
     */
    public static boolean collapse(String pkg, int userId) {
        try {
            Object ipm = JinFreeze.packageManager();
            if (ipm == null) {
                return false;
            }
            List<?> all = queryLaunchers(ipm, pkg, "android.intent.category.LAUNCHER", userId);
            if (all == null || all.size() <= 1) {
                return true;
            }
            // 默认入口：MAIN+INFO 优先（冻结管家 QueryPatch 同款口径），退 LAUNCHER 第一条
            List<?> info = queryLaunchers(ipm, pkg, "android.intent.category.INFO", userId);
            String def = activityName(info != null && !info.isEmpty() ? info.get(0) : all.get(0));
            if (def == null || def.isEmpty()) {
                return false;
            }
            Method set = ipm.getClass().getMethod("setComponentEnabledSetting",
                    ComponentName.class, int.class, int.class, int.class);
            int changed = 0;
            for (Object ri : all) {
                Object ai = ri.getClass().getField("activityInfo").get(ri);
                String cls = (String) ai.getClass().getField("name").get(ai);
                if (cls == null || def.equals(cls)) {
                    continue;
                }
                int enabled = ai.getClass().getField("enabled").getInt(ai);
                if (enabled == ENABLED_STATE_DISABLED) {
                    continue;
                }
                set.invoke(ipm, new ComponentName(pkg, cls),
                        COMPONENT_ENABLED_STATE_DISABLED, 0, userId);
                changed++;
            }
            if (changed > 0) {
                android.util.Log.w("JinSwipeFreeze",
                        "桌面入口收敛 " + pkg + ": 停用 " + changed + " 个多余 LAUNCHER 入口");
            }
            // 兜底：MIUI 桌面对「组件停用」事件不清理工作区旧条目，重启恢复还会把
            // 停用变体的死图标加回来（2026-12-06 实测 launcher4x7.db 557~560）；
            // 只有包级事件（suspend/unsuspend）会让桌面重扫。对多入口名单包翻转一次
            // （终点保持原状态），桌面重扫时变体已停用 + PMS 查询层已滤掉，死条目被清。
            if (all.size() > 1) {
                scheduleFlip(pkg, userId);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** MAIN + 指定 category、限定包名的 LAUNCHER 入口查询（含停用组件）。 */
    private static List<?> queryLaunchers(Object ipm, String pkg, String category, int userId) {
        try {
            Intent intent = new Intent("android.intent.action.MAIN");
            intent.addCategory(category);
            intent.setPackage(pkg);
            for (Method m : ipm.getClass().getMethods()) {
                if (!"queryIntentActivities".equals(m.getName())) {
                    continue;
                }
                Class<?>[] ps = m.getParameterTypes();
                if (ps.length == 4 && ps[0] == Intent.class && ps[1] == String.class
                        && ps[2] == int.class && ps[3] == int.class) {
                    Object r = m.invoke(ipm, intent, null, MATCH_DISABLED_COMPONENTS, userId);
                    if (r instanceof List) {
                        return (List<?>) r;
                    }
                    return (List<?>) r.getClass().getMethod("getList").invoke(r);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** ResolveInfo → ActivityInfo.name。 */
    private static String activityName(Object resolveInfo) {
        try {
            Object ai = resolveInfo.getClass().getField("activityInfo").get(resolveInfo);
            return (String) ai.getClass().getField("name").get(ai);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 包级翻转清理死图标：suspend ↔ unsuspend 各一次，终点保持原状态。
     * 异步执行，不阻塞 30 秒复核主循环；先停 3 秒让刚做的组件停用事件落地，
     * 再等 6 秒让桌面完成重扫（实测 5→1）。
     */
    private static void scheduleFlip(String pkg, int userId) {
        String key = pkg + "@" + userId;
        synchronized (FLIPPED) {
            if (!FLIPPED.add(key)) {
                return;
            }
        }
        Thread t = new Thread(() -> flipForCleanup(pkg, userId), "jin-flip-" + pkg);
        t.setDaemon(true);
        t.start();
    }

    private static void flipForCleanup(String pkg, int userId) {
        try {
            boolean was = LauncherHideHook.isSuspended(pkg, userId);
            Thread.sleep(3000L);
            if (!JinFreeze.setSuspended(pkg, userId, !was, SELF)) {
                return;
            }
            Thread.sleep(6000L);
            JinFreeze.setSuspended(pkg, userId, was, SELF);
            android.util.Log.w("JinSwipeFreeze",
                    "桌面死图标清理翻转 " + pkg + " (原状态 " + (was ? "暂停" : "启用") + ")");
        } catch (Throwable ignored) {
        }
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable t) {
            return 0;
        }
    }
}