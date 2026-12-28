package com.jin.freeze.xposed;

import android.content.Intent;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PMS 查询层的双向改写：既能把冻结应用藏掉，也能把冻结应用「伪造回来」。
 *
 * 背景：凚已在 LauncherAppsService 层做了桌面查询过滤（LauncherHideHook），但 MIUI
 * 桌面的工作区恢复 / 补图标流程不走 LauncherAppsService，直接查 PackageManager。
 * 实测（2026-12-06）：头条 4 个已停用的换图标变体（ugIcon1/2、searchIcon1/2），
 * 重启后桌面照样把它们加回工作区（launcher4x7.db 新增 4 条），组件级翻转
 * （enable→disable）也触发不了清理，只有包级事件（suspend/unsuspend）会让桌面重扫。
 *
 * 方向一（藏，2.10.44 语义）：hook PackageManagerService（及 ComputerEngine）上返回
 * List / ParceledListSlice 的 queryIntentActivities 系列查询；请求是桌面扫描意图
 * （LAUNCHER / HOME category）时，结果里凚名单内已暂停的包整包剔除、多入口去重
 * （与 LauncherApps 层同口径，复用 LauncherHideHook.filterManagedItems）。
 *
 * 方向二（显，2.10.46）：凚冻结走 disable-user，包在 PMS 眼里是「已停用」，桌面
 * 每包补图标 / 分享面板 / 打开方式 / 网页链接这几条通道都查不到入口，图标就永远
 * 回不来。这一层按冻结管家 QueryPatch.patch() 的口径把它们伪造回来：
 * 给这次查询的 flags 补 MATCH_DISABLED_COMPONENTS(0x200) 再查一次，
 * 只挑「凚名单内 + 当前确实被停用」的条目，把 enabled / enabledSetting 改成可用、
 * 清掉 label/icon 缓存，再按桌面口径去重成一个图标交回去。
 *
 * 三道闸（缺一不可，vc261/265/267 三次崩桌面就是闸没上全）：
 * 1. 空结果才回填；结果非空时**只追加**（每个包最多一个入口、已有的包跳过），
 *    且只在桌面扫描时追加——第三方桌面的全量查询靠这一步才补得到停用包
 *    （2.10.46 只补空结果，Nova 类桌面因此永远补不到，2026-12-09 回归）；
 * 2. 名单先行——先过凚名单（{@link LauncherHideHook#isManaged}），绝不探测第三方包；
 * 3. userId 只认 UserHandle.myUserId()，不从查询参数里猜。
 *
 * 失败安全：任何一步出错都维持原结果；凚名单为空直接放行（绝大多数查询零开销）。
 *
 * 网页免解链启动配套（2.10.45）：系统 PMS 的 applyPostResolutionFilter 从 Android 9 起
 * 会把已暂停的包从查询结果里整包剔除（非特权调用者不可见 suspended）——分享面板、
 * 打开方式这类 chooser 因此看不到暂停冻结的应用（2026-12-07 用户实测）。
 * 网页免解链启动打开时，把名单内被剔除的条目补回结果（桌面 LAUNCHER/HOME 查询除外，
 * 保持本类方向一的语义）；用户点条目启动时由 DoLHook 清标记解冻放行。
 */
final class QueryShield {

    /** PackageManager.MATCH_DISABLED_COMPONENTS：让查询连「已停用组件」一起返回。 */
    private static final int MATCH_DISABLED_COMPONENTS = 0x200;

    /** 再查一次的防止重入标记（冻结管家 IN_PATCH 同款，防别的模块回环调用）。 */
    private static final ThreadLocal<Boolean> RESTORING = new ThreadLocal<>();

    private static volatile boolean installed;

    /** install 时留下的 kit，只为把「补了哪个包」写进诊断日志。 */
    private static volatile HookKit kitRef;

    /**
     * 诊断计数（2.10.48-1）：只在内存里累加，**日常路径不写盘**。
     * 凚 导出诊断包时写一次 {@link #DIAG_REQ_PATH}（touch），这里下一次被调用时才发现戳变了、
     * 把累计值落一次 {@link #DIAG_STATS_PATH}，代价是一次 stat + 一次小文件写，
     * 只为回答「始终显示桌面图标到底补没补、为什么没补」。
     */
    private static final String DIAG_REQ_PATH = "/data/system/jin_diag_req";
    private static final String DIAG_STATS_PATH = "/data/system/jin_query_stats.json";
    private static volatile long diagReqStamp = -1;
    private static int nEmptyFill;
    private static int nEmptyFillPkgs;
    private static int nAppendFill;
    private static int nAppendPkgs;
    private static int nSkipNotLauncher;
    private static int nSkipSwitchOff;
    private static int nSkipTypeFail;
    private static int nSkipNoManaged;
    private static int nResolveNull;
    private static int nResolveFilled;
    private static int nResolveRequeryNull;
    private static int nResolveReject;
    private static String lastResolveInfo = "";
    private static long lastQueryAt;

    private QueryShield() {
    }

    static void install(ClassLoader classLoader, HookKit kit) {
        if (installed) {
            return;
        }
        installed = true;
        kitRef = kit;
        int count = 0;
        // 冻结管家 QueryPatch 同款口径（handleLoadPackage 反汇编）：
        // 类 PackageManagerService$IPackageManagerImpl / PackageManagerService / ComputerEngine，
        // 方法 queryIntentActivities(+Internal/AsUser) 与 resolveIntent(+Internal)。
        // resolveIntent 是桌面恢复工作区条目 / 解析单入口的通道，漏掉它死图标照样复活。
        for (String name : new String[]{
                "com.android.server.pm.PackageManagerService$IPackageManagerImpl",
                // Android 16 起 AIDL 的 resolveIntent/queryIntentActivities 实现在
                // IPackageManagerBase（IPackageManagerImpl 的父类），只扫 Impl 会 0 命中，
                // 超级岛/智慧文本解析停用包深链时拿不到入口，DoL 根本没机会启动。
                "com.android.server.pm.IPackageManagerBase",
                "com.android.server.pm.PackageManagerService",
                "com.android.server.pm.ComputerEngine"}) {
            Class<?> clazz;
            try {
                clazz = Class.forName(name, false, classLoader);
            } catch (Throwable t) {
                continue;
            }
            for (Method method : clazz.getDeclaredMethods()) {
                String mn = method.getName();
                boolean listQuery = "queryIntentActivities".equals(mn)
                        || "queryIntentActivitiesInternal".equals(mn)
                        || "queryIntentActivitiesAsUser".equals(mn);
                boolean single = "resolveIntent".equals(mn)
                        || "resolveIntentInternal".equals(mn);
                if (!listQuery && !single) {
                    continue;
                }
                if (listQuery) {
                    Class<?> ret = method.getReturnType();
                    boolean sliceRet = List.class.isAssignableFrom(ret)
                            || "ParceledListSlice".equals(ret.getSimpleName());
                    if (!sliceRet) {
                        continue;
                    }
                }
                final boolean singleHook = single;
                try {
                    kit.hook(method, (thisObj, args, proceed) -> {
                        Object result = proceed.run();
                        try {
                            return singleHook
                                    ? onResolve(result, args, method, proceed)
                                    : onQuery(result, args, method, proceed);
                        } catch (Throwable t) {
                            // 改写出错绝不影响桌面：维持原结果
                            return result;
                        }
                    });
                    count++;
                } catch (Throwable t) {
                    kit.log("QueryShield hook " + name + "." + mn + " 失败: " + t);
                }
            }
        }
        kit.log("QueryShield PMS hook: " + count);
        installShareRestore(classLoader, kit);
    }

    private static volatile boolean shareRestoreInstalled;

    /** 网页免解链启动：applyPostResolutionFilter 剔除恢复（分享面板/打开方式可见暂停应用）。 */
    private static void installShareRestore(ClassLoader classLoader, HookKit kit) {
        if (shareRestoreInstalled) {
            return;
        }
        shareRestoreInstalled = true;
        int count = 0;
        for (String name : new String[]{
                "com.android.server.pm.PackageManagerService",
                "com.android.server.pm.ComputerEngine"}) {
            Class<?> clazz;
            try {
                clazz = Class.forName(name, false, classLoader);
            } catch (Throwable t) {
                continue;
            }
            for (Method method : clazz.getDeclaredMethods()) {
                if (!"applyPostResolutionFilter".equals(method.getName())
                        || !List.class.isAssignableFrom(method.getReturnType())) {
                    continue;
                }
                try {
                    kit.hook(method, (thisObj, args, proceed) -> {
                        Object result = proceed.run();
                        try {
                            return restore(result, args);
                        } catch (Throwable t) {
                            // 恢复出错维持原结果
                            return result;
                        }
                    });
                    count++;
                } catch (Throwable t) {
                    kit.log("QueryShield hook " + name + ".applyPostResolutionFilter 失败: " + t);
                }
            }
        }
        kit.log("QueryShield share-restore hook: " + count);
    }

    /**
     * 把 applyPostResolutionFilter 剔掉的名单内条目补回结果。
     * 输入列表（args[0]）是剔除前的完整 ResolveInfo 集合，被剔除的正是已暂停的
     * 名单应用；按包名比对后逐个补回，顺序保持在结果尾部。
     */
    private static Object restore(Object result, Object[] args) throws Throwable {
        if (!(result instanceof List) || args == null || args.length == 0
                || !(args[0] instanceof List)) {
            return result;
        }
        if (!JinHookConfig.linkThawEnabled()) {
            return result;
        }
        JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
        if (snap == null || snap.packages.isEmpty()) {
            return result;
        }
        // 桌面扫描意图不恢复：QueryShield 的隐藏语义不变
        Intent intent = firstIntent(args);
        if (intent != null && (intent.hasCategory("android.intent.category.LAUNCHER")
                || intent.hasCategory("android.intent.category.HOME"))) {
            return result;
        }
        List<?> out = (List<?>) result;
        List<?> in = (List<?>) args[0];
        // applyPostResolutionFilter 参数里有两个 int（filterCallingUid 与 userId），
        // argsUserId 会拿到第一个；这里取最后一个 Integer（userId 位于 uid 之后）
        int userId = -1;
        for (Object a2 : args) {
            if (a2 instanceof Integer) {
                userId = (Integer) a2;
            }
        }
        ArrayList<Object> merged = new ArrayList<>(out);
        boolean changed = false;
        for (Object item : in) {
            if (merged.contains(item)) {
                continue;
            }
            String pkg = LauncherHideHook.itemPkg(item);
            if (pkg == null || !LauncherHideHook.isManaged(pkg, userId)) {
                continue;
            }
            merged.add(item);
            changed = true;
        }
        return changed ? merged : result;
    }

    /** 一次列表查询的完整处理：先按方向一藏，再按方向二显（两者由开关互斥）。 */
    private static Object onQuery(Object result, Object[] args, Method method,
                                 HookKit.Proceed proceed) {
        // 凚自己在查默认启动入口时放行内层查询，避免递归去重
        if (LauncherHideHook.isPickingDefault()) {
            return result;
        }
        filter(result, args);
        return restoreDisabled(result, args, method, proceed);
    }

    /**
     * 方向二：冻结管家 QueryPatch.patch() 的 isQuery 分支。
     *
     * 结果为空 → 说明调用方这次什么都没查到（冻结应用的条目被 PMS 当停用剔除干净），
     * 于是补上 MATCH_DISABLED_COMPONENTS 重查一遍，只把「凚名单内 + 真被停用」的条目
     * 伪造启用态后回填。桌面多入口按默认启动 Activity 去重成一个图标。
     */
    private static Object restoreDisabled(Object result, Object[] args, Method method,
                                         HookKit.Proceed proceed) {
        if (Boolean.TRUE.equals(RESTORING.get())) {
            return result;
        }
        // 闸一（2026-12-09 起分两档）：
        // - 空结果 → 全量回填（冻结管家 $2.afterHookedMethod 的 isEmpty 口径）；
        // - 非空结果 → 只「追加」名单内仍被停用的包，且只对桌面扫描生效（见 appendToQuery）。
        //
        // 为什么必须放宽：Nova 这类第三方桌面一次查询就把全部入口查完，结果永远非空，
        // 「只补空结果」在它们身上永不触发 → 图标只剩桌面数据库里的残影，点上去系统
        // 发现是停用包，直接落到「应用信息」（2.10.46 之前没有此问题，2026-12-09 反馈）。
        // 但绝不整表重建：vc267 就是整表重建，把 143 个正常包当成冻结包，桌面当场崩。
        final boolean appendOnly = !isEmptyResult(result);
        Intent intent = firstIntent(args);
        boolean launcherScan = isLauncherScan(intent);
        // getLaunchIntentForPackage 第一轮固定查 MAIN+INFO，查不到才退 MAIN+LAUNCHER。
        // 名单内停用应用的 INFO 入口可能带 excludeFromRecents（如美团 OrderInfoActivity），
        // 把停用 INFO 入口补回去会被当成桌面入口启动，任务根被标记不进最近任务。
        // 跳过 INFO 查询，让调用方按正常流程退到 LAUNCHER 查询。
        if (intent != null && intent.hasCategory(Intent.CATEGORY_INFO)
                && !intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            nSkipNotLauncher++;
            return result;
        }
        boolean linkOn = JinHookConfig.linkThawEnabled();
        // getLaunchIntentForPackage 等按包定向查 LAUNCHER 入口：不是桌面全量扫描，
        // 网页免解链开启时允许补回目标冻结包；桌面扫描仍只受「在桌面显示」控制。
        boolean targetedLink = intent != null && intent.getPackage() != null && linkOn;
        boolean desktopScan = launcherScan && !targetedLink;
        lastQueryAt = System.currentTimeMillis();
        // 诊断请求戳：只在导出诊断包后第一次被调用时多一次 stat + 一次小写盘
        flushDiagIfRequested();
        // 非空结果只对桌面扫描 / 按包定向的链接解析补：普通分享面板多出幽灵条目风险更高
        if (appendOnly && !launcherScan && !targetedLink) {
            nSkipNotLauncher++;
            return result;
        }
        // 桌面图标走「在桌面显示」开关；分享面板 / 打开方式 / 网页链接 / 定向链接走「网页免解链启动」开关
        if (desktopScan) {
            if (!JinHookConfig.launcherShowEnabled()) {
                nSkipSwitchOff++;
                return result;
            }
        } else if (!linkOn) {
            nSkipSwitchOff++;
            return result;
        }
        JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
        if (snap == null || snap.packages.isEmpty()) {
            nSkipNoManaged++;
            return result;
        }
        Object[] patched = args == null ? null : args.clone();
        if (patched == null || orDisabledFlag(method.getParameterTypes(), patched) < 0) {
            return result;
        }
        Object second;
        try {
            RESTORING.set(Boolean.TRUE);
            second = proceed.run(patched);
        } catch (Throwable t) {
            // 补 flag 的重查失败就当没发生过，桌面照旧
            return result;
        } finally {
            RESTORING.remove();
        }
        List<?> items = sliceOf(second);
        if (items == null || items.isEmpty()) {
            return result;
        }
        // 闸二：名单先行。闸三：userId 只认当前用户。
        int userId = currentUserId();
        LinkedHashMap<String, ArrayList<Object>> groups = new LinkedHashMap<>();
        for (Object item : items) {
            String pkg = itemPackage(item);
            if (pkg == null || !LauncherHideHook.isManaged(pkg, userId)) {
                continue;
            }
            if (!isDisabledByUser(pkg, userId)) {
                continue;
            }
            ArrayList<Object> group = groups.get(pkg);
            if (group == null) {
                group = new ArrayList<>(1);
                groups.put(pkg, group);
            }
            group.add(item);
        }
        if (groups.isEmpty()) {
            return result;
        }
        if (appendOnly) {
            // 结果非空：只往已有结果后面追加，绝不重排、绝不重建成整表
            return appendToQuery(result, groups, userId, method);
        }
        ArrayList<Object> rebuilt = new ArrayList<>();
        for (Map.Entry<String, ArrayList<Object>> entry : groups.entrySet()) {
            String pkg = entry.getKey();
            ArrayList<Object> group = entry.getValue();
            if (!launcherScan || group.size() == 1) {
                // 分享面板 / 打开方式：能给的入口全给；桌面只有一个入口也直接给
                for (Object item : group) {
                    fakeEnabled(item);
                    rebuilt.add(item);
                }
            } else {
                // 桌面多入口（头条声明了 5 个 LAUNCHER Activity）：只留默认启动一个图标，
                // 与 LauncherHideHook 的去重口径一致，否则桌面会一次画出一排同款图标。
                Object pick = pickLauncherEntry(pkg, userId, group);
                fakeEnabled(pick);
                rebuilt.add(pick);
            }
            HookKit kit = kitRef;
            if (kit != null) {
                kit.log("QueryShield restore pkg=" + pkg + " n=" + group.size()
                        + " launcher=" + launcherScan + " method=" + method.getName());
            }
        }
        Object wrapped = wrapLike(result, rebuilt);
        // 包不回原类型（比如 ParceledListSlice 造不出来）就整单放弃：宁可不显示，
        // 也不能把 List 塞给等 ParceledListSlice 的调用方（那是直接崩）
        if (wrapped == null) {
            nSkipTypeFail++;
            return result;
        }
        nEmptyFill++;
        nEmptyFillPkgs += groups.size();
        return wrapped;
    }

    /**
     * 追加模式（2.10.48 / 2026-12-09 修 Nova 类桌面）：
     * 调用方这次已经查到东西了，说明它是「全量查询」（第三方桌面一次查所有入口），
     * 名单内被停用的包只是被 PMS 当停用剔掉，于是图标只剩桌面数据库残影、
     * 点上去落到「应用信息」。这里把「名单内 + 仍停用 + 结果里没有」的包补进结果末尾。
     *
     * 与空结果回填的区别（安全边界）：
     * - 只 append，不新建整表、不改动原有条目的顺序与内容；
     * - 每个包最多补一个入口（桌面口径去重），已存在的包一律跳过；
     * - 回包失败（造不出 ParceledListSlice）就退回原结果，等于没发生过。
     */
    private static Object appendToQuery(Object result,
                                        LinkedHashMap<String, ArrayList<Object>> groups,
                                        int userId, Method method) {
        List<?> existing = sliceOf(result);
        if (existing == null) {
            return result;
        }
        java.util.HashSet<String> present = new java.util.HashSet<>();
        for (Object item : existing) {
            String p = itemPackage(item);
            if (p != null) {
                present.add(p);
            }
        }
        ArrayList<Object> merged = new ArrayList<>(existing.size() + groups.size());
        merged.addAll(existing);
        int added = 0;
        for (Map.Entry<String, ArrayList<Object>> entry : groups.entrySet()) {
            String pkg = entry.getKey();
            // 已经查得到入口：说明它没被剔掉，再补一个就是第二个同款图标
            if (present.contains(pkg)) {
                continue;
            }
            ArrayList<Object> group = entry.getValue();
            Object pick = group.size() == 1
                    ? group.get(0) : pickLauncherEntry(pkg, userId, group);
            fakeEnabled(pick);
            merged.add(pick);
            added++;
            HookKit kit = kitRef;
            if (kit != null) {
                kit.log("QueryShield append pkg=" + pkg + " n=" + group.size()
                        + " method=" + method.getName());
            }
        }
        if (added == 0) {
            return result;
        }
        Object wrapped = wrapLike(result, merged);
        // 类型包不回去就整单放弃：宁可不补，也不能把 List 塞给等 ParceledListSlice 的调用方
        if (wrapped == null) {
            nSkipTypeFail++;
            return result;
        }
        nAppendFill++;
        nAppendPkgs += added;
        return wrapped;
    }

    /**
     * 诊断落盘：凚 导出诊断包时 touch {@link #DIAG_REQ_PATH}，这里发现戳变了就把内存计数写一次。
     * 没有请求时只有一次 File.lastModified()（stat），不写盘、不唤醒、不占 CPU。
     */
    private static void flushDiagIfRequested() {
        try {
            long stamp = new File(DIAG_REQ_PATH).lastModified();
            if (stamp == 0L || stamp == diagReqStamp) {
                return;
            }
            diagReqStamp = stamp;
            String json = "{\"boot_ms\":" + (System.currentTimeMillis()
                    - android.os.SystemClock.elapsedRealtime())
                    + ",\"empty_fill\":" + nEmptyFill
                    + ",\"empty_fill_pkgs\":" + nEmptyFillPkgs
                    + ",\"append_fill\":" + nAppendFill
                    + ",\"append_fill_pkgs\":" + nAppendPkgs
                    + ",\"skip_not_launcher\":" + nSkipNotLauncher
                    + ",\"skip_switch_off\":" + nSkipSwitchOff
                    + ",\"skip_type_fail\":" + nSkipTypeFail
                    + ",\"skip_no_config\":" + nSkipNoManaged
                    + ",\"resolve_null\":" + nResolveNull
                    + ",\"resolve_filled\":" + nResolveFilled
                    + ",\"resolve_requery_null\":" + nResolveRequeryNull
                    + ",\"resolve_reject\":" + nResolveReject
                    + ",\"last_resolve\":\"" + lastResolveInfo.replace("\"", "") + "\""
                    + ",\"last_query_at\":" + lastQueryAt
                    + ",\"req_stamp\":" + stamp + "}";
            File f = new File(DIAG_STATS_PATH);
            FileOutputStream out = new FileOutputStream(f);
            try {
                out.write(json.getBytes("UTF-8"));
            } finally {
                out.close();
            }
            // 让凚 自己也能直接读；root/Shizuku 通道读也行，这里多留一层
            f.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    /**
     * resolveIntent 系（单个 ResolveInfo）：冻结管家 patch() 的非 isQuery 分支同口径——
     * 系统真把这个入口解析出来了，只是带着 enabled=false，桌面就当成它不存在；
     * 把启用态伪造掉，调用方照常接受。
     */
    private static Object onResolve(Object result, Object[] args, Method method,
                                    HookKit.Proceed proceed) {
        Intent intent = firstIntent(args);
        if (result == null) {
            // resolveIntent 对停用包直接返回 null：ColorOS 超级岛/智慧文本解析淘口令
            // （tbopen:// 隐式链接）时拿不到入口就不会发起 startActivity，DoL 根本没机会解冻。
            // 这里在网页免解链开启时补 MATCH_DISABLED_COMPONENTS 重查，把名单内停用包伪造回可用入口。
            if (Boolean.TRUE.equals(RESTORING.get())) {
                return null;
            }
            if (!JinHookConfig.linkThawEnabled()) {
                return null;
            }
            if (intent == null) {
                return null;
            }
            if (intent.hasCategory(Intent.CATEGORY_INFO)
                    && !intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
                nResolveNull++;
                return null;
            }
            nResolveNull++;
            // getLaunchIntentForPackage(pkg) 等按包定向查桌面入口：允许在免解链开启时补回；
            // 真正桌面全量扫描（未指定 package）仍保持隐藏语义。
            if (isLauncherScan(intent) && intent.getPackage() == null) {
                return null;
            }
            JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
            if (snap == null || snap.packages.isEmpty()) {
                return null;
            }
            if (args == null || method == null) {
                return null;
            }
            Object[] patched = args.clone();
            if (orDisabledFlag(method.getParameterTypes(), patched) < 0) {
                return null;
            }
            Object second;
            try {
                RESTORING.set(Boolean.TRUE);
                second = proceed.run(patched);
            } catch (Throwable t) {
                return null;
            } finally {
                RESTORING.remove();
            }
            if (second == null) {
                nResolveRequeryNull++;
                lastResolveInfo = "requery-null " + method.getName();
                return null;
            }
            String pkg0 = itemPackage(second);
            int userId = currentUserId();
            if (pkg0 == null || !LauncherHideHook.isManaged(pkg0, userId)
                    || !isDisabledByUser(pkg0, userId)) {
                nResolveReject++;
                lastResolveInfo = "reject " + pkg0 + " " + method.getName();
                return null;
            }
            fakeEnabled(second);
            nResolveFilled++;
            lastResolveInfo = "filled " + pkg0 + " " + method.getName();
            HookKit kit = kitRef;
            if (kit != null) {
                kit.log("QueryShield resolve补入口 pkg=" + pkg0 + " method=" + method.getName());
            }
            return second;
        }
        String pkg = itemPackage(result);
        if (pkg == null) {
            return result;
        }
        int userId = currentUserId();
        if (!LauncherHideHook.isManaged(pkg, userId)) {
            return result;
        }
        if (isLauncherScan(intent) && !(intent != null && intent.getPackage() != null
                && JinHookConfig.linkThawEnabled())) {
            // 桌面：显示开关开 → 伪造启用态；关 → 保持 2.10.44 的隐藏语义（返回 null）
            if (JinHookConfig.launcherShowEnabled()) {
                if (isDisabledByUser(pkg, userId)) {
                    fakeEnabled(result);
                }
                return result;
            }
            return LauncherHideHook.isManagedFrozen(pkg, userId) ? null : result;
        }
        // 打开方式 / 分享 / 网页链接：网页免解链启动开着就伪造启用态，让链接能落到冻结应用
        if (JinHookConfig.linkThawEnabled() && isDisabledByUser(pkg, userId)) {
            fakeEnabled(result);
        }
        return result;
    }

    /** 桌面扫描意图：只看 category（冻结管家 isLauncherScanIntent 同口径，不判 action）。 */
    private static boolean isLauncherScan(Intent intent) {
        return intent != null && (intent.hasCategory("android.intent.category.LAUNCHER")
                || intent.hasCategory("android.intent.category.HOME"));
    }

    /**
     * 结果是否「什么都没查到」：null / 空 List / 空 ParceledListSlice 都算。
     * 冻结管家 isEmpty 只看 List，这里把空切片也算进来——空切片同样代表
     * 「系统没看到入口」，只放宽触发面、不放宽改写面，安全性质不变。
     */
    private static boolean isEmptyResult(Object result) {
        if (result == null) {
            return true;
        }
        if (result instanceof List) {
            return ((List<?>) result).isEmpty();
        }
        List<?> inner = sliceOf(result);
        return inner != null && inner.isEmpty();
    }

    /**
     * 把查询 flags 补上 MATCH_DISABLED_COMPONENTS，返回改过的参数下标；-1 = 无从下手。
     * 冻结管家 patch() 同口径：优先找 long flags；没有就取 int 参数，但要跳过最后一个
     * int——PMS 这族方法签名里最后一个 int 固定是 userId。
     */
    private static int orDisabledFlag(Class<?>[] types, Object[] patched) {
        for (int i = 0; i < types.length; i++) {
            if (types[i] != long.class || !(patched[i] instanceof Long)) {
                continue;
            }
            patched[i] = ((Long) patched[i]) | MATCH_DISABLED_COMPONENTS;
            return i;
        }
        int lastInt = -1;
        for (int i = 0; i < types.length; i++) {
            if (types[i] == int.class) {
                lastInt = i;
            }
        }
        for (int i = 0; i < types.length; i++) {
            if (types[i] != int.class || i == lastInt || !(patched[i] instanceof Integer)) {
                continue;
            }
            patched[i] = ((Integer) patched[i]) | MATCH_DISABLED_COMPONENTS;
            return i;
        }
        return -1;
    }

    /**
     * 该包在当前用户下是否真的被停用：getApplicationEnabledSetting ∈ {2,3,4}
     * （DISABLED / DISABLED_USER / DISABLED_UNTIL_USED），冻结管家 isFrozen 同口径。
     * 只在已命中凚名单之后调用，不会去探测第三方包。
     */
    private static boolean isDisabledByUser(String pkg, int userId) {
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

    /**
     * 当前用户 id：冻结管家这里调 UserHandle.myUserId()。绝不从查询参数里的 int 猜——
     * vc267 就是拿错了 userId，getApplicationEnabledSetting 对普通包也回 3，
     * 143 个正常包被判成冻结，整表重建直接把桌面搞崩。
     */
    private static int currentUserId() {
        try {
            Object r = Class.forName("android.os.UserHandle").getMethod("myUserId").invoke(null);
            return r instanceof Integer ? (Integer) r : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 伪造启用态：让 PMS 查询的调用方把这个入口当成「可用」。
     * 冻结管家 fakeEnabled 同口径——enabled=true、ApplicationInfo.enabled=true、
     * enabledSetting 归 0（隐藏字段，必须反射），并清掉 label/icon 缓存，
     * 逼桌面重新从包里读真实图标，而不是用缓存里的空图标。
     */
    private static void fakeEnabled(Object resolveInfo) {
        if (resolveInfo == null) {
            return;
        }
        Object target = unwrapItem(resolveInfo);
        setField(target, "labelRes", 0);
        setField(target, "nonLocalizedLabel", null);
        setField(target, "icon", 0);
        Object ai = activityInfoOf(target);
        if (ai == null) {
            return;
        }
        fakeEnabledActivity(ai);
        setField(ai, "labelRes", 0);
        setField(ai, "nonLocalizedLabel", null);
        setField(ai, "icon", 0);
    }

    private static void fakeEnabledActivity(Object activity) {
        setField(activity, "enabled", Boolean.TRUE);
        Object app = field(activity, "applicationInfo");
        if (app == null) {
            return;
        }
        setField(app, "enabled", Boolean.TRUE);
        setField(app, "enabledSetting", 0);
    }

    /**
     * 桌面多入口挑一个：① 类名以 .default 结尾（冻结管家第一口径）→
     * ② 问 PM 这个包的默认启动 Activity → ③ 第一个。
     */
    private static Object pickLauncherEntry(String pkg, int userId, List<Object> group) {
        for (Object item : group) {
            String name = itemActivityName(item);
            if (name != null && name.endsWith(".default")
                    && LauncherHideHook.isEntryUsable(item)) {
                return item;
            }
        }
        String def = LauncherHideHook.defaultLauncherActivity(pkg, userId);
        if (def != null && !def.isEmpty()) {
            for (Object item : group) {
                if (def.equals(itemActivityName(item))) {
                    return item;
                }
            }
        }
        for (Object item : group) {
            if (LauncherHideHook.isEntryUsable(item)) {
                return item;
            }
        }
        return group.get(0);
    }

    /** 按原返回类型回包：原本是 ParceledListSlice 就新造一个；造不出来返回 null 表示放弃。 */
    private static Object wrapLike(Object origin, List<?> rebuilt) {
        if (origin instanceof List) {
            return rebuilt;
        }
        try {
            Class<?> slice = Class.forName("android.content.pm.ParceledListSlice",
                    false, origin.getClass().getClassLoader());
            return slice.getConstructor(List.class).newInstance(rebuilt);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 条目对应的 ActivityInfo：ResolveInfo 的 public 字段，反射取以免依赖具体实现类。 */
    private static Object activityInfoOf(Object item) {
        Object target = unwrapItem(item);
        return target == null ? null : field(target, "activityInfo");
    }

    private static Object unwrapItem(Object item) {
        if (item == null) {
            return null;
        }
        if (field(item, "activityInfo") != null) {
            return item;
        }
        Object ri = field(item, "resolveInfo");
        if (ri != null && field(ri, "activityInfo") != null) {
            return ri;
        }
        try {
            Object v = item.getClass().getMethod("getResolveInfo").invoke(item);
            if (v != null && field(v, "activityInfo") != null) {
                return v;
            }
        } catch (Throwable ignored) {
        }
        return item;
    }

    private static String itemPackage(Object item) {
        Object ai = activityInfoOf(item);
        return ai == null ? null : stringField(ai, "packageName");
    }

    private static String itemActivityName(Object item) {
        Object ai = activityInfoOf(item);
        return ai == null ? null : stringField(ai, "name");
    }

    private static Object field(Object target, String name) {
        try {
            return target.getClass().getField(name).get(target);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String stringField(Object target, String name) {
        Object v = field(target, name);
        return v instanceof String ? (String) v : null;
    }

    private static void setField(Object target, String name, Object value) {
        try {
            java.lang.reflect.Field f = target.getClass().getField(name);
            f.set(target, value);
        } catch (Throwable ignored) {
            // 字段被裁剪 / 改了类型都不该影响查询结果
        }
    }

    /** unwrapSlice 声明抛 Throwable，这里收成 null（取不到内部 List 就放弃处理）。 */
    private static List<?> sliceOf(Object r) {
        try {
            return LauncherHideHook.unwrapSlice(r);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 桌面扫描意图 + 返回列表里做名单过滤（方向一）。 */
    private static void filter(Object result, Object[] args) {
        if (result == null) {
            return;
        }
        // 快速路径：凚名单为空直接放行（绝大多数查询零开销）
        JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
        if (snap == null || snap.packages.isEmpty()) {
            return;
        }
        Intent intent = firstIntent(args);
        if (intent == null || !isLauncherScan(intent)) {
            return;
        }
        List<?> items = sliceOf(result);
        if (items == null || items.isEmpty()) {
            return;
        }
        LauncherHideHook.filterManagedItems(items, LauncherHideHook.argsUserId(args));
    }

    /** 参数里第一个 Intent（PMS 查询签名多变，按顺序找）。 */
    private static Intent firstIntent(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object a : args) {
            if (a instanceof Intent) {
                return (Intent) a;
            }
        }
        return null;
    }
}
