package com.jin.freeze.xposed.runtime;

import com.jin.freeze.xposed.hook.DoLHook;
import com.jin.freeze.xposed.hook.RefreezeUpdateHook;
import com.jin.freeze.xposed.hook.ScheduleHook;

import com.jin.freeze.core.lsp.SwipeFreeze;

import com.jin.freeze.xposed.runtime.JinHookConfigParser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * system_server 侧读取凚 写下的划卡冻结配置。
 *
 * 只看 stamp（mtime + 长度）：文件没变就直接用内存快照，避免每次划卡都读盘解析。
 * 读失败或解析失败一律沿用上一次成功快照，绝不把「读不到」当成「没开启/名单为空」，
 * 但从来没有成功读过时按「不冻结」处理，避免误冻。
 */
public final class JinHookConfig {

    /** 由凚 用 root 写入：system_data_file / system:system / 644 */
    public static final String CONFIG_PATH = "/data/system/jin_freeze_list.json";

    /** 模块加载时写的心跳，凚 用它判断「本机这次开机后 hook 真的进了 system_server」。 */
    public static final String HEARTBEAT_PATH = "/data/system/jin_freeze_hb";

    public static final class Snapshot {
        public final boolean enabled;
        /** 锁屏冻结开关（与划卡冻结互不影响） */
        public final boolean lockEnabled;
        /** 锁屏后延时秒数，0 = 立即冻结 */
        public final int lockDelaySeconds;
        /** 解锁后解冻：只恢复本次锁屏压制新冻住的应用 */
        public final boolean lockUnfreeze;
        /** 解锁后延时秒数，0 = 立即解冻 */
        public final int lockUnfreezeDelaySeconds;
        public final Set<String> packages;
        public final Map<String, Set<String>> tags;
        public final Map<String, String> labels;
        /** null = 未写该字段（视为全选） */
        public final Set<String> selected;
        /** 锁屏冻结自己的分组勾选；null = 未写该字段（视为全选） */
        public final Set<String> lockSelected;
        /** 解锁后解禁自己的分组勾选；未设置时 App 侧已同步为锁屏分组，null = 全选 */
        public final Set<String> lockUnfreezeSelected;
                final boolean silentOpen;
        /** 网页免解链启动：任意来源启动冻结应用先解冻再放行。 */
        public final boolean linkThaw;
        /** 网页免解链启动后的回冻延时：-1 不回冻 / 0 立即 / 1-300 秒。 */
        public final int linkRefreeze;
        /** 无感跳转唤醒：应用间跳转拉起冻结应用时临时解冻。 */
        public final boolean jumpThaw;
        /** 无感跳转唤醒的回冻延时：-1 不回冻 / 0 立即 / 1-300 秒。 */
        public final int jumpRefreeze;
        /** 快捷方式免解打开：桌面图标 / 磁贴拉起冻结应用时也解冻放行。 */
        public final boolean shortcutThaw;
        /** 快捷方式打开后的回冻延时：-1 不回冻 / 0 立即 / 1-300 秒。 */
        public final int shortcutRefreeze;
        /** 保留桌面图标（转暂停）：划卡/锁屏冻结用 suspend 而不是 disable。 */
        public final boolean suspend;
        /** 用户标记隐藏的实例键：划卡/锁屏遇到它们改走隐藏，不再冻结。 */
        public final Set<String> hiddenIntent;
        /** 每应用冻结方式：实例键 -> pause/freeze，划卡/锁屏/后台冻结按它决定通道。 */
        public final java.util.Map<String, String> freezeStyle;
        /** 应用回后台定时冻结开关（测试）。 */
        public final boolean bgEnabled;
        /** 退到后台后的延时秒数，0 = 立即。 */
        public final int bgDelaySeconds;
        /** 应用回后台定时冻结自己的分组勾选；null = 未写该字段（视为全选）。 */
        public final Set<String> bgSelected;
        /** 即停Lite 自己的分组勾选；null = 未写该字段（视为全选）。 */
        public final Set<String> tombSelected;
        /** 不执行即停的应用（实例键）；命中则即使名单+分组也跳过即停。 */
        public final Set<String> tombExempt;
        /** 执行即停的系统应用（实例键）；默认系统应用不即停，勾选后放行。 */
        public final Set<String> tombSystem;
        /** 即停Lite：进程级冻结方式（v1/v2/kill/api），空 = 未开启。 */
        public final String tombMode;
        /** 冻结保护：充电中所有冻结都不执行。 */
        public final boolean protectCharging;
        /** 冻结保护：有通知的应用跳过本次冻结。 */
        public final boolean protectNotify;
        /** 冻结保护：正在前台的应用跳过本次计划冻结。 */
        public final boolean protectForeground;
        /** 扩展压制保护位图：1 窗口可见 / 2 音乐 / 16 录音 / 64 VPN / 128 无障碍。 */
        public final int protectExtraMask;
        /** 在桌面显示：false = 冻结中的列表应用从桌面查询里滤掉（默认，与冻结管家口径一致）。 */
        public final boolean launcherShow;
        /** 桌面始终显示按分组执行时允许显示的实例键；null = 未按分组执行（全部应用）。 */
        public final Set<String> launcherShowPackages;
        /** 禁止系统唤起冻结通知：冻结/停用中的名单应用通知直接丢弃。 */
        public final boolean blockFrozenNotify;
        /** 主副应用关联：主键 → 副键。启动主应用时副应用一起解冻。 */
        public final Map<String, List<String>> pairs;
        /** 计划任务（定时冻结/定时解冻）：由 ScheduleHook 读取并排系统闹钟。 */
        public final List<PlanSched> plans;
        /** 免解中继：应用间显式组件跳转拉起冻结应用时由 DoLHook 解冻放行。 */
        public final boolean relayEnabled;
        /** 桥接例外：不参与免解中继的包名集合。 */
        public final Set<String> relayExceptions;
        /** 列表应用更新重新压制：由 RefreezeUpdateHook 在 system_server 原生执行。 */
        public final boolean refreezeOnUpdate;
        /** 实例键 -> 上次压制时的 lastUpdateTime，用于判断是否发生了覆盖更新。 */
        public final Map<String, Long> refreezeSnapshot;

        /** 一条计划任务（与 App 侧 PlanStore 的 hookJson 字段一致）。 */
        public static final class PlanSched {
            public String id = "";
            /** freeze / unfreeze */
            public String action = "freeze";
            /** apps / tags */
            public String target = "apps";
            public List<String> apps = new ArrayList<>();
            public List<String> tags = new ArrayList<>();
            /** once / daily / weekly */
            public String repeat = "daily";
            public int hour = 8;
            public int minute = 0;
            public int year = 0;
            public int month = 1;
            public int day = 1;
            public int weekdays = 31;
            public boolean enabled = true;

            public boolean isFreeze() {
                return "freeze".equals(action);
            }

            /** 严格大于 now 的下一次触发时刻（毫秒）；单次已过期返回 -1。 */
            public long nextFire(long now) {
                java.util.Calendar at = java.util.Calendar.getInstance();
                at.setTimeInMillis(now);
                if ("once".equals(repeat)) {
                    java.util.Calendar t = java.util.Calendar.getInstance();
                    t.clear();
                    t.set(Math.max(1970, year), Math.max(1, month) - 1, Math.max(1, day),
                            hour, minute, 0);
                    long ts = t.getTimeInMillis();
                    return ts > now ? ts : -1L;
                }
                at.set(java.util.Calendar.HOUR_OF_DAY, hour);
                at.set(java.util.Calendar.MINUTE, minute);
                at.set(java.util.Calendar.SECOND, 0);
                at.set(java.util.Calendar.MILLISECOND, 0);
                if ("daily".equals(repeat)) {
                    if (at.getTimeInMillis() <= now) {
                        at.add(java.util.Calendar.DAY_OF_MONTH, 1);
                    }
                    return at.getTimeInMillis();
                }
                int mask = weekdays & 0x7F;
                if (mask == 0) {
                    mask = 31;
                }
                for (int i = 0; i <= 7; i++) {
                    java.util.Calendar cand = (java.util.Calendar) at.clone();
                    cand.add(java.util.Calendar.DAY_OF_MONTH, i);
                    if (cand.getTimeInMillis() <= now) {
                        continue;
                    }
                    int dow = cand.get(java.util.Calendar.DAY_OF_WEEK);
                    int bit = dow == java.util.Calendar.SUNDAY ? 64 : (1 << (dow - java.util.Calendar.MONDAY));
                    if ((mask & bit) != 0) {
                        return cand.getTimeInMillis();
                    }
                }
                return -1L;
            }
        }

        public Snapshot(boolean enabled, boolean lockEnabled, int lockDelaySeconds,
                 boolean lockUnfreeze, int lockUnfreezeDelaySeconds,
                 Set<String> packages, Map<String, Set<String>> tags,
                 Map<String, String> labels, Set<String> selected, Set<String> lockSelected,
                 Set<String> lockUnfreezeSelected,
                 boolean silentOpen, boolean linkThaw, int linkRefreeze,
                 boolean jumpThaw, int jumpRefreeze, boolean suspend,
                 Set<String> hiddenIntent, java.util.Map<String, String> freezeStyle,
                 boolean bgEnabled, int bgDelaySeconds,
                 Set<String> bgSelected, Set<String> tombSelected, Set<String> tombExempt,
                 Set<String> tombSystem, String tombMode,
                 boolean protectCharging, boolean protectNotify, boolean protectForeground,
                 int protectExtraMask,
                 boolean launcherShow, Set<String> launcherShowPackages, boolean blockFrozenNotify,
                 Map<String, List<String>> pairs,
                 boolean shortcutThaw, int shortcutRefreeze,
                 List<PlanSched> plans,
                 boolean relayEnabled, Set<String> relayExceptions,
                 boolean refreezeOnUpdate, Map<String, Long> refreezeSnapshot) {
            this.plans = plans == null ? new ArrayList<PlanSched>() : plans;
            this.relayEnabled = relayEnabled;
            this.relayExceptions = relayExceptions == null
                    ? Collections.<String>emptySet() : relayExceptions;
            this.refreezeOnUpdate = refreezeOnUpdate;
            this.refreezeSnapshot = refreezeSnapshot == null
                    ? Collections.<String, Long>emptyMap() : refreezeSnapshot;
            this.enabled = enabled;
            this.lockEnabled = lockEnabled;
            this.lockDelaySeconds = lockDelaySeconds;
            this.lockUnfreeze = lockUnfreeze;
            this.lockUnfreezeDelaySeconds = lockUnfreezeDelaySeconds;
            this.packages = packages;
            this.tags = tags;
            this.labels = labels;
            this.selected = selected;
            this.lockSelected = lockSelected;
            this.lockUnfreezeSelected = lockUnfreezeSelected;
            this.silentOpen = silentOpen;
            this.linkThaw = linkThaw;
            this.linkRefreeze = linkRefreeze;
            this.jumpThaw = jumpThaw;
            this.jumpRefreeze = jumpRefreeze;
            this.shortcutThaw = shortcutThaw;
            this.shortcutRefreeze = shortcutRefreeze;
            this.suspend = suspend;
            this.hiddenIntent = hiddenIntent;
            this.freezeStyle = freezeStyle;
            this.bgEnabled = bgEnabled;
            this.bgDelaySeconds = bgDelaySeconds;
            this.bgSelected = bgSelected;
            this.tombSelected = tombSelected;
            this.tombExempt = tombExempt;
            this.tombSystem = tombSystem;
            this.tombMode = tombMode;
            this.protectCharging = protectCharging;
            this.protectNotify = protectNotify;
            this.protectForeground = protectForeground;
            this.protectExtraMask = protectExtraMask;
            this.launcherShow = launcherShow;
            this.launcherShowPackages = launcherShowPackages;
            this.blockFrozenNotify = blockFrozenNotify;
            this.pairs = pairs;
        }
    }

    private static volatile Snapshot cached;
    private static volatile String cachedStamp;
    private static volatile String lastError;

    private JinHookConfig() {
    }

    /** 名单里的一条：包名 + 用户号（主用户 0，双开/分身是 999、10 等）。 */
    public static final class Instance {
        public final String pkg;
        public final int userId;

        public Instance(String pkg, int userId) {
            this.pkg = pkg;
            this.userId = userId;
        }

        /** 实例键：主用户是纯包名，分身带 @用户，与 App 侧名单键一致。 */
        public String key() {
            return instanceKey(pkg, userId);
        }
    }

    /** 实例键：userId 0 用纯包名，其余追加「@用户」。 */
    public static String instanceKey(String pkg, int userId) {
        return userId == 0 ? pkg : pkg + "@" + userId;
    }

    /** 从实例键取用户号：没有 @ 视为主用户 0。 */
    /** 回冻延时钳制：-1 不回冻 / 0 立即 / 1-300 秒（未知负值按不回冻）。 */
    public static int clampRefreeze(int value) {
        return value < 0 ? -1 : Math.min(300, value);
    }

    public static int userIdOf(String key) {
        int at = key.lastIndexOf('@');
        if (at <= 0) {
            return 0;
        }
        try {
            return Integer.parseInt(key.substring(at + 1).trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    /** 从实例键取纯包名。 */
    public static String pkgOf(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    /** 解析实例键；格式不认识时按主用户处理，交给 setApplicationEnabledSetting 自然失败。 */
    public static Instance parseInstance(String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        return new Instance(pkgOf(key), userIdOf(key));
    }

    public static boolean shouldFreeze(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        Snapshot snap = snapshot();
        if (snap == null || !snap.enabled) {
            return false;
        }
        String key = instanceKey(pkg, userId);
        if (!snap.packages.contains(key)) {
            // 兼容旧配置（只有纯包名）：退回按包名匹配
            if (!snap.packages.contains(pkg)) {
                return false;
            }
            key = pkg;
        }
        return passesTags(snap, key, snap.selected);
    }

    /**
     * 锁屏冻结用：只看名单 + 分组口径，与划卡冻结开关无关
     * （锁屏冻结是独立开关，关掉划卡不影响锁屏）。
     */
    public static List<Instance> freezablePackages() {
        List<Instance> instances = new ArrayList<>();
        Snapshot snap = snapshot();
        if (snap == null) {
            return instances;
        }
        for (String key : snap.packages) {
            Instance instance = parseInstance(key);
            if (instance != null && passesTags(snap, key, snap.lockSelected)) {
                instances.add(instance);
            }
        }
        return instances;
    }

    /** 解锁后解禁按分组：只恢复本次锁屏新压制且命中解锁后解禁分组的实例。 */
    public static boolean lockUnfreezeTarget(Instance instance) {
        if (instance == null) {
            return false;
        }
        Snapshot snap = snapshot();
        return snap != null && passesTags(snap, instance.key(), snap.lockUnfreezeSelected);
    }

    /**
     * 应用回后台定时冻结用：该实例退到后台后是否应该被处理。
     * 与划卡/锁屏共用名单与白名单口径，分组过滤走自己的 bg_tags。
     * 标记隐藏的实例也参与：到点由 freezeOne 走隐藏通道（隐藏应用模式下的「已隐藏的隐藏」）。
     */
    public static boolean bgFreezeTarget(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        Snapshot snap = snapshot();
        if (snap == null || !snap.bgEnabled) {
            return false;
        }
        String key = instanceKey(pkg, userId);
        if (!snap.packages.contains(key)) {
            if (!snap.packages.contains(pkg)) {
                return false;
            }
            key = pkg;
        }
        return passesTags(snap, key, snap.bgSelected);
    }

    /** 后台延时秒数；配置读不到时按 0（立即）处理。 */
    public static int bgDelaySeconds() {
        Snapshot snap = snapshot();
        return snap == null ? 0 : snap.bgDelaySeconds;
    }

    /** 应用回后台定时冻结开关。 */
    public static boolean bgEnabled() {
        Snapshot snap = snapshot();
        return snap != null && snap.bgEnabled;
    }

    /** 即停Lite 当前选择的进程级冻结方式；空字符串 = 未开启。 */
    public static String tombMode() {
        Snapshot snap = snapshot();
        return snap == null ? "" : snap.tombMode;
    }

    public static boolean tombEnabled() {
        return !tombMode().isEmpty();
    }

    /** 冻结保护：充电中所有冻结都不执行。 */
    public static boolean protectCharging() {
        Snapshot snap = snapshot();
        return snap != null && snap.protectCharging;
    }

    /** 冻结保护：有通知的应用跳过本次冻结。 */
    public static boolean protectNotify() {
        Snapshot snap = snapshot();
        return snap != null && snap.protectNotify;
    }

    /** 冻结保护：正在前台的应用跳过本次计划冻结。 */
    public static boolean protectForeground() {
        Snapshot snap = snapshot();
        return snap != null && snap.protectForeground;
    }

    public static boolean protectVisible() {
        Snapshot snap = snapshot();
        return snap != null && (snap.protectExtraMask & 1) != 0;
    }

    public static boolean protectMusic() {
        Snapshot snap = snapshot();
        return snap != null && (snap.protectExtraMask & 2) != 0;
    }



    public static boolean protectRecording() {
        Snapshot snap = snapshot();
        return snap != null && (snap.protectExtraMask & 16) != 0;
    }


    public static boolean protectVpn() {
        Snapshot snap = snapshot();
        return snap != null && (snap.protectExtraMask & 64) != 0;
    }

    public static boolean protectAccessibility() {
        Snapshot snap = snapshot();
        return snap != null && (snap.protectExtraMask & 128) != 0;
    }




    /** 在桌面显示：false = 冻结中的列表应用从桌面查询结果里滤掉（App 设置页开关）。 */
    public static boolean launcherShowEnabled() {
        Snapshot snap = snapshot();
        return snap != null && snap.launcherShow;
    }

    /** 该实例冻结后是否应在桌面始终显示；按分组执行时仅放行勾选分组命中的应用。 */
    public static boolean launcherShowFor(String pkg, int userId) {
        Snapshot snap = snapshot();
        if (snap == null || !snap.launcherShow || pkg == null || pkg.isEmpty()) {
            return false;
        }
        if (snap.launcherShowPackages == null) {
            return true;
        }
        String key = instanceKey(pkg, userId);
        return snap.launcherShowPackages.contains(key)
                || snap.launcherShowPackages.contains(pkg);
    }

    /** 桌面显示开关与分组过滤的状态签名，供 hook 监听配置变化后刷新桌面。 */
    public static String launcherShowFingerprint() {
        Snapshot snap = snapshot();
        if (snap == null || !snap.launcherShow) {
            return "0";
        }
        if (snap.launcherShowPackages == null) {
            return "1:*";
        }
        return "1:" + new java.util.TreeSet<>(snap.launcherShowPackages).toString();
    }

    /**
     * 该实例是否在冻结名单里（已排除白名单；不看当前分组勾选，供关联应用联动用）。
     */
    public static boolean isListed(String pkg, int userId) {
        Snapshot snap = snapshot();
        if (snap == null || pkg == null || pkg.isEmpty()) {
            return false;
        }
        String key = instanceKey(pkg, userId);
        return snap.packages.contains(key) || snap.packages.contains(pkg);
    }

    /**
     * 某个实例键（pkg 或 pkg@999）的副应用。
     * 从桌面点开主应用时，副应用也要跟着解冻 —— 与凚列表里的联动一致。
     */
    public static List<String> subsOf(String mainKey) {
        Snapshot snap = snapshot();
        if (snap == null || mainKey == null || mainKey.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> subs = snap.pairs.get(mainKey);
        return subs == null ? Collections.<String>emptyList() : subs;
    }


    /**
     * 即停Lite 的作用对象：名单里、分组命中、且还没被强冻结的应用。
     * 白名单在写配置时已从 packages 剔除，这里只按名单与 tomb_tags 判断；
     * 是否已强冻结由调用方用 JinFreeze.stronglyFrozen 再核一次。
     */
    public static boolean tombTarget(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty() || tombMode().isEmpty()) {
            return false;
        }
        Snapshot snap = snapshot();
        if (snap == null) {
            return false;
        }
        String key = instanceKey(pkg, userId);
        if (!snap.packages.contains(key)) {
            if (!snap.packages.contains(pkg)) {
                return false;
            }
            key = pkg;
        }
        if (snap.tombExempt != null
                && (snap.tombExempt.contains(key) || snap.tombExempt.contains(pkg))) {
            return false;
        }
        return passesTags(snap, key, snap.tombSelected);
    }

    /**
     * 该应用虽然是系统应用，但用户在「执行即停的系统应用」里明确勾选过。
     * 默认返回 false，保持系统应用不即停的原有行为。
     */
    public static boolean tombSystemAllowed(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        Snapshot snap = snapshot();
        if (snap == null || snap.tombSystem == null) {
            return false;
        }
        String key = instanceKey(pkg, userId);
        return snap.tombSystem.contains(key) || snap.tombSystem.contains(pkg);
    }

    /**
     * 开机补冻盘点用：当前命中即停的实例集合（名单 + 分组 + 豁免）。
     * 即停未开启时返回空列表；系统应用由 ProcessFreezer.freeze 内部再核并跳过。
     */
    public static List<Instance> tombPackages() {
        List<Instance> instances = new ArrayList<>();
        Snapshot snap = snapshot();
        if (snap == null || snap.tombMode.isEmpty()) {
            return instances;
        }
        for (String key : snap.packages) {
            Instance instance = parseInstance(key);
            if (instance != null && tombTarget(instance.pkg, instance.userId)) {
                instances.add(instance);
            }
        }
        return instances;
    }

    /** 分组口径：一个都没勾不冻；包没有分组信息则不参与过滤（按名单冻结）。 */    private static boolean passesTags(Snapshot snap, String key, Set<String> selected) {
        if (selected != null && selected.isEmpty()) {
            return false;
        }
        Set<String> tags = snap.tags.get(key);
        if (tags == null) {
            // 实例键查不到时退回纯包名（旧配置 / 旧分组数据）
            tags = snap.tags.get(pkgOf(key));
        }
        if (tags == null || tags.isEmpty()) {
            return true;
        }
        if (selected == null) {
            return true;
        }
        for (String tag : tags) {
            if (selected.contains(tag)) {
                return true;
            }
        }
        return false;
    }

    public static Snapshot snapshot() {
        try {
            File file = new File(CONFIG_PATH);
            if (!file.exists()) {
                return cached;
            }
            String stamp = file.lastModified() + ":" + file.length();
            Snapshot hit = cached;
            if (hit != null && stamp.equals(cachedStamp)) {
                return hit;
            }
            Snapshot parsed = JinHookConfigParser.parse(file);
            cached = parsed;
            cachedStamp = stamp;
            return parsed;
        } catch (Throwable t) {
            String message = t.getClass().getSimpleName() + ": " + t.getMessage();
            if (!message.equals(lastError)) {
                lastError = message;
                android.util.Log.w("JinSwipeFreeze", "配置读取失败，沿用上次缓存: " + message);
            }
            return cached;
        }
    }

    /**
     * 无条件重解析一次配置：看门狗线程每 30 秒调用。
     * 只按 mtime + 长度判断会漏掉「内容已变但长度和时间戳都没变」的写入，
     * 这里直接重读，解析失败沿用上次成功快照，绝不把读失败当成「没开启」。
     */
    public static void revalidate() {
        try {
            File file = new File(CONFIG_PATH);
            if (!file.exists()) {
                return;
            }
            String stamp = file.lastModified() + ":" + file.length();
            Snapshot parsed = JinHookConfigParser.parse(file);
            cached = parsed;
            cachedStamp = stamp;
        } catch (Throwable t) {
            String message = t.getClass().getSimpleName() + ": " + t.getMessage();
            if (!message.equals(lastError)) {
                lastError = message;
                android.util.Log.w("JinSwipeFreeze", "配置复核失败，沿用上次缓存: " + message);
            }
        }
    }


    /**
     * 计划任务的目标实例：按应用直接解析实例键；按分组与配置里的 tags 映射取交集。
     */
    public static List<Instance> planTargets(Snapshot snap, Snapshot.PlanSched p) {
        List<Instance> out = new ArrayList<>();
        if (snap == null || p == null) {
            return out;
        }
        if ("tags".equals(p.target)) {
            if (p.tags == null || p.tags.isEmpty()) {
                return out;
            }
            Set<String> want = new HashSet<>(p.tags);
            for (String key : snap.packages) {
                Set<String> appTags = snap.tags.get(key);
                if (appTags == null) {
                    continue;
                }
                boolean hit = false;
                for (String t : want) {
                    if (appTags.contains(t)) {
                        hit = true;
                        break;
                    }
                }
                if (hit) {
                    out.add(parseInstance(key));
                }
            }
        } else if (p.apps != null) {
            Set<String> seen = new HashSet<>();
            for (String key : p.apps) {
                if (key == null || key.trim().isEmpty() || !seen.add(key.trim())) {
                    continue;
                }
                out.add(parseInstance(key.trim()));
            }
        }
        return out;
    }

    /** 静默打开置灰图标总开关。 */
    public static boolean silentOpenEnabled() {
        Snapshot snap = snapshot();
        return snap != null && snap.silentOpen;
    }

    /** 网页免解链启动：任意来源启动冻结应用先解冻再放行（DoL 全局开关）。 */
    public static boolean linkThawEnabled() {
        Snapshot snap = snapshot();
        return snap != null && snap.linkThaw;
    }

    /** 网页免解链启动后的回冻延时：-1 不回冻 / 0 立即 / 1-300 秒。 */
    public static int linkRefreezeSeconds() {
        Snapshot snap = snapshot();
        return snap == null ? -1 : snap.linkRefreeze;
    }

    /** 免解中继：应用间显式组件跳转拉起冻结应用时解冻放行。 */
    public static boolean relayEnabled() {
        Snapshot snap = snapshot();
        return snap != null && snap.relayEnabled;
    }

    /** 目标包是否被用户列入桥接例外。 */
    public static boolean relayException(String pkg) {
        Snapshot snap = snapshot();
        return snap != null && pkg != null && snap.relayExceptions.contains(pkg);
    }

    /** 无感跳转唤醒：应用间跳转拉起冻结应用时临时解冻。 */
    public static boolean jumpThawEnabled() {
        Snapshot snap = snapshot();
        return snap != null && snap.jumpThaw;
    }

    /** 快捷方式免解打开：桌面图标 / 磁贴拉起冻结应用时也走 DoL 解冻。 */
    public static boolean shortcutThawEnabled() {
        Snapshot snap = snapshot();
        return snap != null && snap.shortcutThaw;
    }

    /** 快捷方式打开后的回冻延时：-1 不回冻 / 0 立即 / 1-300 秒。 */
    public static int shortcutRefreezeSeconds() {
        Snapshot snap = snapshot();
        return snap == null ? 0 : snap.shortcutRefreeze;
    }

    /** 无感跳转唤醒的回冻延时：-1 不回冻 / 0 立即 / 1-300 秒。 */
    public static int jumpRefreezeSeconds() {
        Snapshot snap = snapshot();
        return snap == null ? 120 : snap.jumpRefreeze;
    }


    /**
     * 该实例这次冻结该走暂停还是停用：每应用偏好优先，没设置过则跟随全局 suspend 开关。
     * 分身没有 suspend 通道，一律返回 false。
     */
    public static boolean freezeStylePause(String pkg, int userId) {
        Snapshot snap = snapshot();
        if (userId != 0) {
            return false;
        }
        if (snap == null) {
            return false;
        }
        String style = snap.freezeStyle.get(instanceKey(pkg, userId));
        if (style == null) {
            style = snap.freezeStyle.get(pkg);
        }
        if ("pause".equals(style)) {
            return true;
        }
        if ("freeze".equals(style)) {
            return false;
        }
        return snap.suspend;
    }

    /** 该实例是否被用户标记为「隐藏」：划卡/锁屏遇到它改走隐藏，不再冻结。 */
    public static boolean hiddenIntent(String pkg, int userId) {
        Snapshot snap = snapshot();
        if (snap == null || pkg == null || pkg.isEmpty()) {
            return false;
        }
        return snap.hiddenIntent.contains(instanceKey(pkg, userId))
                || snap.hiddenIntent.contains(pkg);
    }

    /**
     * 该包名在名单里的实例用户号（主用户 0；双开/分身 999、10 等）。
     * DoL 只按纯包名匹配，不参与分组过滤：被冻结的实例都应该能点开。
     */
    public static List<Integer> listedUsers(String pkg) {
        List<Integer> users = new ArrayList<>();
        Snapshot snap = snapshot();
        if (snap == null || pkg == null || pkg.isEmpty()) {
            return users;
        }
        for (String key : snap.packages) {
            if (pkg.equals(pkgOf(key)) && !users.contains(userIdOf(key))) {
                users.add(userIdOf(key));
            }
        }
        return users;
    }

}