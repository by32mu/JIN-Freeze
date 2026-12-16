package com.jin.freeze.core;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 计划任务执行引擎（App 侧）。
 *
 * - LSPosed 激活（当前通道是 Root 且模块心跳在线）时：不排 App 闹钟，规则写进 hook 配置，
 *   由 system_server 里的 {@code ScheduleHook} 用系统闹钟到点执行；凚进程死掉也不影响。
 * - Root / Shizuku：App 侧 AlarmManager（RTC_WAKEUP 精确闹钟）+ 广播接收器，
 *   到点把凚进程拉起，用 PrivShell 执行完再排下一次。划掉后台没事；强行停止后
 *   再次打开凚（{@link #arm(Context)}）会自动重新激活。
 * - Dhizuku / 无权限：不排任何东西。
 */
public final class ScheduleEngine {

    public static final String ACTION_ALARM = "com.jin.freeze.action.PLAN_ALARM";
    /** 通知 system_server 的 LSPosed 模块：计划配置变了，重新读配置并重排闹钟。 */
    public static final String ACTION_REFRESH = "com.jin.freeze.action.PLAN_REFRESH";
    public static final String ACTION_DONE = "com.jin.freeze.action.PLAN_DONE";

    private static final int REQ_ALARM = 0x9A11;
    /** 判定「到点」的窗口：闹钟可能晚到几十秒。 */
    private static final long DUE_WINDOW_MS = 90_000L;

    private ScheduleEngine() {
    }

    /** 重新激活：算出下一次触发并排好（打开凚 / 修改计划 / 开机 / 改通道后调用）。 */
    public static void arm(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        try {
            int ch = PlanStore.channel(app);
            if (ch == PlanStore.CH_LSPOSED) {
                cancelAlarm(app);
                // LSPosed 优先：计划由 system_server 的 ScheduleHook 负责
                try {
                    SwipeFreeze.sync(app);
                } catch (Throwable ignored) {
                }
                notifyModule(app);
                return;
            }
            if (ch == PlanStore.CH_ROOT_FAST) {
                // Root（极速）：划卡/锁屏/回后台由常驻守护执行；计划到点由 App 侧的
                // 精确闹钟（RTC_WAKEUP）唤醒 CPU，守护进程随即每秒 tick 执行，执行完释放
                RootFastLite.syncAsync(app);
                scheduleNext(app);
                return;
            }
            if (ch == PlanStore.CH_ROOT) {
                // Root：App 侧精确闹钟到点拉起凚进程执行；强行停止后再次打开凚会重新 arm
                scheduleNext(app);
                return;
            }
            if (ch == PlanStore.CH_SHIZUKU) {
                // Shizuku：规则写进 /data/local/tmp/jin_lite/config.json（或 AIDL 推给
                // JinLiteService），由 shell 侧常驻进程每秒 tick 自己执行，强停凚也不影响；
                // App 侧不排闹钟，避免双跑
                cancelAlarm(app);
                try {
                    ShizukuLite.syncAsync(app);
                } catch (Throwable ignored) {
                }
                return;
            }
            cancelAlarm(app);
        } catch (Throwable ignored) {
        }
    }

    private static void notifyModule(Context app) {
        try {
            Intent i = new Intent(ACTION_REFRESH).setPackage("android");
            i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            app.sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent alarmPendingIntent(Context app) {
        Intent intent = new Intent(ACTION_ALARM).setPackage(app.getPackageName());
        return PendingIntent.getBroadcast(app, REQ_ALARM, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void cancelAlarm(Context app) {
        try {
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                am.cancel(alarmPendingIntent(app));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 算最早的下一次触发并排精确闹钟；顺手把已过期的单次计划标成停用。 */
    private static void scheduleNext(Context app) {
        List<PlanStore.Plan> plans = PlanStore.load(app);
        long now = System.currentTimeMillis();
        long earliest = -1L;
        boolean changed = false;
        for (PlanStore.Plan p : plans) {
            if (!p.enabled) {
                continue;
            }
            long fire = PlanStore.nextFire(p, now);
            if (fire < 0) {
                if (PlanStore.REPEAT_ONCE.equals(p.repeat)) {
                    // 单次已过期：停用，不再参与
                    p.enabled = false;
                    changed = true;
                }
                continue;
            }
            if (earliest < 0 || fire < earliest) {
                earliest = fire;
            }
        }
        if (changed) {
            PlanStore.save(app, plans);
        }
        cancelAlarm(app);
        if (earliest < 0) {
            return;
        }
        try {
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = alarmPendingIntent(app);
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, pi);
            } catch (Throwable denied) {
                // Android 12+ 没有精确闹钟授权：退化为非精确闹钟，仍会到点附近唤醒
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, pi);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 闹钟到点（App 通道）：执行所有到点计划，然后排下一次。 */
    public static void runDue(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        int ch = PlanStore.channel(app);
        if (ch == PlanStore.CH_LSPOSED) {
            // 由 system_server 里的 hook 自己执行与重排
            cancelAlarm(app);
            return;
        }
        if (ch == PlanStore.CH_ROOT_FAST) {
            // 闹钟已把 CPU 唤醒：等 jin_fast 守护每秒 tick 把到点计划跑完，
            // 再排下一次精确闹钟（不常驻持有唤醒锁，执行完即可休眠）
            try {
                Thread.sleep(2500L);
            } catch (InterruptedException ignored) {
            }
            scheduleNext(app);
            RootFastLite.syncAsync(app);
            return;
        }
        if (ch != PlanStore.CH_ROOT) {
            // Shizuku 由 shell 侧常驻进程自己执行；LSPosed / 无权限都不走 App 闹钟
            cancelAlarm(app);
            return;
        }
        List<PlanStore.Plan> plans = PlanStore.load(app);
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (PlanStore.Plan p : plans) {
            if (!p.enabled) {
                continue;
            }
            long fire = PlanStore.nextFire(p, now - DUE_WINDOW_MS);
            if (fire <= 0 || fire > now + 2000L) {
                continue;
            }
            try {
                executePlan(app, p);
            } catch (Throwable ignored) {
            }
            if (PlanStore.REPEAT_ONCE.equals(p.repeat)) {
                p.enabled = false;
                changed = true;
            }
        }
        if (changed) {
            PlanStore.save(app, plans);
        }
        scheduleNext(app);
    }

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

    private static String packagePart(String key) {
        if (key == null) {
            return null;
        }
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    private static int userIdPart(String key) {
        if (key == null) {
            return 0;
        }
        int at = key.lastIndexOf('@');
        if (at <= 0) {
            return 0;
        }
        try {
            return Integer.parseInt(key.substring(at + 1).trim());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String labelOf(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            CharSequence cs = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            return cs == null ? pkg : cs.toString();
        } catch (Throwable ignored) {
            return pkg;
        }
    }

    private static void executePlan(Context c, PlanStore.Plan p) {
        Set<String> keys = new HashSet<>();
        if (p.byTags()) {
            if (p.tags != null && !p.tags.isEmpty()) {
                keys.addAll(TagIndex.keysInTags(c, new HashSet<>(p.tags)));
            }
        } else if (p.apps != null) {
            keys.addAll(p.apps);
        }
        if (keys.isEmpty()) {
            return;
        }
        boolean freeze = p.isFreeze();
        SharedPreferences sp = c.getSharedPreferences("freeze_list", Context.MODE_PRIVATE);
        boolean keepIcon = sp.getBoolean("keep_launcher_icon", false);
        boolean whiteOn = Whitelist.enabled(c);
        Set<String> whiteKeys = whiteOn ? Whitelist.keys(c) : Collections.<String>emptySet();
        Set<String> hiddenKeys = HideSupport.hiddenIntentKeys(c);

        List<String> main = new ArrayList<>();
        List<String> clones = new ArrayList<>();
        for (String key : keys) {
            String pkg = packagePart(key);
            if (pkg == null || pkg.isEmpty() || !pkg.matches("[A-Za-z0-9._]+")) {
                continue;
            }
            int userId = userIdPart(key);
            if (freeze && isWhitelisted(whiteOn, whiteKeys, key, userId)) {
                continue;
            }
            if (freeze && hiddenKeys.contains(key)) {
                // 隐藏项：冻结时恢复隐藏，不再停用/暂停
                try {
                    HideSupport.hide(c, pkg, userId);
                } catch (Throwable ignored) {
                }
                continue;
            }
            if (userId == 0) {
                main.add(pkg);
            } else {
                clones.add(key);
            }
        }
        if (!main.isEmpty()) {
            if (freeze) {
                freezeMain(c, main, keepIcon);
            } else {
                unfreezeMain(c, main);
            }
        }
        for (String key : clones) {
            String pkg = packagePart(key);
            int userId = userIdPart(key);
            if (pkg == null || userId == 0) {
                continue;
            }
            if (freeze) {
                PrivShell.exec("pm disable-user --user " + userId + " " + pkg
                        + " >/dev/null 2>&1", 30);
            } else {
                PrivShell.exec("pm unsuspend --user " + userId + " " + pkg
                        + " >/dev/null 2>&1; pm enable --user " + userId + " " + pkg
                        + " >/dev/null 2>&1", 30);
            }
        }
    }

    private static void freezeMain(Context c, List<String> main, boolean keepIcon) {
        Set<String> suspendedBefore = SuspendSupport.suspendedAmong(main);
        List<String> pauseTodo = new ArrayList<>();
        List<String> disableTodo = new ArrayList<>();
        for (String pkg : main) {
            if (suspendedBefore.contains(pkg)) {
                continue;
            }
            boolean pause = FreezeStyle.usePause(c, pkg, pkg, keepIcon);
            if (pause) {
                pauseTodo.add(pkg);
            } else {
                disableTodo.add(pkg);
            }
        }
        if (!disableTodo.isEmpty()) {
            StringBuilder cmd = new StringBuilder();
            List<String> labels = new ArrayList<>();
            for (String pkg : disableTodo) {
                cmd.append("pm disable-user --user 0 ").append(pkg)
                        .append(" >/dev/null 2>&1 & ");
                labels.add(pkg);
            }
            cmd.append("wait");
            PrivShell.exec(cmd.toString(), Math.max(30, 10 + labels.size() * 2));
        }
        if (!pauseTodo.isEmpty()) {
            boolean root = PrivShell.mode() == PrivShell.Mode.ROOT;
            if (root) {
                // root 下暂停必须走 CLI（suspender=com.android.shell），与快捷方式/底部按钮同口径
                java.util.Map<String, String> labels = new java.util.HashMap<>();
                for (String pkg : pauseTodo) {
                    labels.put(pkg, labelOf(c, pkg));
                }
                java.util.Map<String, Boolean> res =
                        SuspendSupport.cliBatchForceStop(c, pauseTodo, labels, 0, null);
                if (res == null) {
                    for (String pkg : pauseTodo) {
                        SuspendSupport.suspend(c, pkg, labelOf(c, pkg));
                    }
                }
            } else {
                for (String pkg : pauseTodo) {
                    SuspendSupport.suspend(c, pkg, labelOf(c, pkg));
                }
            }
            // 核对真值：还是启用态又没暂停的，按暂停通道补一次
            Set<String> after = SuspendSupport.suspendedAmong(pauseTodo);
            List<String> retry = new ArrayList<>();
            for (String pkg : pauseTodo) {
                if (!after.contains(pkg)) {
                    retry.add(pkg);
                }
            }
            if (!retry.isEmpty()) {
                for (String pkg : retry) {
                    SuspendSupport.suspend(c, pkg, labelOf(c, pkg));
                }
                Set<String> again = SuspendSupport.suspendedAmong(retry);
                if (!again.isEmpty()) {
                    after.addAll(again);
                }
            }
            SuspendSupport.remember(c, after);
            for (String pkg : after) {
                FreezeStyle.set(c, pkg, FreezeStyle.PAUSE);
            }
        }
        for (String pkg : disableTodo) {
            FreezeStyle.set(c, pkg, FreezeStyle.FREEZE);
            SuspendSupport.forget(c, pkg);
        }
        SwipeFreeze.syncAsync(c);
    }

    private static void unfreezeMain(Context c, List<String> main) {
        Set<String> suspendedBefore = SuspendSupport.suspendedAmong(main);
        StringBuilder cmd = new StringBuilder();
        for (String pkg : main) {
            cmd.append("pm enable --user 0 ").append(pkg).append(" >/dev/null 2>&1 & ");
        }
        cmd.append("wait");
        PrivShell.exec(cmd.toString(), Math.max(30, 10 + main.size() * 2));
        if (!suspendedBefore.isEmpty()) {
            // 主用户暂停是 com.android.shell 身份，pm unsuspend 静默失败，按真值用 CLI 撤一次
            List<String> suspTodo = new ArrayList<>();
            for (String pkg : main) {
                if (suspendedBefore.contains(pkg)) {
                    suspTodo.add(pkg);
                }
            }
            if (!suspTodo.isEmpty()) {
                SuspendSupport.unsuspendBatch(c, suspTodo);
            }
        }
        for (String pkg : main) {
            SuspendSupport.forget(c, pkg);
        }
    }
}