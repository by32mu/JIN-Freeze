package com.jin.freeze.xposed.hook;

import com.jin.freeze.core.OplusCompat;
import com.jin.freeze.xposed.runtime.HookDiag;
import com.jin.freeze.xposed.runtime.JinHookConfig;
import com.jin.freeze.xposed.runtime.HookKit;

import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.ShortcutInfo;
import android.os.UserHandle;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 在桌面显示：冻结中的列表应用是否出现在桌面。
 *
 * 手法与冻结管家同款：hook system_server 的 LauncherAppsService，把「凚名单内 + 已暂停
 * （suspend）」的包从桌面查询结果里滤掉。不动任何包状态，关掉开关桌面立刻恢复显示。
 *
 * - 开关写在 /data/system/jin_freeze_list.json 的 launcher_show（默认 true = 显示）；
 * - 名单口径与划卡冻结一致（快照 packages，白名单已剔除）；
 * - 只处理「已暂停」的应用：pm disable / pm hide 的应用桌面本来就查不到，无需过滤；
 * - isPackageSuspended 走本进程 binder 自调用，结果缓存 2 秒，桌面滚动时不会逐包慢查；
 * - 查询失败一律放行（显示图标），绝不让桌面空掉；
 * - 开关翻转后反射 notifyPackagesChanged 让桌面即时刷新，不用重启桌面。
 */
public final class LauncherHideHook {

    private static final String IMPL = "com.android.server.pm.LauncherAppsService$LauncherAppsImpl";
    /** 响应慢一点没关系：2 秒内同一包不再重复查 suspension。 */
    private static final long STATE_CACHE_MS = 2000L;

    private static volatile boolean installed;

    /** 第一次 hook 回调拿到的 LauncherAppsServiceImpl 实例，开关翻转后用它刷新桌面。 */
    private static volatile Object implInstance;

    /** suspension 查询缓存：pkg@uid -> (是否暂停, 时间)。 */
    private static final Map<String, Object[]> STATE = new HashMap<>();

    /** 正在查某包默认启动 Activity：期间放行内层 PMS 查询，避免 QueryShield 递归去重。 */
    private static final ThreadLocal<Boolean> PICKING_DEFAULT = new ThreadLocal<>();

    /** 开关/分组过滤状态探测：上次看到的签名，变了就刷新桌面。 */
    private static volatile String lastShowSig = "0";

    private LauncherHideHook() {
    }

    public static synchronized void install(ClassLoader classLoader, HookKit kit) {
        if (installed) {
            return;
        }
        installed = true;
        Class<?> clazz = findClass(IMPL, classLoader);
        if (clazz == null) {
            kit.log("找不到 " + IMPL + "，在桌面显示不生效");
            return;
        }
        int count = 0;
        for (Method method : clazz.getDeclaredMethods()) {
            String name = method.getName();
            // 列表查询：after 过滤；单个解析：命中直接返回 null
            boolean listQuery = "getLauncherActivities".equals(name)
                    || "getShortcutInfo".equals(name)
                    || "resolveActivities".equals(name);
            boolean singleResolve = "resolveActivity".equals(name)
                    || "resolveActivityInfo".equals(name);
            if (!listQuery && !singleResolve) {
                continue;
            }
            try {
                if (singleResolve) {
                    hookResolve(kit, method);
                } else {
                    hookListQuery(kit, method);
                }
                count++;
            } catch (Throwable t) {
                kit.log("hook " + name + " 失败: " + t);
            }
        }
        // ColorOS 桌面工作区加载（OplusLauncherAppsCompat）会直接问
        // LauncherApps.isPackageEnabled / isActivityEnabled / getApplicationInfo；
        // disable-user 冻结时这三条都回 false/null，桌面据此把图标当失效条目删掉。
        // 只在 Oplus 机型补这三条，其它 ROM 保持原逻辑。
        int oplusCount = 0;
        if (OplusCompat.isOplus()) {
            oplusCount = installOplusWorkaroundHooks(clazz, kit);
        }
        // Kit.log 只保留最后一条：合并成一行，jin_hook_status 里两项数量都看得到
        kit.log("LauncherApps 候选 Hook: " + count
                + (oplusCount > 0 ? "，ColorOS 桌面可见性 Hook: " + oplusCount : ""));
        if (count > 0) {
            startToggleWatcher(kit);
        }
    }

    /**
     * Oplus/ColorOS 专用：只对桌面调用方、凚名单内且当前确实被停用的包，
     * 把 LauncherApps 的包/组件可用性和 ApplicationInfo 伪装成可用。
     * 系统实际禁用状态不动；launcher_show 关或解冻后立刻恢复真实返回值。
     */
    private static int installOplusWorkaroundHooks(Class<?> clazz, HookKit kit) {
        int oplusCount = 0;
        for (Method method : clazz.getDeclaredMethods()) {
            String name = method.getName();
            Class<?>[] p = method.getParameterTypes();
            try {
                if ("isPackageEnabled".equals(name)
                        && method.getReturnType() == boolean.class
                        && p.length == 3
                        && p[0] == String.class && p[1] == String.class
                        && p[2] == UserHandle.class) {
                    kit.hook(method, (thisObj, args, proceed) -> {
                        Object result = proceed.run();
                        try {
                            if (thisObj != null) {
                                implInstance = thisObj;
                            }
                            if (Boolean.FALSE.equals(result)
                                    && shouldFakeLauncherEnabled((String) args[0],
                                            (String) args[1], (UserHandle) args[2])) {
                                String pkg = (String) args[1];
                                HookDiag.hit("launcher_oplus", pkg,
                                        "isPackageEnabled caller=" + args[0]);
                                return Boolean.TRUE;
                            }
                        } catch (Throwable t) {
                            kit.log("Oplus launcher enabled error: " + t);
                            HookDiag.fail("launcher_oplus", String.valueOf(args[1]),
                                    "isPackageEnabled err=" + t);
                        }
                        return result;
                    });
                    oplusCount++;
                } else if ("isActivityEnabled".equals(name)
                        && method.getReturnType() == boolean.class
                        && p.length == 3
                        && p[0] == String.class && p[1] == ComponentName.class
                        && p[2] == UserHandle.class) {
                    kit.hook(method, (thisObj, args, proceed) -> {
                        Object result = proceed.run();
                        try {
                            if (thisObj != null) {
                                implInstance = thisObj;
                            }
                            ComponentName cn = (ComponentName) args[1];
                            if (Boolean.FALSE.equals(result) && cn != null
                                    && shouldFakeLauncherEnabled((String) args[0],
                                            cn.getPackageName(), (UserHandle) args[2])) {
                                HookDiag.hit("launcher_oplus", cn.getPackageName(),
                                        "isActivityEnabled caller=" + args[0]);
                                return Boolean.TRUE;
                            }
                        } catch (Throwable t) {
                            kit.log("Oplus launcher activity enabled error: " + t);
                            HookDiag.fail("launcher_oplus", String.valueOf(args[1]),
                                    "isActivityEnabled err=" + t);
                        }
                        return result;
                    });
                    oplusCount++;
                } else if ("getApplicationInfo".equals(name)
                        && ApplicationInfo.class.isAssignableFrom(method.getReturnType())
                        && p.length == 4
                        && p[0] == String.class && p[1] == String.class
                        && p[2] == int.class && p[3] == UserHandle.class) {
                    final int flagsIndex = 2;
                    kit.hook(method, (thisObj, args, proceed) -> {
                        Object result = proceed.run();
                        try {
                            if (thisObj != null) {
                                implInstance = thisObj;
                            }
                            String pkg = (String) args[1];
                            int flags = (Integer) args[flagsIndex];
                            UserHandle user = (UserHandle) args[3];
                            if (!shouldFakeLauncherEnabled((String) args[0], pkg, user)) {
                                return result;
                            }
                            ApplicationInfo info = (ApplicationInfo) result;
                            if (info == null) {
                                info = fetchDisabledApplicationInfo(pkg, flags,
                                        userIdOf(user));
                            }
                            if (info == null) {
                                HookDiag.fail("launcher_oplus", pkg,
                                        "getApplicationInfo null flags=" + flags);
                                return result;
                            }
                            if (info.enabled) {
                                return info;
                            }
                            ApplicationInfo copy = new ApplicationInfo(info);
                            copy.enabled = true;
                            try {
                                java.lang.reflect.Field f =
                                        ApplicationInfo.class.getField("enabledSetting");
                                f.setInt(copy, 0);
                            } catch (Throwable ignored) {
                            }
                            HookDiag.hit("launcher_oplus", pkg,
                                    "getApplicationInfo flags=" + flags);
                            return copy;
                        } catch (Throwable t) {
                            kit.log("Oplus launcher app info error: " + t);
                            HookDiag.fail("launcher_oplus", String.valueOf(args[1]),
                                    "getApplicationInfo err=" + t);
                            return result;
                        }
                    });
                    oplusCount++;
                }
            } catch (Throwable t) {
                kit.log("Oplus launcher hook " + name + " 失败: " + t);
            }
        }
        return oplusCount;
    }

    /** ColorOS 桌面包名：OPPO/一加/realme 的桌面包都是 com.android.launcher。 */
    private static boolean isOplusLauncherCaller(String callingPackage) {
        return "com.android.launcher".equals(callingPackage)
                || "com.oppo.launcher".equals(callingPackage)
                || "com.coloros.launcher".equals(callingPackage)
                || "com.oplus.launcher".equals(callingPackage)
                || "com.realme.launcher".equals(callingPackage);
    }

    /** 桌面调用方 + 始终显示开关开 + 凚名单内 + 当前确实被停用。 */
    private static boolean shouldFakeLauncherEnabled(String callingPackage,
                                                     String pkg, UserHandle user) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        if (!isOplusLauncherCaller(callingPackage)) {
            return false;
        }
        int userId = userIdOf(user);
        if (!JinHookConfig.launcherShowFor(pkg, userId)) {
            return false;
        }
        if (!isManaged(pkg, userId)) {
            return false;
        }
        return isDisabledForUser(pkg, userId);
    }

    /** UserHandle 的 userId：SDK 桩里没有公开 getUserIdentifier，走反射兼容各版本。 */
    private static int userIdOf(UserHandle user) {
        if (user != null) {
            try {
                Object r = UserHandle.class.getMethod("getIdentifier").invoke(user);
                if (r instanceof Integer) {
                    return (Integer) r;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            Object r = UserHandle.class.getMethod("myUserId").invoke(null);
            return r instanceof Integer ? (Integer) r : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 当前用户下包是否真被停用：2=DISABLED, 3=DISABLED_USER, 4=DISABLED_UNTIL_USED。 */
    private static boolean isDisabledForUser(String pkg, int userId) {
        try {
            Object ipm = Class.forName("android.app.ActivityThread")
                    .getMethod("getPackageManager").invoke(null);
            if (ipm == null) {
                return false;
            }
            Object r = ipm.getClass()
                    .getMethod("getApplicationEnabledSetting", String.class, int.class)
                    .invoke(ipm, pkg, userId);
            if (!(r instanceof Integer)) {
                return false;
            }
            int state = (Integer) r;
            return state == 2 || state == 3 || state == 4;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 停用包直接查 ApplicationInfo 可能被过滤：补 MATCH_DISABLED_COMPONENTS 再取一次。 */
    private static ApplicationInfo fetchDisabledApplicationInfo(String pkg, int flags,
                                                                 int userId) {
        try {
            Object ipm = Class.forName("android.app.ActivityThread")
                    .getMethod("getPackageManager").invoke(null);
            if (ipm == null) {
                return null;
            }
            for (Method m : ipm.getClass().getMethods()) {
                if (!"getApplicationInfo".equals(m.getName())) {
                    continue;
                }
                Class<?>[] ps = m.getParameterTypes();
                if (ps.length != 3 || ps[0] != String.class || ps[2] != int.class) {
                    continue;
                }
                try {
                    Object r;
                    if (ps[1] == long.class) {
                        r = m.invoke(ipm, pkg, (long) (flags | 0x200), userId);
                    } else if (ps[1] == int.class) {
                        r = m.invoke(ipm, pkg, flags | 0x200, userId);
                    } else {
                        continue;
                    }
                    if (r instanceof ApplicationInfo) {
                        return (ApplicationInfo) r;
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 列表查询统一 after-hook：从返回的 ParceledListSlice 里剔掉该藏的条目。 */
    private static void hookListQuery(HookKit kit, Method method) {
        kit.hook(method, (thisObj, args, proceed) -> {
            Object result = proceed.run();
            try {
                if (thisObj != null) {
                    implInstance = thisObj;
                }
                int removed = filterSlice(result, args);
                if (removed > 0) {
                    HookDiag.hit("launcher_filter", null, "列表移除 " + removed + " 项");
                }
            } catch (Throwable t) {
                // 过滤出错绝不影响桌面：维持原结果
                kit.log("launcher filter error: " + t);
                HookDiag.fail("launcher_filter", null, "filter err=" + t);
            }
            return result;
        });
    }

    /** 单包解析统一处理：该藏的返回 null（桌面当成没有这个入口）。 */
    private static void hookResolve(HookKit kit, Method method) {
        kit.hook(method, (thisObj, args, proceed) -> {
            Object result = proceed.run();
            try {
                if (result != null && shouldHide(itemPkg(result), argsUserId(args))) {
                    if (implInstance == null && thisObj != null) {
                        implInstance = thisObj;
                    }
                    HookDiag.hit("launcher_filter", itemPkg(result), "单入口隐藏");
                    return null;
                }
            } catch (Throwable t) {
                kit.log("launcher resolve filter error: " + t);
                HookDiag.fail("launcher_filter", null, "resolve err=" + t);
            }
            return result;
        });
    }

    /**
     * 过滤一个 ParceledListSlice：
     * - 显示开关关：凚名单内已暂停的包整包剔除；
     * - 显示开关开：冻结应用照常显示，但同一包出现多个桌面入口时（如今日头条声明了
     *   5 个 LAUNCHER Activity，凚/管家把启用态伪装出来后桌面会一次全画出来），
     *   只保留默认启动 Activity 一个图标——先查 MAIN+INFO、再退 MAIN+LAUNCHER，
     *   都查不到就保留第一个条目（冻结管家 QueryPatch 同款口径）。
     * getList() 返回内部 List 引用，直接改它即可。
     */
    private static int filterSlice(Object slice, Object[] args) throws Throwable {
        if (slice == null) {
            return 0;
        }
        Method getList = slice.getClass().getMethod("getList");
        List<?> items = (List<?>) getList.invoke(slice);
        if (items == null || items.isEmpty()) {
            return 0;
        }
        int before = items.size();
        filterManagedItems(items, argsUserId(args));
        return Math.max(0, before - items.size());
    }

    /**
     * 名单内应用的桌面条目过滤（LauncherApps 层与 PMS 查询层共用）：
     * - 显示开关关：凚名单内已暂停的包整包剔除；
     * - 显示开关开：冻结应用照常显示，但同一包出现多个桌面入口时（如今日头条声明了
     *   5 个 LAUNCHER Activity，凚/管家把启用态伪装出来后桌面会一次全画出来），
     *   只保留默认启动 Activity 一个图标——先查 MAIN+INFO、再退 MAIN+LAUNCHER，
     *   都查不到就保留第一个条目（冻结管家 QueryPatch 同款口径）。
     * 传入的 List 必须可变（getList() 返回内部引用 / PMS 内部列表）。
     */
    public static void filterManagedItems(List<?> items, int userId) {
        // 查默认入口时的内层 PMS 查询必须保持原样，不能让去重递归影响结果
        if (isPickingDefault()) {
            return;
        }
        boolean show = JinHookConfig.launcherShowEnabled();
        // 收集名单内应用的条目下标：pkg -> [index…]
        // 口径（2026-12-07 修正）：名单内就去重，不要求已暂停——凚冻结模式走
        // disable-user，应用不是 suspended 态，按旧口径 PMS 层过滤会整体漏掉，
        // 桌面在凚冻结的 enable 瞬间（重扫带 MATCH_DISABLED）照样把停用变体补成死图标
        Map<String, List<Integer>> managed = new HashMap<>();
        for (int i = 0; i < items.size(); i++) {
            String pkg = itemPkg(items.get(i));
            if (pkg != null && isManaged(pkg, userId)) {
                List<Integer> idxs = managed.get(pkg);
                if (idxs == null) {
                    idxs = new java.util.ArrayList<>();
                    managed.put(pkg, idxs);
                }
                idxs.add(i);
            }
        }
        if (managed.isEmpty()) {
            return;
        }
        // 要删除的下标集合
        java.util.Set<Integer> remove = new java.util.TreeSet<>();
        for (Map.Entry<String, List<Integer>> e : managed.entrySet()) {
            List<Integer> idxs = e.getValue();
            // 整包剔除（在桌面隐藏）作用于已暂停或已停用的名单应用：
            // 按分组执行时只放行勾选分组命中的应用；未命中的即使走 disable-user 冻结也要隐藏
            if ((JinHookConfig.hiddenIntent(e.getKey(), userId)
                    || !show || !JinHookConfig.launcherShowFor(e.getKey(), userId))
                    && (isManagedFrozen(e.getKey(), userId)
                    || isDisabledForUser(e.getKey(), userId))) {
                remove.addAll(idxs);
                continue;
            }
            if (idxs.size() <= 1) {
                continue;
            }
            String def = defaultLauncherActivity(e.getKey(), userId);
            int keep = -1;
            if (def != null && !def.isEmpty()) {
                for (int idx : idxs) {
                    if (def.equals(itemActivity(items.get(idx)))) {
                        keep = idx;
                        break;
                    }
                }
            }
            if (keep < 0) {
                // 保底优先留可用入口，别留下清单里已禁用的换图标变体（否则系统按不可用过滤后会变空）
                for (int idx : idxs) {
                    if (isEntryUsable(items.get(idx))) {
                        keep = idx;
                        break;
                    }
                }
            }
            if (keep < 0) {
                keep = idxs.get(0);
            }
            for (int idx : idxs) {
                if (idx != keep) {
                    remove.add(idx);
                }
            }
        }
        if (remove.isEmpty()) {
            return;
        }
        // 倒序按位删除，避免移动下标
        java.util.List<Object> list = asMutableList(items);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (remove.contains(i)) {
                list.remove(i);
            }
        }
    }

    private static java.util.List<Object> asMutableList(List<?> items) {
        @SuppressWarnings("unchecked")
        java.util.List<Object> list = (java.util.List<Object>) items;
        return list;
    }

    /**
     * 该不该从桌面藏掉：开关关 + 在凚名单里 + 已暂停。
     * 名单匹配用实例键（pkg / pkg@uid），主用户纯包名即可命中。
     */
    private static boolean shouldHide(String pkg, int userId) {
        return (JinHookConfig.hiddenIntent(pkg, userId)
                || !JinHookConfig.launcherShowFor(pkg, userId))
                && (isManagedFrozen(pkg, userId)
                || (isManaged(pkg, userId) && isDisabledForUser(pkg, userId)));
    }

    /** 在凚名单里（不看冻结方式）：入口去重对这个交集无条件生效。 */
    public static boolean isManaged(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
        if (snap == null || snap.packages.isEmpty()) {
            return false;
        }
        String key = JinHookConfig.instanceKey(pkg, userId);
        return snap.packages.contains(key) || snap.packages.contains(pkg);
    }

    /** 在凚名单里 + 已暂停（suspend）：整包隐藏只处理这个交集。 */
    public static boolean isManagedFrozen(String pkg, int userId) {
        return isManaged(pkg, userId) && isSuspended(pkg, userId);
    }

    /** 条目对应的 Activity 类名：LauncherActivityInfo.getName / ResolveInfo.activityInfo.name。 */
    public static String itemActivity(Object item) {
        if (item == null) {
            return null;
        }
        try {
            if (item instanceof LauncherActivityInfo) {
                return ((LauncherActivityInfo) item).getName();
            }
            Object ai = null;
            try {
                ai = item.getClass().getField("activityInfo").get(item);
            } catch (Throwable ignored) {
            }
            if (ai == null) {
                try {
                    ai = item.getClass().getMethod("getActivityInfo").invoke(item);
                } catch (Throwable ignored) {
                }
            }
            if (ai == null) {
                return null;
            }
            Object name = ai.getClass().getField("name").get(ai);
            return name instanceof String ? (String) name : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 当前线程是否正在查默认启动入口（此时 QueryShield 不处理内层查询）。 */
    public static boolean isPickingDefault() {
        return Boolean.TRUE.equals(PICKING_DEFAULT.get());
    }

    /**
     * 条目是否是可实际启动的入口：组件启用、应用启用、非未导出。
     * LauncherActivityInfo 只由系统返回可用项，直接放行；字段读不到也不误杀。
     */
    public static boolean isEntryUsable(Object item) {
        if (item == null) {
            return false;
        }
        if (item instanceof LauncherActivityInfo) {
            return true;
        }
        try {
            Object ai = null;
            try {
                ai = item.getClass().getField("activityInfo").get(item);
            } catch (Throwable ignored) {
            }
            if (ai == null) {
                return true;
            }
            if (Boolean.FALSE.equals(readField(ai, "enabled"))) {
                return false;
            }
            if (Boolean.FALSE.equals(readField(ai, "exported"))) {
                return false;
            }
            Object app = readField(ai, "applicationInfo");
            if (app != null && Boolean.FALSE.equals(readField(app, "enabled"))) {
                return false;
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    private static Object readField(Object target, String name) {
        try {
            return target.getClass().getField(name).get(target);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 该包的默认启动 Activity 类名：先查 MAIN+INFO，再退 MAIN+LAUNCHER（冻结管家同款）。
     * system_server 内直接走 IPackageManager.queryIntentActivities(Intent,String,flags,int)；
     * Android 16 起 flags 是 long，同时兼容旧的 int 签名。
     * 只返回可用（启用且导出）的入口；查不到返回 null，调用方保底优先留可用条目。
     */
    public static String defaultLauncherActivity(String pkg, int userId) {
        if (PICKING_DEFAULT.get() != null) {
            return null;
        }
        PICKING_DEFAULT.set(Boolean.TRUE);
        try {
            Object ipm = Class.forName("android.app.ActivityThread")
                    .getMethod("getPackageManager").invoke(null);
            if (ipm == null) {
                return null;
            }
            for (String cat : new String[]{
                    "android.intent.category.INFO", "android.intent.category.LAUNCHER"}) {
                android.content.Intent intent = new android.content.Intent(
                        "android.intent.action.MAIN");
                intent.addCategory(cat);
                intent.setPackage(pkg);
                for (Method m : ipm.getClass().getMethods()) {
                    if (!"queryIntentActivities".equals(m.getName())) {
                        continue;
                    }
                    Class<?>[] ps = m.getParameterTypes();
                    if (ps.length != 4 || ps[0] != android.content.Intent.class
                            || ps[1] != String.class || ps[3] != int.class) {
                        continue;
                    }
                    boolean longFlags = ps[2] == long.class;
                    if (!longFlags && ps[2] != int.class) {
                        continue;
                    }
                    try {
                        Object r = longFlags
                                ? m.invoke(ipm, intent, null, 0L, userId)
                                : m.invoke(ipm, intent, null, 0, userId);
                        List<?> list = unwrapSlice(r);
                        if (list == null || list.isEmpty()) {
                            continue;
                        }
                        for (Object ri : list) {
                            String name = itemActivity(ri);
                            if (name != null && !name.isEmpty() && isEntryUsable(ri)) {
                                return name;
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            PICKING_DEFAULT.remove();
        }
        return null;
    }

    /** ParceledListSlice → 内部 List；本来就是 List 就原样返回。 */
    public static List<?> unwrapSlice(Object r) throws Throwable {
        if (r == null) {
            return null;
        }
        if (r instanceof List) {
            return (List<?>) r;
        }
        try {
            return (List<?>) r.getClass().getMethod("getList").invoke(r);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 从条目里取包名：LauncherActivityInfo / ShortcutInfo / ResolvedActivityInfo。 */
    public static String itemPkg(Object item) {
        if (item == null) {
            return null;
        }
        try {
            if (item instanceof LauncherActivityInfo) {
                return ((LauncherActivityInfo) item).getApplicationInfo().packageName;
            }
            if (item instanceof ShortcutInfo) {
                return ((ShortcutInfo) item).getPackage();
            }
            // ResolvedActivityInfo（隐藏类）：有 getPackageName 就用
            Method m = item.getClass().getMethod("getPackageName");
            return (String) m.invoke(item);
        } catch (NoSuchMethodException e) {
            try {
                // 兜底：ResolveInfo 的公共字段 activityInfo（无 getActivityInfo 方法）
                Object ai = item.getClass().getField("activityInfo").get(item);
                return ai == null ? null : (String) ai.getClass().getField("packageName").get(ai);
            } catch (Throwable ignored) {
                return null;
            }
        } catch (Throwable t) {
            return null;
        }
    }

    /** hook 方法参数里的 userId：这些查询的最后一个 int 都是 userId，没有就按 0。 */
    public static int argsUserId(Object[] args) {
        if (args == null) {
            return 0;
        }
        for (int i = args.length - 1; i >= 0; i--) {
            if (args[i] instanceof Integer) {
                return (Integer) args[i];
            }
        }
        return 0;
    }

    /** 是否已暂停（pm suspend）：本进程 binder 自调用，结果缓存 2 秒；查不到按未暂停放行。 */
    public static boolean isSuspended(String pkg, int userId) {
        String cacheKey = pkg + "@" + userId;
        long now = android.os.SystemClock.elapsedRealtime();
        synchronized (STATE) {
            Object[] hit = STATE.get(cacheKey);
            if (hit != null && now - (Long) hit[1] < STATE_CACHE_MS) {
                return (Boolean) hit[0];
            }
        }
        boolean suspended = false;
        try {
            Object ipm = Class.forName("android.app.ActivityThread")
                    .getMethod("getPackageManager").invoke(null);
            if (ipm != null) {
                Object r = ipm.getClass()
                        .getMethod("isPackageSuspended", String.class, int.class)
                        .invoke(ipm, pkg, userId);
                suspended = r instanceof Boolean && (Boolean) r;
            }
        } catch (Throwable ignored) {
            // 查不到按未暂停处理：宁可多显示也不让桌面空掉
        }
        synchronized (STATE) {
            if (STATE.size() > 512) {
                STATE.clear();
            }
            STATE.put(cacheKey, new Object[]{suspended, now});
        }
        return suspended;
    }

    /**
     * 每 10 秒看一眼开关有没有翻转：变了就反射 notifyPackagesChanged 让桌面重查。
     * 配置由凚的看门狗线程保持新鲜，这里只做「翻转 → 通知」这一件事。
     */
    private static void startToggleWatcher(HookKit kit) {
        lastShowSig = JinHookConfig.launcherShowFingerprint();
        Runnable task = new Runnable() {
            @Override
            public void run() {
                try {
                    String sig = JinHookConfig.launcherShowFingerprint();
                    if (!sig.equals(lastShowSig)) {
                        lastShowSig = sig;
                        refreshLaunchers();
                    }
                } catch (Throwable t) {
                    kit.log("launcher refresh error: " + t);
                }
                android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
                h.postDelayed(this, 10_000L);
            }
        };
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.postDelayed(task, 10_000L);
    }

    /** 通知桌面重查名单：notifyPackagesChanged(userId) 是 LauncherAppsServiceImpl 的私有方法。 */
    private static void refreshLaunchers() {
        Object impl = implInstance;
        if (impl == null) {
            return;
        }
        try {
            Method m = impl.getClass().getDeclaredMethod("notifyPackagesChanged", int.class);
            m.setAccessible(true);
            m.invoke(impl, 0);
        } catch (Throwable ignored) {
            // 方法签名对不上就算了：桌面下次自己重查也能拿到新状态
        }
    }

    private static Class<?> findClass(String name, ClassLoader loader) {
        try {
            return Class.forName(name, false, loader);
        } catch (Throwable t) {
            return null;
        }
    }
}