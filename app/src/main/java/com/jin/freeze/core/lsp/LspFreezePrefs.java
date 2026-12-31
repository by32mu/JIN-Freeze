package com.jin.freeze.core.lsp;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** 划卡 / 锁屏 / 后台定时冻结的本地偏好配置：键、默认值、钳制与读写集中在此类。 */
public final class LspFreezePrefs {
    private LspFreezePrefs() {
    }

    /** 与 FreezeListActivity.PREFS 一致：这里是同一份数据，不新建存储。 */
    public static final String PREFS = "freeze_list";
    public static final String KEY_ENABLED = "swipe_freeze_enabled";
    public static final String KEY_TAGS = "swipe_freeze_tags";
    /** 锁屏冻结开关：独立于划卡冻结，默认关闭。 */
    public static final String KEY_LOCK_ENABLED = "lock_freeze_enabled";
    /** 锁屏后延时秒数（0-300），0 表示立即冻结。 */
    public static final String KEY_LOCK_DELAY = "lock_freeze_delay_seconds";
    /** 锁屏冻结自己的分组过滤（与划卡冻结互不影响）。 */
    public static final String KEY_LOCK_TAGS = "lock_freeze_tags";
    /** 解锁后解冻开关：只恢复本次锁屏压制新冻住的应用，默认关闭。 */
    public static final String KEY_LOCK_UNFREEZE_ENABLED = "lock_unfreeze_enabled";
    /** 解锁后延时秒数（0-300），0 表示立即解冻。 */
    public static final String KEY_LOCK_UNFREEZE_DELAY = "lock_unfreeze_delay_seconds";
        /** 应用回后台定时冻结开关（测试）：应用退到后台后按延时暂停。 */
    public static final String KEY_BG_ENABLED = "bg_freeze_enabled";
    /** 后台延时秒数（0-300），0 表示退到后台立即冻结。 */
    public static final String KEY_BG_DELAY = "bg_freeze_delay_seconds";
    /** 应用回后台定时冻结自己的分组过滤。 */
    public static final String KEY_BG_TAGS = "bg_freeze_tags";
        /** 静默打开置灰图标：真正取消暂停后静默打开，回后台也不再自动暂停，默认关。 */
    public static final String KEY_SILENT_OPEN = "silent_open_enabled";
    /** 网页免解链启动：网页/链接等任意来源启动冻结应用时自动解冻放行（DoL 全局开关）。 */
    public static final String KEY_LINK_THAW = "link_thaw_enabled";
    /** 网页免解链启动后的自动回冻延时秒数：-1 = 不回冻（默认），0 = 立即，1-300 = 秒。 */
    public static final String KEY_LINK_REFREEZE = "link_refreeze_seconds";
    /** 无感跳转唤醒：应用间 Activity 跳转（如购物拉起支付）自动临时解冻目标，退后台自动回冻。 */
    public static final String KEY_JUMP_THAW = "jump_thaw_enabled";
    /** 无感跳转唤醒的回冻延时秒数：-1 = 不回冻，0 = 立即，1-300 = 秒（默认 120）。 */
    public static final String KEY_JUMP_REFREEZE = "jump_refreeze_seconds";
    /** RootFlash / Shizuku 的「无感跳转 / 免解中转」回冻延时秒数：-1 = 不回冻，0 = 立即，1-300 = 秒。 */
    /** 快捷方式免解打开：桌面图标 / 磁贴拉起冻结应用时由 hook 接手解冻，用毕按延时回冻。 */
    public static final String KEY_SHORTCUT_THAW = "shortcut_thaw_enabled";
    /**
     * 快捷方式（桌面图标 / 磁贴）打开冻结应用后的自动回冻：-1 = 不回冻，0 = 立即
     * （退到后台才冻回去），1-300 = 秒。默认「立即」，用完就把应用收回去。
     */
    public static final String KEY_SHORTCUT_REFREEZE = "shortcut_refreeze_seconds";
    public static final int SHORTCUT_REFREEZE_DEFAULT = 0;
    /** RootFlash / Shizuku 的快捷方式免解打开（仅凚创建的中转快捷方式 / 磁贴）。 */
    /** RootFlash / Shizuku 快捷方式打开后的自动回冻延时：-1 / 0 / 1-300 秒。 */
    /** 冻结方式：保留桌面图标（转暂停）。划卡/锁屏也必须跟着用 suspend，否则直接停用会让图标消失。 */
    public static final String KEY_KEEP_ICON = com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON;
    /** 在桌面显示：关闭后冻结中的列表应用从桌面查询里滤掉（LSPosed hook 桌面）。 */
    public static final String KEY_LAUNCHER_SHOW = "launcher_show_enabled";
    /** 桌面始终显示冻结应用按分组执行时勾选的分组；null = 未设置（全部应用）。 */
    public static final String KEY_LAUNCHER_SHOW_TAGS = "launcher_show_tags";
    /** 禁止系统唤起冻结通知：冻结应用期间拦截系统推送/应用自身通知（LSPosed hook 通知服务）。 */
    public static final String KEY_BLOCK_FROZEN_NOTIFY = "block_frozen_notify_enabled";
    /** 即停Lite：进程级冻结方式（v1/v2/kill/api），空 = 未开启；只作用于列表里未冻结的应用。 */
    /** 即停Lite 自己的分组过滤（与划卡/锁屏/后台互不影响）。 */
    /** 不执行即停的应用（实例键）：即使命中名单与分组，也不做即停冻结。 */
    /** 执行即停的系统应用（实例键）：默认系统应用不即停，勾选后放行。 */
    public static final int LOCK_DELAY_MAX = 300;
    /** 默认「立即冻结」 */
    public static final int LOCK_DELAY_DEFAULT = 0;
    /** 回冻延时：-1 = 不回冻（滑块最右档），0 = 立即，1-300 = 秒。 */
    public static final int REFREEZE_NEVER = -1;
    public static final int JUMP_REFREEZE_DEFAULT = REFREEZE_NEVER;
    public static final int LINK_REFREEZE_DEFAULT = REFREEZE_NEVER;
    /** 设置页探测 LSPosed 模块是否在线：发 ping，模块在 system_server 回 pong */
    public static final String KEY_PKGS = "pkgs";
    public static final String KEY_TABS = "tabs";
    public static final String KEY_APP_TABS = "app_tabs";

    public static final String CONFIG_PATH = "/data/system/jin_freeze_list.json";
    static final String TAB_USER = "user";
    static final String TAB_SYSTEM = "system";

    // ---------------- 偏好 ----------------

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    public static boolean lockEnabled(Context context) {
        return prefs(context).getBoolean(KEY_LOCK_ENABLED, false);
    }

    public static void setLockEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_LOCK_ENABLED, on).apply();
    }

    /** 锁屏后延时秒数：0 表示立即冻结，范围 0-300。 */
    public static int lockDelaySeconds(Context context) {
        int value = prefs(context).getInt(KEY_LOCK_DELAY, LOCK_DELAY_DEFAULT);
        return Math.max(0, Math.min(LOCK_DELAY_MAX, value));
    }

    public static void setLockDelaySeconds(Context context, int seconds) {
        int value = Math.max(0, Math.min(LOCK_DELAY_MAX, seconds));
        prefs(context).edit().putInt(KEY_LOCK_DELAY, value).apply();
    }

    /** 解锁后解冻：默认关。 */
    public static boolean lockUnfreezeEnabled(Context context) {
        return prefs(context).getBoolean(KEY_LOCK_UNFREEZE_ENABLED, false);
    }

    public static void setLockUnfreezeEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_LOCK_UNFREEZE_ENABLED, on).apply();
    }

    /** 解锁后延时秒数：0 表示立即解冻，范围 0-300。 */
    public static int lockUnfreezeDelaySeconds(Context context) {
        int value = prefs(context).getInt(KEY_LOCK_UNFREEZE_DELAY, LOCK_DELAY_DEFAULT);
        return Math.max(0, Math.min(LOCK_DELAY_MAX, value));
    }

    public static void setLockUnfreezeDelaySeconds(Context context, int seconds) {
        int value = Math.max(0, Math.min(LOCK_DELAY_MAX, seconds));
        prefs(context).edit().putInt(KEY_LOCK_UNFREEZE_DELAY, value).apply();
    }

    /** 解锁解禁直接沿用锁屏压制名单，不再单独维护分组。 */
    public static Set<String> lockUnfreezeSelectedTags(Context context) {
        return lockSelectedTags(context);
    }

    /** 锁屏冻结的分组过滤；null = 从未改过，按「全选」处理。 */
    public static Set<String> lockSelectedTags(Context context) {
        if (!prefs(context).contains(KEY_LOCK_TAGS)) {
            return null;
        }
        Set<String> raw = prefs(context).getStringSet(KEY_LOCK_TAGS, null);
        return raw == null ? null : new HashSet<>(raw);
    }

    public static void setLockSelectedTags(Context context, Set<String> ids) {
        prefs(context).edit().putStringSet(KEY_LOCK_TAGS, new HashSet<>(ids)).apply();
    }

    /** 应用回后台定时冻结（测试）：默认关。 */
    public static boolean bgFreezeEnabled(Context context) {
        return prefs(context).getBoolean(KEY_BG_ENABLED, false);
    }

    public static void setBgFreezeEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_BG_ENABLED, on).apply();
    }

    /** 退到后台后的延时秒数：0 表示立即冻结，范围 0-300。 */
    public static int bgDelaySeconds(Context context) {
        int value = prefs(context).getInt(KEY_BG_DELAY, 0);
        return Math.max(0, Math.min(LOCK_DELAY_MAX, value));
    }

    public static void setBgDelaySeconds(Context context, int seconds) {
        int value = Math.max(0, Math.min(LOCK_DELAY_MAX, seconds));
        prefs(context).edit().putInt(KEY_BG_DELAY, value).apply();
    }

    /** 应用回后台定时冻结的分组过滤；null = 从未改过，按「全选」处理。 */
    public static Set<String> bgSelectedTags(Context context) {
        if (!prefs(context).contains(KEY_BG_TAGS)) {
            return null;
        }
        Set<String> raw = prefs(context).getStringSet(KEY_BG_TAGS, null);
        return raw == null ? null : new HashSet<>(raw);
    }

    public static void setBgSelectedTags(Context context, Set<String> ids) {
        prefs(context).edit().putStringSet(KEY_BG_TAGS, new HashSet<>(ids)).apply();
    }

    /** 静默打开置灰图标：默认关。 */
    public static boolean silentOpenEnabled(Context context) {
        return prefs(context).getBoolean(KEY_SILENT_OPEN, false);
    }

    public static void setSilentOpenEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_SILENT_OPEN, on).apply();
    }

    /** 网页免解链启动：默认关。打开后任意来源（网页链接、scheme、推送、分享等）
     * 启动冻结应用都会先解冻再放行，全局生效，不需要逐应用适配。 */
    public static boolean linkThawEnabled(Context context) {
        return prefs(context).getBoolean(KEY_LINK_THAW, false);
    }

    public static void setLinkThawEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_LINK_THAW, on).apply();
    }

    /** 回冻延时钳制：-1 不回冻 / 0 立即 / 1-300 秒。 */

    /** 网页免解链启动后的回冻延时：-1=不回冻（默认），0=立即，1-300=秒。 */
    private static int clampRefreeze(int value) {
        if (value < 0) {
            return -1;
        }
        return Math.min(300, value);
    }

    public static int linkRefreezeSeconds(Context context) {
        return clampRefreeze(prefs(context).getInt(KEY_LINK_REFREEZE, LINK_REFREEZE_DEFAULT));
    }

    public static void setLinkRefreezeSeconds(Context context, int seconds) {
        prefs(context).edit().putInt(KEY_LINK_REFREEZE, clampRefreeze(seconds)).apply();
    }

    /** 无感跳转唤醒：默认关。应用间跳转拉起冻结应用时临时解冻，退后台自动回冻。 */
    public static boolean jumpThawEnabled(Context context) {
        return prefs(context).getBoolean(KEY_JUMP_THAW, false);
    }

    public static void setJumpThawEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_JUMP_THAW, on).apply();
    }

    /** 无感跳转唤醒的回冻延时：-1=不回冻，0=立即，1-300=秒（默认 120）。 */
    public static int jumpRefreezeSeconds(Context context) {
        return clampRefreeze(prefs(context).getInt(KEY_JUMP_REFREEZE, JUMP_REFREEZE_DEFAULT));
    }

    public static void setJumpRefreezeSeconds(Context context, int seconds) {
        prefs(context).edit().putInt(KEY_JUMP_REFREEZE, clampRefreeze(seconds)).apply();
    }

    /** RootFlash / Shizuku 无感跳转、免解中转的回冻延时：-1=不回冻，0=立即，1-300=秒（默认 2 秒）。 */

    /** RootFlash / Shizuku 无感跳转总开关：默认关，开=全部冻结应用可跳转，关=关闭。 */




    /** 网页免解与无感跳转是否开启：网页免解 / 无感跳转 / 快捷方式免解任意一个旧开关为开即视为开。 */
    public static boolean autoJumpThawEnabled(Context context) {
        return linkThawEnabled(context) || jumpThawEnabled(context) || shortcutThawEnabled(context);
    }

    /** 网页免解与无感跳转统一回冻延时：优先沿用已开启通道的原延时，默认 120 秒。 */
    public static int autoJumpRefreezeSeconds(Context context) {
        if (linkThawEnabled(context)) {
            return linkRefreezeSeconds(context);
        }
        if (jumpThawEnabled(context)) {
            return jumpRefreezeSeconds(context);
        }
        return shortcutRefreezeSeconds(context);
    }

    public static boolean shortcutThawEnabled(Context context) {
        return prefs(context).getBoolean(KEY_SHORTCUT_THAW, false);
    }

    public static void setShortcutThawEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_SHORTCUT_THAW, on).apply();
    }

    /** 快捷方式启动后的回冻延时：-1=不回冻，0=立即，1-300=秒。 */
    public static int shortcutRefreezeSeconds(Context context) {
        return clampRefreeze(prefs(context).getInt(
                KEY_SHORTCUT_REFREEZE, SHORTCUT_REFREEZE_DEFAULT));
    }

    public static void setShortcutRefreezeSeconds(Context context, int seconds) {
        prefs(context).edit().putInt(KEY_SHORTCUT_REFREEZE, clampRefreeze(seconds)).apply();
    }

    /** RootFlash / Shizuku 快捷方式免解：已并入无感跳转，沿用 relayJumpEnabled。 */




    /** 保留桌面图标（转暂停）：划卡/锁屏冻结也要走 suspend，与列表的冻结方式保持一致。 */
    public static boolean keepLauncherIcon(Context context) {
        return prefs(context).getBoolean(KEY_KEEP_ICON, false);
    }

    /** 在桌面显示：默认关（冻结中的应用对桌面隐藏，与冻结管家口径一致），打开后桌面显示冻结应用图标。 */
    public static boolean launcherShowEnabled(Context context) {
        return prefs(context).getBoolean(KEY_LAUNCHER_SHOW, false);
    }

    public static void setLauncherShowEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_LAUNCHER_SHOW, on).apply();
    }

    /** 桌面始终显示冻结应用的分组过滤；null = 从未改过，按「全选」处理。 */
    public static Set<String> launcherShowSelectedTags(Context context) {
        if (!prefs(context).contains(KEY_LAUNCHER_SHOW_TAGS)) {
            return null;
        }
        Set<String> raw = prefs(context).getStringSet(KEY_LAUNCHER_SHOW_TAGS, null);
        return raw == null ? null : new HashSet<>(raw);
    }

    public static void setLauncherShowSelectedTags(Context context, Set<String> ids) {
        prefs(context).edit().putStringSet(KEY_LAUNCHER_SHOW_TAGS, new HashSet<>(ids)).apply();
    }

    /** 禁止系统唤起冻结通知：冻结应用期间拦截系统推送/应用自身通知。 */
    public static boolean blockFrozenNotifyEnabled(Context context) {
        return prefs(context).getBoolean(KEY_BLOCK_FROZEN_NOTIFY, false);
    }

    public static void setBlockFrozenNotifyEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_BLOCK_FROZEN_NOTIFY, on).apply();
    }

    



    



    



    



    /** null = 用户从未改过勾选，按「全选」处理（与默认全勾选一致）。 */
    public static Set<String> selectedTags(Context context) {
        if (!prefs(context).contains(KEY_TAGS)) {
            return null;
        }
        Set<String> raw = prefs(context).getStringSet(KEY_TAGS, null);
        return raw == null ? null : new HashSet<>(raw);
    }

    public static void setSelectedTags(Context context, Set<String> ids) {
        prefs(context).edit().putStringSet(KEY_TAGS, new HashSet<>(ids)).apply();
    }

}
