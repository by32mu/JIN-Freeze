package com.jin.freeze.xposed;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 冻结实现：system_server 内直接调 IPackageManager.setApplicationEnabledSetting，
 * 等价于 root 执行 pm disable-user --user 0 <pkg>。
 */
final class JinFreeze {

    private static final String CALLER = "com.jin.freeze";
    private static final String SELF_PKG = "com.jin.freeze";
    /** 暂停冻结用的 suspender：和 shell/pm 身份一致，App 侧 pm unsuspend 与静默打开都能撤销。 */
    private static final String SUSPEND_CALLER = "com.android.shell";
    private static final String SUSPEND_DIALOG_INFO = "android.content.pm.SuspendDialogInfo";
    private static final String SUSPEND_TITLE = "应用已被凚冻结";
    private static final String SUSPEND_MESSAGE = "该应用已被凚暂停，左下角打开应用。";
    private static final String SUSPEND_BUTTON = "打开应用";
    /** 自动冻结流水：system_server 直接写，凚 用 root 读进诊断包。 */
    static final String OPS_PATH = "/data/system/jin_freeze_ops.log";
    private static final Object OPS_LOCK = new Object();
    /** 统计事件流水：冻结/解冻事件逐条追加，供凚「统计事件」聚合。 */
    private static final String STATS_PATH = "/data/system/jin_freeze_stats.log";
    private static final Object STATS_LOCK = new Object();

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-swipe-freeze");
        t.setDaemon(true);
        return t;
    });

    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static volatile Object ipm;

    private JinFreeze() {
    }

    /** 展开一层主副关联：主应用在冻结集合里时，把名单内、未在白名单的副应用一起带上。 */
    private static List<JinHookConfig.Instance> withCompanions(
            Collection<JinHookConfig.Instance> instances) {
        List<JinHookConfig.Instance> out = new ArrayList<>(instances);
        Set<String> seen = new HashSet<>();
        for (JinHookConfig.Instance instance : out) {
            if (instance != null) {
                seen.add(instance.key());
            }
        }
        int mainCount = out.size();
        for (int i = 0; i < mainCount; i++) {
            JinHookConfig.Instance main = out.get(i);
            if (main == null || main.pkg == null || main.pkg.isEmpty()) {
                continue;
            }
            String mainKey = main.userId == 0 ? main.pkg : main.pkg + "@" + main.userId;
            for (String sub : JinHookConfig.subsOf(mainKey)) {
                JinHookConfig.Instance si = JinHookConfig.parseInstance(sub);
                if (si == null || seen.contains(si.key())) {
                    continue;
                }
                if (!JinHookConfig.isListed(si.pkg, si.userId)) {
                    continue;
                }
                seen.add(si.key());
                out.add(si);
            }
        }
        return out;
    }

    /** 批量冻结：每条按自己的用户号执行；整批只落一次盘（1 行汇总 + 失败明细）。 */
    static void freezeAll(Collection<JinHookConfig.Instance> instances, String reason) {
        freezeAll(instances, reason, null);
    }

    interface FreezeListener {
        void onFrozen(JinHookConfig.Instance instance);
    }

    /** 带回调的批量冻结：仅对「本次真正新冻住」的实例回调（原本已冻结/隐藏的不回调）。 */
    static void freezeAll(Collection<JinHookConfig.Instance> instances, String reason,
                          FreezeListener listener) {
        if (instances == null || instances.isEmpty()) {
            return;
        }
        final List<JinHookConfig.Instance> list = withCompanions(instances);
        EXECUTOR.execute(() -> {
            int done = 0;
            int skipped = 0;
            List<String> failed = new ArrayList<>();
            ProtectGate.Prep prep = ProtectGate.prepare(reason);
            for (JinHookConfig.Instance instance : list) {
                if (instance == null || instance.pkg == null || instance.pkg.isEmpty()
                        || SELF_PKG.equals(instance.pkg) || "android".equals(instance.pkg)) {
                    continue;
                }
                // 压制保护：充电中 / 有通知 / 正在前台 / 窗口可见 / 正在使用等时跳过本次冻结（划卡仅豁免前台）
                if (ProtectGate.skipReason(instance.pkg, instance.userId, prep) != null) {
                    skipped++;
                    continue;
                }
                // 状态保持由 freezeOne 统一判断：已隐藏/已冻结的保持原状态
                String key = instance.key();
                if (!IN_FLIGHT.add(key)) {
                    continue;
                }
                int status = 0;
                try {
                    status = freezeOneStatus(instance.pkg, instance.userId);
                } catch (Throwable t) {
                    status = 0;
                } finally {
                    IN_FLIGHT.remove(key);
                }
                if (status != 0) {
                    done++;
                    if (status == 1) {
                        appendStat(key, isRefreezeReason(reason) ? "refreeze" : "freeze", reason, "lsp");
                    }
                    if (status == 1 && listener != null) {
                        try {
                            listener.onFrozen(instance);
                        } catch (Throwable ignored) {
                        }
                    }
                } else {
                    failed.add(key);
                }
            }
            appendOps(reason + (skipped > 0 ? "（保护跳过 " + skipped + "）" : ""),
                    list.size(), done, failed);
        });
    }

    /** 批量解冻：供解锁后恢复等场景使用，整批只落一次流水。 */
    static void unfreezeAll(Collection<JinHookConfig.Instance> instances, String reason) {
        if (instances == null || instances.isEmpty()) {
            return;
        }
        final List<JinHookConfig.Instance> list = new ArrayList<>(instances);
        EXECUTOR.execute(() -> {
            int done = 0;
            List<String> failed = new ArrayList<>();
            for (JinHookConfig.Instance instance : list) {
                if (instance == null || instance.pkg == null || instance.pkg.isEmpty()) {
                    continue;
                }
                boolean ok;
                try {
                    ok = unfreezeNow(instance.pkg, instance.userId, reason);
                } catch (Throwable t) {
                    ok = false;
                }
                if (ok) {
                    done++;
                } else {
                    failed.add(instance.key());
                }
            }
            appendOps(reason, list.size(), done, failed);
        });
    }

    static void freeze(String pkg, String reason, int userId) {
        enqueueFreeze(pkg, reason, userId, true);
    }

    /** 不经过冻结保护判断的强制冻结：列表应用更新后重新压制按原状态补压，不能被充电/通知/前台保护跳过。 */
    static void freezeNoProtect(String pkg, String reason, int userId) {
        enqueueFreeze(pkg, reason, userId, false);
    }

    private static void enqueueFreeze(String pkg, String reason, int userId, boolean useProtect) {
        enqueueFreeze(pkg, reason, userId, useProtect, true);
    }

    private static void enqueueFreeze(String pkg, String reason, int userId,
                                      boolean useProtect, boolean cascadeCompanions) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        if (SELF_PKG.equals(pkg) || "android".equals(pkg)) {
            return;
        }
        final String key = userId == 0 ? pkg : pkg + "@" + userId;
        if (!IN_FLIGHT.add(key)) {
            return;
        }
        EXECUTOR.execute(() -> {
            if (useProtect) {
                ProtectGate.Prep prep = ProtectGate.prepare(reason);
                String protect = ProtectGate.skipReason(pkg, userId, prep);
                if (protect != null) {
                    IN_FLIGHT.remove(key);
                    appendOps(reason + "（保护跳过：" + protect + "）", 1, 0, null);
                    return;
                }
            }
            int status = 0;
            try {
                status = freezeOneStatus(pkg, userId);
            } catch (Throwable t) {
                status = 0;
            } finally {
                IN_FLIGHT.remove(key);
            }
            boolean ok = status != 0;
            if (status == 1) {
                appendStat(key, isRefreezeReason(reason) ? "refreeze" : "freeze", reason, "lsp");
            }
            appendOps(reason, 1, ok ? 1 : 0, ok ? null : Collections.singletonList(key));
            if (ok) {
                // 即时收敛多余桌面入口（换图标变体），不等 30 秒复核
                try {
                    LauncherCollapse.collapse(pkg, userId);
                } catch (Throwable ignored) {
                }
                if (cascadeCompanions) {
                    enqueueCompanions(key, reason, userId, useProtect);
                }
            }
        });
    }

    /** 主应用被冻结后，把关联副应用按同样方式一起冻结（一层）。 */
    private static void enqueueCompanions(String mainKey, String reason,
                                          int mainUserId, boolean useProtect) {
        for (String sub : JinHookConfig.subsOf(mainKey)) {
            JinHookConfig.Instance si = JinHookConfig.parseInstance(sub);
            if (si == null || si.key().equals(mainKey)) {
                continue;
            }
            if (!JinHookConfig.isListed(si.pkg, si.userId)) {
                continue;
            }
            enqueueFreeze(si.pkg, reason, si.userId, useProtect, false);
        }
    }

    /**
     * 强制转暂停：不管列表是否开启「保留桌面图标」，一律走暂停，避免图标被摘掉。
     * 用于「划掉后台立即暂停」，暂停后补一刀 force-stop。
     */
    static void freezeSuspended(String pkg, String reason, int userId) {
        freezeSuspended(pkg, reason, userId, true);
    }

    private static void freezeSuspended(String pkg, String reason, int userId,
                                        boolean cascadeCompanions) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        if (SELF_PKG.equals(pkg) || "android".equals(pkg)) {
            return;
        }
        final String key = userId == 0 ? pkg : pkg + "@" + userId;
        if (!IN_FLIGHT.add(key)) {
            return;
        }
        EXECUTOR.execute(() -> {
            // 压制保护：充电中 / 有通知 / 正在前台 / 窗口可见 / 正在使用等时跳过本次冻结（划卡仅豁免前台）
            ProtectGate.Prep prep = ProtectGate.prepare(reason);
            String protect = ProtectGate.skipReason(pkg, userId, prep);
            if (protect != null) {
                IN_FLIGHT.remove(key);
                appendOps(reason + "（保护跳过：" + protect + "）", 1, 0, null);
                return;
            }
            boolean ok;
            boolean wasFrozen = false;
            try {
                wasFrozen = isHiddenNow(pkg, userId) || isFrozenNow(pkg, userId);
                if (JinHookConfig.hiddenIntent(pkg, userId)) {
                    ok = setHidden(pkg, userId, true);
                    forceStop(pkg, userId);
                } else if (isHiddenNow(pkg, userId) || isFrozenNow(pkg, userId)) {
                    ok = true;
                } else {
                    String tomb = JinHookConfig.tombMode();
                    if (!tomb.isEmpty() && JinHookConfig.tombTarget(pkg, userId)) {
                        // 即停Lite：只停进程，不暂停、不 force-stop，下次打开秒恢复
                        ok = ProcessFreezer.freeze(pkg, userId, tomb);
                    } else {
                        ok = setSuspended(pkg, userId, true, SUSPEND_CALLER);
                        forceStop(pkg, userId);
                    }
                }
            } catch (Throwable t) {
                ok = false;
            } finally {
                IN_FLIGHT.remove(key);
            }
            appendOps(reason, 1, ok ? 1 : 0, ok ? null : Collections.singletonList(key));
            if (ok && !wasFrozen) {
                appendStat(key, isRefreezeReason(reason) ? "refreeze" : "freeze", reason, "lsp");
            }
            if (ok) {
                try {
                    LauncherCollapse.collapse(pkg, userId);
                } catch (Throwable ignored) {
                }
                if (cascadeCompanions) {
                    for (String sub : JinHookConfig.subsOf(key)) {
                        JinHookConfig.Instance si = JinHookConfig.parseInstance(sub);
                        if (si == null || si.key().equals(key)
                                || !JinHookConfig.isListed(si.pkg, si.userId)) {
                            continue;
                        }
                        freezeSuspended(si.pkg, reason, si.userId, false);
                    }
                }
            }
        });
    }

    /**
     * 冻结一条：勾了「保留桌面图标（转暂停）」就用 suspend，否则保持原来的 disable-user。
     * 划卡/锁屏和列表必须同一种冻结方式，否则桌面图标会被停用摘掉。
     */
    private static boolean freezeOne(String pkg, int userId) {
        return freezeOneStatus(pkg, userId) != 0;
    }

    /**
     * 冻结一条并返回状态：0 = 失败，1 = 本次新冻住，2 = 之前已隐藏/已冻结（保持原状态）。
     * 划卡/锁屏和列表必须同一种冻结方式，否则桌面图标会被停用摘掉。
     */
    private static int freezeOneStatus(String pkg, int userId) {
        // 用户标记隐藏的应用：划卡/锁屏也走隐藏，不再冻结（隐藏与冻结相互独立）
        if (JinHookConfig.hiddenIntent(pkg, userId)) {
            if (isHiddenNow(pkg, userId) || isFrozenNow(pkg, userId)) {
                return 2;
            }
            boolean ok = setHidden(pkg, userId, true);
            forceStop(pkg, userId);
            return ok ? 1 : 0;
        }
        // 已隐藏的应用保持隐藏，不改成停用/暂停
        if (isHiddenNow(pkg, userId)) {
            return 2;
        }
        // 已经冻结（停用或暂停）的应用保持原状态，不重复处理
        if (isFrozenNow(pkg, userId)) {
            return 2;
        }
        // 即停Lite：未冻结且命中即停名单/分组的应用按所选方式做进程级冻结；
        // 白名单（不执行即停）与未勾选分组的应用继续走原来的强冻结通道
        String tomb = JinHookConfig.tombMode();
        if (!tomb.isEmpty() && JinHookConfig.tombTarget(pkg, userId)) {
            if (ProcessFreezer.freeze(pkg, userId, tomb)) {
                return 1;
            }
            // ColorOS 划卡/后台切换会先 o-stop 杀进程，兜底再冻时已经 no_pid；
            // 进程已经停止时不再记成冻结失败，也不写入即停状态。
            return ProcessFreezer.hasProcess(pkg, userId) ? 0 : 2;
        }
        // 冻结方式跟随每应用偏好：暂停的走 suspend，冻结的走 disable-user，没设置过跟随全局
        if (!JinHookConfig.freezeStylePause(pkg, userId)) {
            return setDisabledUser(pkg, userId) ? 1 : 0;
        }
        boolean ok = setSuspended(pkg, userId, true, SUSPEND_CALLER);
        // suspend 不会结束已有进程，补一次 force-stop 让冻结立即生效
        forceStop(pkg, userId);
        return ok ? 1 : 0;
    }

    /** IPackageManager.setApplicationHiddenSettingAsUser(pkg, hidden, userId)。 */
    private static boolean setHidden(String pkg, int userId, boolean hidden) {
        Object manager = packageManager();
        if (manager == null) {
            return false;
        }
        try {
            Method method = manager.getClass().getMethod(
                    "setApplicationHiddenSettingAsUser", String.class, boolean.class, int.class);
            Object result = method.invoke(manager, pkg, hidden, userId);
            return !Boolean.FALSE.equals(result);
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "setHidden(" + pkg + ") 失败: " + t);
            return false;
        }
    }

    /** ApplicationInfo.PRIVATE_FLAG_HIDDEN：系统隐藏位。 */
    private static final int PRIVATE_FLAG_HIDDEN = 1;

    /** 读系统真值：该实例当前是否处于「系统隐藏」状态（privateFlags & 1）。 */
    private static boolean isHiddenNow(String pkg, int userId) {
        ApplicationInfo info = appInfo(pkg, userId);
        return info != null && (readInt(info, "privateFlags") & PRIVATE_FLAG_HIDDEN) != 0;
    }

    /** privateFlags 是隐藏字段，编译期不能直读，用反射取。 */
    private static int readInt(Object target, String name) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(target);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 是否已经被「强冻结」（隐藏 / 停用 / 暂停）：即停Lite 只处理没被强冻结的应用。 */
    static boolean stronglyFrozen(String pkg, int userId) {
        return isHiddenNow(pkg, userId) || isFrozenNow(pkg, userId);
    }

    /** 读系统真值：该实例当前是否处于暂停（suspend）态。 */
    static boolean isSuspendedNow(String pkg, int userId) {
        ApplicationInfo info = appInfo(pkg, userId);
        return info != null && (info.flags & ApplicationInfo.FLAG_SUSPENDED) != 0;
    }

    /** 读系统真值：该实例当前是否已经冻结（停用或暂停）。 */
    private static boolean isFrozenNow(String pkg, int userId) {
        ApplicationInfo info = appInfo(pkg, userId);
        if (info != null && (info.flags & ApplicationInfo.FLAG_SUSPENDED) != 0) {
            return true;
        }
        Object manager = packageManager();
        if (manager == null) {
            return false;
        }
        try {
            Method method = manager.getClass()
                    .getMethod("getApplicationEnabledSetting", String.class, int.class);
            int state = (Integer) method.invoke(manager, pkg, userId);
            return state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    && state != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 查 ApplicationInfo：必须带 MATCH_UNINSTALLED_PACKAGES，否则被隐藏的应用查不到。 */
    private static ApplicationInfo appInfo(String pkg, int userId) {
        Object manager = packageManager();
        if (manager == null) {
            return null;
        }
        try {
            Method method = manager.getClass().getMethod("getApplicationInfo",
                    String.class, long.class, int.class);
            return (ApplicationInfo) method.invoke(
                    manager, pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES, userId);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * DoL 桌面启动路径专用：一进来先把 disable-user 切成 ENABLED。
     *
     * HyperOS 点图标会并发预启动进程；如果等隐藏/暂停清理都做完再启用，预启动进程可能
     * 已经在禁用态下创建完毕（ContentProvider 列表为空，酷安会缺 WorkManager 初始化）。
     * 先把包状态改回启用，再让后续预启动/系统进程按正常状态安装 ContentProvider。
     */
    static void enableForLaunch(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty() || SELF_PKG.equals(pkg) || "android".equals(pkg)) {
            return;
        }
        try {
            // 调用方已确认当前是停用态，直接写 ENABLED，少一次 binder 往返，
            // 尽量抢在 HyperOS 预启动进程创建前生效。
            setState(pkg, userId, PackageManager.COMPONENT_ENABLED_STATE_ENABLED);
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "DoL 提前启用失败 " + pkg + ": " + t);
        }
    }

    /** 暂停不会杀进程，冻结后补一刀（IActivityManager.forceStopPackage）。 */
    private static void forceStop(String pkg, int userId) {
        try {
            Object am = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (am != null) {
                am.getClass().getMethod("forceStopPackage", String.class, int.class)
                        .invoke(am, pkg, userId);
            }
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "forceStop(" + pkg + ") 失败: " + t);
        }
    }

    private static boolean isRefreezeReason(String reason) {
        String r = reason == null ? "" : reason.toLowerCase(Locale.US);
        return r.contains("refreeze") || r.contains("relay") || r.contains("shortcut");
    }

    /** 追加一条统计事件；滚动裁剪到约 160KB，失败不影响冻结主流程。 */
    private static void appendStat(String key, String action, String trigger, String channel) {
        if (key == null || key.isEmpty()) {
            return;
        }
        synchronized (STATS_LOCK) {
            try {
                File f = new File(STATS_PATH);
                if (f.length() > 256L * 1024L) {
                    byte[] buf = new byte[(int) Math.min(f.length(), 200L * 1024L)];
                    FileInputStream in = new FileInputStream(f);
                    int off = 0;
                    while (off < buf.length) {
                        int n = in.read(buf, off, buf.length - off);
                        if (n <= 0) {
                            break;
                        }
                        off += n;
                    }
                    in.close();
                    String text = new String(buf, 0, off, StandardCharsets.UTF_8);
                    int cut = text.indexOf('\n');
                    if (cut > 0) {
                        text = text.substring(cut + 1);
                    }
                    FileOutputStream rw = new FileOutputStream(f, false);
                    rw.write(text.getBytes(StandardCharsets.UTF_8));
                    rw.close();
                }
                StringBuilder sb = new StringBuilder();
                sb.append("{\"t\":").append(System.currentTimeMillis())
                        .append(",\"k\":\"").append(jsonEscape(key))
                        .append("\",\"a\":\"").append(jsonEscape(action == null ? "" : action))
                        .append("\",\"tr\":\"").append(jsonEscape(trigger == null ? "" : trigger))
                        .append("\",\"ch\":\"").append(jsonEscape(channel == null ? "" : channel))
                        .append("\"}\n");
                FileOutputStream out = new FileOutputStream(f, true);
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                out.close();
                try {
                    //noinspection ResultOfMethodCallIgnored
                    f.setReadable(true, false);
                } catch (Throwable ignored) {
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static String jsonEscape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", " ").replace("\r", " ");
    }

    /** 追加一行自动冻结流水（批量时是汇总行），超过 48KB 时丢掉前半段。 */
    private static void appendOps(String reason, int total, int done, List<String> failed) {
        synchronized (OPS_LOCK) {
            try {
                File f = new File(OPS_PATH);
                if (f.length() > 48 * 1024) {
                    byte[] all = new byte[(int) f.length()];
                    FileInputStream in = new FileInputStream(f);
                    int off = 0;
                    while (off < all.length) {
                        int n = in.read(all, off, all.length - off);
                        if (n <= 0) {
                            break;
                        }
                        off += n;
                    }
                    in.close();
                    String text = new String(all, 0, off, StandardCharsets.UTF_8);
                    int cut = text.indexOf('\n', text.length() / 2);
                    if (cut > 0) {
                        text = text.substring(cut + 1);
                    }
                    FileOutputStream rewrite = new FileOutputStream(f, false);
                    rewrite.write(text.getBytes(StandardCharsets.UTF_8));
                    rewrite.close();
                }
                StringBuilder line = new StringBuilder();
                line.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                        .format(new Date())).append(" | ").append(reason)
                        .append(" | 共 ").append(total).append("，成功 ").append(done);
                if (failed != null && !failed.isEmpty()) {
                    line.append("，失败: ").append(joinLimited(failed, 400));
                }
                line.append('\n');
                FileOutputStream out = new FileOutputStream(f, true);
                out.write(line.toString().getBytes(StandardCharsets.UTF_8));
                out.close();
                //noinspection ResultOfMethodCallIgnored
                f.setReadable(true, false);
            } catch (Throwable t) {
                android.util.Log.w("JinFreeze", "写自动冻结流水失败: " + t);
            }
        }
    }

    /** 拼失败包名，超长截断，避免单行过大。 */
    private static String joinLimited(List<String> list, int max) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() + s.length() + 1 > max) {
                sb.append("…");
                break;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    static Object packageManager() {
        Object local = ipm;
        if (local != null) {
            return local;
        }
        try {
            Class<?> appGlobals = Class.forName("android.app.AppGlobals");
            local = appGlobals.getMethod("getPackageManager").invoke(null);
            ipm = local;
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "获取 IPackageManager 失败", t);
        }
        return local;
    }

    /** 活体解冻（DoL）：同步把应用恢复成正常状态，供 startActivity Hook 在放行前调用。 */
    static boolean unfreezeNow(String pkg, int userId) {
        return unfreezeNow(pkg, userId, "thaw");
    }

    static boolean unfreezeNow(String pkg, int userId, String reason) {
        if (pkg == null || pkg.isEmpty() || SELF_PKG.equals(pkg) || "android".equals(pkg)) {
            return false;
        }
        boolean wasFrozen = false;
        try {
            wasFrozen = isHiddenNow(pkg, userId) || isFrozenNow(pkg, userId);
            // 即停Lite 冻结的进程先解冻（幂等：没冻过也能安全调用）
            ProcessFreezer.thaw(pkg, userId);
            // 状态恢复：不管是停用、暂停还是隐藏，点开前都恢复成可用状态
            // （隐藏的应用先取消隐藏，否则系统仍判定为不可见）
            if (isHiddenNow(pkg, userId)) {
                setHidden(pkg, userId, false);
            }
            // 只有被停用（disable-user）的应用才需要重新启用；suspended 应用本身就是 enabled，
            // setApplicationEnabledSetting 会触发系统 kill 进程，导致 resume 闪退/重载，故跳过。
            if (!isEnabledNow(pkg, userId)) {
                setState(pkg, userId, PackageManager.COMPONENT_ENABLED_STATE_ENABLED);
            }
            // 保留桌面图标（suspend 冻结）时还要把挂起状态解除，否则启动仍会被系统拦下。
            // 优先走 system_server 内部的 PackageManagerInternal，但它不会返回是否真的摘掉了暂停，
            // 旧实现只看「没抛异常」就放行，结果暂停记录还在，首次点桌面图标仍被系统拦下，
            // 后台任务晚点才撤掉，第二次点才好。这里按系统真值复核，没清掉就按候选 suspender
            // （shell / 凚 / root）逐个用 binder 再撤，直到 isPackageSuspendedForUser 为 false。
            unfreezeViaInternal(pkg, userId);
            Boolean still = isSuspendedExact(pkg, userId);
            if (still == null) {
                still = isSuspendedNow(pkg, userId);
            }
            if (still) {
                for (String caller : new String[]{"com.android.shell", SELF_PKG, "root"}) {
                    setSuspended(pkg, userId, false, caller);
                    Boolean left = isSuspendedExact(pkg, userId);
                    if (left == null) {
                        left = isSuspendedNow(pkg, userId);
                    }
                    if (!left) {
                        break;
                    }
                }
            }
            if (wasFrozen) {
                String key = userId == 0 ? pkg : pkg + "@" + userId;
                appendStat(key, "unfreeze", reason == null ? "thaw" : reason, "lsp");
            }
            return true;
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "DoL 解冻失败 " + pkg + ": " + t);
            return false;
        }
    }

    /** 直接向系统查暂停真值；方法不存在或调用失败返回 null。 */
    private static Boolean isSuspendedExact(String pkg, int userId) {
        Object manager = packageManager();
        if (manager == null) {
            return null;
        }
        try {
            Method m = manager.getClass().getMethod(
                    "isPackageSuspendedForUser", String.class, int.class);
            Object r = m.invoke(manager, pkg, userId);
            return r instanceof Boolean ? (Boolean) r : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 异步版 unfreezeNow：真正解暂停放后台线程执行，返回 Future 供调用方在放行前
     * 短超时等待收尾（ActivityStarter 主线程不等 PMS 重活，只等后台任务结束）。
     */
    static java.util.concurrent.Future<?> unfreezeNowAsync(String pkg, int userId) {
        return EXECUTOR.submit(() -> {
            unfreezeNow(pkg, userId);
            return null;
        });
    }

    /**
     * DoL 启用后 Request.resolveActivity 偶尔仍按旧缓存返回 null（真机实测支付宝
     * TransProcessPayActivity），直接向 IPackageManager 取一次 ActivityInfo 补到请求里。
     */
    static ActivityInfo resolveComponent(ComponentName cn, int userId) {
        Object manager = packageManager();
        if (manager == null || cn == null) {
            return null;
        }
        // 分身用户 enabled 状态刚切回 ENABLED 时，ActivityStarter 的解析缓存可能还没刷；
        // 带 MATCH_DISABLED_COMPONENTS 先拿到 ActivityInfo，再由 makeLaunchable 清掉禁用标记，
        // 避免第一次点击因 aInfo=null 直接失败、要点第二次。
        long longFlags = PackageManager.MATCH_DISABLED_COMPONENTS;
        int intFlags = PackageManager.MATCH_DISABLED_COMPONENTS;
        for (Method method : manager.getClass().getMethods()) {
            if (!"getActivityInfo".equals(method.getName())) {
                continue;
            }
            Class<?>[] types = method.getParameterTypes();
            if (types.length != 3 || types[0] != ComponentName.class) {
                continue;
            }
            Object flags;
            if (types[1] == long.class) {
                flags = Long.valueOf(longFlags);
            } else if (types[1] == int.class) {
                flags = Integer.valueOf(intFlags);
            } else {
                continue;
            }
            try {
                Object result = method.invoke(manager, cn, flags, userId);
                if (result instanceof ActivityInfo) {
                    return (ActivityInfo) result;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * 解析隐式 / 只带 package 的 Intent（例如淘宝 scheme 拉起、流体云跳转）。
     * 冻结包处于 disabled 状态，普通解析会被过滤掉，这里带 MATCH_DISABLED_COMPONENTS 去找目标 Activity。
     */
    static ActivityInfo resolveIntent(Intent intent, int userId) {
        if (intent == null) {
            return null;
        }
        long longFlags = PackageManager.MATCH_DISABLED_COMPONENTS;
        int intFlags = PackageManager.MATCH_DISABLED_COMPONENTS;
        Object pmi = packageManagerInternal();
        if (pmi != null) {
            for (Method m : pmi.getClass().getMethods()) {
                if (!"resolveIntent".equals(m.getName())) {
                    continue;
                }
                Class<?>[] types = m.getParameterTypes();
                if (types.length != 4 || types[0] != Intent.class || types[1] != String.class
                        || types[3] != int.class) {
                    continue;
                }
                Object flags;
                if (types[2] == long.class) {
                    flags = Long.valueOf(longFlags);
                } else if (types[2] == int.class) {
                    flags = Integer.valueOf(intFlags);
                } else {
                    continue;
                }
                try {
                    ActivityInfo ai = activityInfoOf(m.invoke(pmi, intent, intent.getType(), flags, userId));
                    if (ai != null) {
                        return ai;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        Object manager = packageManager();
        if (manager != null) {
            for (Method m : manager.getClass().getMethods()) {
                if (!"resolveIntent".equals(m.getName())) {
                    continue;
                }
                Class<?>[] types = m.getParameterTypes();
                if (types.length != 4 || types[0] != Intent.class || types[1] != String.class
                        || types[3] != int.class) {
                    continue;
                }
                Object flags;
                if (types[2] == long.class) {
                    flags = Long.valueOf(longFlags);
                } else if (types[2] == int.class) {
                    flags = Integer.valueOf(intFlags);
                } else {
                    continue;
                }
                try {
                    ActivityInfo ai = activityInfoOf(m.invoke(manager, intent, intent.getType(), flags, userId));
                    if (ai != null) {
                        return ai;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static ActivityInfo activityInfoOf(Object resolved) {
        if (resolved == null) {
            return null;
        }
        if (resolved instanceof ActivityInfo) {
            return (ActivityInfo) resolved;
        }
        try {
            Method get = resolved.getClass().getMethod("getActivityInfo");
            Object v = get.invoke(resolved);
            if (v instanceof ActivityInfo) {
                return (ActivityInfo) v;
            }
        } catch (Throwable ignored) {
        }
        try {
            Field f = resolved.getClass().getField("activityInfo");
            Object v = f.get(resolved);
            if (v instanceof ActivityInfo) {
                return (ActivityInfo) v;
            }
        } catch (Throwable ignored) {
        }
        try {
            Field f = resolved.getClass().getDeclaredField("activityInfo");
            f.setAccessible(true);
            Object v = f.get(resolved);
            if (v instanceof ActivityInfo) {
                return (ActivityInfo) v;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** DoL 等待启用完成用：直读 IPackageManager 的组件启用状态。 */
    static boolean isEnabledNow(String pkg, int userId) {
        Object manager = packageManager();
        if (manager == null) {
            return false;
        }
        try {
            Method method = manager.getClass()
                    .getMethod("getApplicationEnabledSetting", String.class, int.class);
            int state = (Integer) method.invoke(manager, pkg, userId);
            return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * system_server 内部通道：LocalServices 拿到 PackageManagerInternal 直接调 setPackagesSuspended，
     * 不经过 binder 的调用方校验，也就不受「只能由 suspendingPackage 撤销」的限制。
     * 只在 system_server 进程里可用，拿不到就返回 false 让调用方走 binder。
     */
    /**
     * 拿 system_server 里的 PackageManagerInternal。不同 ROM 类名不同：
     * AOSP 为 android.content.pm.PackageManagerInternal，HyperOS / MIUI 可能挪到
     * com.android.server.pm.PackageManagerInternal；都不在时直接遍历 LocalServices
     * 注册表按类名 / 按 setPackagesSuspended 方法反查，避免硬编码类名让整条通道失效。
     * DoLHook.homePackage() 也复用这里。
     */
    static Object packageManagerInternal() {
        try {
            Class<?> localServices = Class.forName("com.android.server.LocalServices");
            Method getService = localServices.getMethod("getService", Class.class);
            for (String name : new String[]{
                    "android.content.pm.PackageManagerInternal",
                    "com.android.server.pm.PackageManagerInternal"}) {
                try {
                    Class<?> c = Class.forName(name);
                    Object s = getService.invoke(null, c);
                    if (s != null) {
                        return s;
                    }
                } catch (Throwable ignored) {
                }
            }
            // 遍历 LocalServices 已注册服务表（字段名随版本变化，多个候选）
            Object table = null;
            for (String field : new String[]{"sLocalServiceObjects", "mServices", "sServices"}) {
                try {
                    Field f = localServices.getDeclaredField(field);
                    f.setAccessible(true);
                    Object v = f.get(null);
                    if (v instanceof java.util.Map) {
                        table = v;
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (table instanceof java.util.Map) {
                java.util.Map<?, ?> map = (java.util.Map<?, ?>) table;
                // 先按类名匹配
                for (java.util.Map.Entry<?, ?> e : map.entrySet()) {
                    Object k = e.getKey();
                    if (k instanceof Class
                            && ((Class<?>) k).getName().endsWith("PackageManagerInternal")
                            && e.getValue() != null) {
                        return e.getValue();
                    }
                }
                // 再按方法名反查（实现类名可能被改写）
                for (Object v : map.values()) {
                    if (v != null && hasSetPackagesSuspended(v.getClass())) {
                        return v;
                    }
                }
            }
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "PackageManagerInternal 查找失败: " + t);
        }
        return null;
    }

    private static boolean hasSetPackagesSuspended(Class<?> c) {
        for (Method m : c.getMethods()) {
            if (m.getName().startsWith("setPackagesSuspended") && m.getParameterCount() >= 4) {
                return true;
            }
        }
        return false;
    }

    private static boolean unfreezeViaInternal(String pkg, int userId) {
        try {
            Object service = packageManagerInternal();
            if (service == null) {
                return false;
            }
            Method target = null;
            for (Method m : service.getClass().getMethods()) {
                if (m.getName().startsWith("setPackagesSuspended")
                        && m.getParameterTypes().length >= 4) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                android.util.Log.w("JinSwipeFreeze", "PackageManagerInternal 没有 setPackagesSuspended");
                return false;
            }
            Class<?>[] types = target.getParameterTypes();
            int lastInt = -1;
            for (int i = 0; i < types.length; i++) {
                if (types[i] == int.class) {
                    lastInt = i;
                }
            }
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                Class<?> type = types[i];
                if (type == String[].class) {
                    args[i] = new String[]{pkg};
                } else if (type == boolean.class) {
                    args[i] = false;
                } else if (type == int.class) {
                    args[i] = i == lastInt ? userId : 0;
                } else if (type == String.class) {
                    args[i] = CALLER;
                } else {
                    args[i] = null;
                }
            }
            target.setAccessible(true);
            target.invoke(service, args);
            return true;
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "PackageManagerInternal 解暂停失败: " + t);
            return false;
        }
    }

    /** 反射构造系统暂停弹窗：标题 / 正文 / 左下「打开应用」+ 撤销暂停并启动。 */
    private static Object buildDialogInfo() {
        try {
            Class<?> infoCls = Class.forName(SUSPEND_DIALOG_INFO);
            Class<?> builderCls = Class.forName(SUSPEND_DIALOG_INFO + "$Builder");
            Object builder = builderCls.getConstructor().newInstance();
            builderCls.getMethod("setTitle", String.class).invoke(builder, SUSPEND_TITLE);
            builderCls.getMethod("setMessage", String.class).invoke(builder, SUSPEND_MESSAGE);
            builderCls.getMethod("setNeutralButtonText", String.class).invoke(builder, SUSPEND_BUTTON);
            int action = infoCls.getField("BUTTON_ACTION_UNSUSPEND").getInt(null);
            builderCls.getMethod("setNeutralButtonAction", int.class).invoke(builder, action);
            return builderCls.getMethod("build").invoke(builder);
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "SuspendDialogInfo 构造失败: " + t);
            return null;
        }
    }

    /** 解除/设置 suspend 冻结；签名随版本变化，按参数类型填充，失败只记日志。 */
    /** 暴露给 LauncherCollapse：死图标清理翻转复用同一条 suspend 通道。 */
    static boolean setSuspended(String pkg, int userId, boolean suspended, String caller) {
        return setSuspended(pkg, userId, suspended, caller, true);
    }

    private static boolean setSuspended(String pkg, int userId, boolean suspended, String caller,
                                        boolean withDialog) {
        Object manager = packageManager();
        if (manager == null) {
            return false;
        }
        // 优先带 SuspendDialogInfo 的 AsUser 版本；没有才退回旧的 setPackagesSuspended
        if (invokeSetSuspended(manager, "setPackagesSuspendedAsUser", pkg, userId, suspended, caller, withDialog)) {
            return true;
        }
        return invokeSetSuspended(manager, "setPackagesSuspended", pkg, userId, suspended, caller, withDialog);
    }

    private static boolean invokeSetSuspended(Object manager, String methodName, String pkg,
                                              int userId, boolean suspended, String caller, boolean withDialog) {
        for (Method candidate : manager.getClass().getMethods()) {
            if (!methodName.equals(candidate.getName())) {
                continue;
            }
            Class<?>[] types = candidate.getParameterTypes();
            if (types.length < 5 || types[0] != String[].class || types[1] != boolean.class) {
                continue;
            }
            int userIndex = -1;
            for (int i = types.length - 1; i >= 2; i--) {
                if (types[i] == int.class) {
                    userIndex = i;
                    break;
                }
            }
            if (userIndex < 0) {
                continue;
            }
            Object[] args = new Object[types.length];
            for (int i = 2; i < types.length; i++) {
                Class<?> type = types[i];
                if (type == int.class) {
                    // 9 参：i==5 是 flags，其余 int 是 suspendingUserId / targetUserId
                    args[i] = types.length >= 9 && i == 5 ? 0 : userId;
                } else if (type == String.class) {
                    args[i] = caller;
                } else if (SUSPEND_DIALOG_INFO.equals(type.getName())) {
                    // 暂停时要带弹窗信息，系统弹窗才有左下角「打开应用」
                    args[i] = (suspended && withDialog) ? buildDialogInfo() : null;
                } else {
                    args[i] = null;
                }
            }
            args[0] = new String[]{pkg};
            args[1] = suspended;
            args[userIndex] = userId;
            try {
                candidate.setAccessible(true);
                candidate.invoke(manager, args);
                return true;
            } catch (Throwable t) {
                android.util.Log.w("JinSwipeFreeze", methodName + "(" + pkg + ", "
                        + caller + ") 失败: " + t);
            }
        }
        return false;
    }

    private static boolean setDisabledUser(String pkg, int userId) {
        return setState(pkg, userId, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER);
    }

    private static boolean setState(String pkg, int userId, int state) {
        Object manager = packageManager();
        if (manager == null) {
            return false;
        }
        Method method = null;
        for (Method candidate : manager.getClass().getMethods()) {
            if ("setApplicationEnabledSetting".equals(candidate.getName())
                    && candidate.getParameterCount() >= 5
                    && candidate.getParameterCount() <= 6) {
                method = candidate;
                break;
            }
        }
        if (method == null) {
            android.util.Log.w("JinSwipeFreeze", "找不到 setApplicationEnabledSetting");
            return false;
        }
        // 启用时带 DONT_KILL_APP：disable → enable 会触发 PMS 的包变更 kill
        // （logcat：`Killing <pid> (adj 0): change <pkg>`），这次 kill 是异步的，
        // 常在新进程刚被拉起后到达，把刚启动的进程一起杀掉，
        // 表现就是「桌面点冻结图标第一次没反应、第二次才起来」。
        // 冻结（disable）时仍照常杀进程，不能带这个标志。
        int flags = state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                ? PackageManager.DONT_KILL_APP : 0;
        Object[] raw = {
                pkg,
                state,
                flags,
                userId,
                CALLER,
                0,
        };
        Class<?>[] types = method.getParameterTypes();
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            Object value = i < raw.length ? raw[i] : 0;
            Class<?> type = types[i];
            if (type == long.class && value instanceof Number) {
                args[i] = ((Number) value).longValue();
            } else if (type == int.class && value instanceof Number) {
                args[i] = ((Number) value).intValue();
            } else {
                args[i] = value;
            }
        }
        try {
            method.setAccessible(true);
            method.invoke(manager, args);
            return true;
        } catch (Throwable t) {
            Throwable cause = t instanceof InvocationTargetException
                    ? ((InvocationTargetException) t).getTargetException() : t;
            android.util.Log.w("JinSwipeFreeze", "setApplicationEnabledSetting(" + pkg + ") 失败: "
                    + cause.getClass().getName() + ": " + cause.getMessage());
            return false;
        }
    }
}
