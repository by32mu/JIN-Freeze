package com.jin.freeze.core;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.jin.freeze.JinApp;

/**
 * 划卡冻结（LSPosed 模块）的应用侧实现。
 *
 * system_server 读不到凚 的私有目录，所以开关、名单、分组勾选都由凚 在 root 通道下
 * 写成系统可读的一份 JSON：/data/system/jin_freeze_list.json（system:system, 644，
 * 先写 .tmp 再 mv 原子替换）。hook 侧只按 mtime + 长度的 stamp 变化重读。
 */
public final class SwipeFreeze {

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
    public static final String KEY_RELAY_REFREEZE = "relay_refreeze_seconds";
    public static final int RELAY_REFREEZE_DEFAULT = 2;
    /** 快捷方式免解打开：桌面图标 / 磁贴拉起冻结应用时由 hook 接手解冻，用毕按延时回冻。 */
    public static final String KEY_SHORTCUT_THAW = "shortcut_thaw_enabled";
    /**
     * 快捷方式（桌面图标 / 磁贴）打开冻结应用后的自动回冻：-1 = 不回冻，0 = 立即
     * （退到后台才冻回去），1-300 = 秒。默认「立即」，用完就把应用收回去。
     */
    public static final String KEY_SHORTCUT_REFREEZE = "shortcut_refreeze_seconds";
    public static final int SHORTCUT_REFREEZE_DEFAULT = 0;
    /** RootFlash / Shizuku 的快捷方式免解打开（仅凚创建的中转快捷方式 / 磁贴）。 */
    public static final String KEY_LITE_SHORTCUT_THAW = "lite_shortcut_thaw_enabled";
    /** RootFlash / Shizuku 快捷方式打开后的自动回冻延时：-1 / 0 / 1-300 秒。 */
    public static final String KEY_LITE_SHORTCUT_REFREEZE = "lite_shortcut_refreeze_seconds";
    /** 冻结方式：保留桌面图标（转暂停）。划卡/锁屏也必须跟着用 suspend，否则直接停用会让图标消失。 */
    public static final String KEY_KEEP_ICON = "keep_launcher_icon";
    /** 在桌面显示：关闭后冻结中的列表应用从桌面查询里滤掉（LSPosed hook 桌面）。 */
    public static final String KEY_LAUNCHER_SHOW = "launcher_show_enabled";
    /** 即停Lite：进程级冻结方式（v1/v2/kill/api），空 = 未开启；只作用于列表里未冻结的应用。 */
    public static final String KEY_TOMB_MODE = "tomb_mode";
    /** 极客专属开关切换普通模式时的记忆（JSON：键 -> 原值），切回极客恢复后清空。 */
    public static final String KEY_GEEK_ONLY_BACKUP = "geek_only_backup";
    /** 即停Lite 自己的分组过滤（与划卡/锁屏/后台互不影响）。 */
    public static final String KEY_TOMB_TAGS = "tomb_tags";
    /** 不执行即停的应用（实例键）：即使命中名单与分组，也不做即停冻结。 */
    public static final String KEY_TOMB_EXEMPT = "tomb_exempt";
    /** 执行即停的系统应用（实例键）：默认系统应用不即停，勾选后放行。 */
    public static final String KEY_TOMB_SYSTEM = "tomb_sys";
    public static final int LOCK_DELAY_MAX = 300;
    /** 默认「立即冻结」 */
    public static final int LOCK_DELAY_DEFAULT = 0;
    /** 回冻延时：-1 = 不回冻（滑块最右档），0 = 立即，1-300 = 秒。 */
    public static final int REFREEZE_NEVER = -1;
    public static final int JUMP_REFREEZE_DEFAULT = REFREEZE_NEVER;
    public static final int LINK_REFREEZE_DEFAULT = REFREEZE_NEVER;
    /** 设置页探测 LSPosed 模块是否在线：发 ping，模块在 system_server 回 pong */
    public static final String ACTION_STATUS_PING = "com.jin.freeze.action.STATUS_PING";
    public static final String ACTION_STATUS_PONG = "com.jin.freeze.action.STATUS_PONG";
    /** ping 里的附加项：请求模块清掉该应用的解冻计数（「忽略且重新测算」）。 */
    public static final String EXTRA_THAW_CLEAR_KEY = "thaw_clear_key";
    public static final String KEY_PKGS = "pkgs";
    public static final String KEY_TABS = "tabs";
    public static final String KEY_APP_TABS = "app_tabs";

    public static final String CONFIG_PATH = "/data/system/jin_freeze_list.json";
    private static final String HEARTBEAT_PATH = "/data/system/jin_freeze_hb";
    /** 新版 system_server 模块（带 ScheduleHook）启动/刷新时写的能力心跳。 */
    private static final String SCHED_HEARTBEAT_PATH = "/data/system/jin_freeze_sched";
    private static final String REFREEZE_UPDATE_HEARTBEAT_PATH = "/data/system/jin_freeze_refreeze";
    private static final String TAB_USER = "user";
    private static final String TAB_SYSTEM = "system";

    /** 分组：id 稳定，name 只用于显示（改名不会影响已勾选的过滤）。 */
    public static final class Tag {
        public final String id;
        public final String name;

        Tag(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static volatile String lastWritten;

    private SwipeFreeze() {
    }

    // ---------------- 偏好 ----------------

    private static SharedPreferences prefs(Context context) {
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

    // ---------------- 极客模式专属开关联动（2026-12-07） ----------------
    // 口径（用户要求）：切普通模式时，LSPosed/Shizuku 特权区的极客专属开关
    // 立即实际关闭（不只是藏入口），原状态记在 KEY_GEEK_ONLY_BACKUP；
    // 切回极客模式按记忆原样恢复。快面板的条目隐藏走既有 quickPanel 口径，
    // 与这里互不影响；关联应用、冻结暂停互转是纯界面功能，不参与联动。

    /** 切普通模式：记录当前开着的极客专属开关并实际关闭。已有记忆时跳过
     * （普通模式内重复切换不覆盖记忆）；全关着时不留记忆。 */
    public static void suspendGeekOnlyToggles(Context context) {
        SharedPreferences sp = prefs(context);
        if (!sp.getString(KEY_GEEK_ONLY_BACKUP, "").isEmpty()) {
            return;
        }
        org.json.JSONObject backup = new org.json.JSONObject();
        try {
            if (enabled(context)) {
                backup.put(KEY_ENABLED, true);
            }
            if (lockEnabled(context)) {
                backup.put(KEY_LOCK_ENABLED, true);
            }
            if (bgFreezeEnabled(context)) {
                backup.put(KEY_BG_ENABLED, true);
            }
            String tomb = tombMode(context);
            if (!tomb.isEmpty()) {
                backup.put(KEY_TOMB_MODE, tomb);
            }
            if (launcherShowEnabled(context)) {
                backup.put(KEY_LAUNCHER_SHOW, true);
            }
            if (silentOpenEnabled(context)) {
                backup.put(KEY_SILENT_OPEN, true);
            }
            if (linkThawEnabled(context)) {
                backup.put(KEY_LINK_THAW, true);
            }
            if (jumpThawEnabled(context)) {
                backup.put(KEY_JUMP_THAW, true);
            }
                        if (ShizukuLite.enabled(context)) {
                backup.put(ShizukuLite.KEY_SWIPE, true);
            }
            if (ShizukuLite.lockEnabled(context)) {
                backup.put(ShizukuLite.KEY_LOCK, true);
            }
            if (ShizukuLite.bgEnabled(context)) {
                backup.put(ShizukuLite.KEY_BG, true);
            }
        } catch (Exception ignored) {
        }
        if (backup.length() == 0) {
            return;
        }
        sp.edit()
                .putString(KEY_GEEK_ONLY_BACKUP, backup.toString())
                .putBoolean(KEY_ENABLED, false)
                .putBoolean(KEY_LOCK_ENABLED, false)
                .putBoolean(KEY_BG_ENABLED, false)
                .putString(KEY_TOMB_MODE, "")
                .putBoolean(KEY_LAUNCHER_SHOW, false)
                .putBoolean(KEY_SILENT_OPEN, false)
                .putBoolean(KEY_LINK_THAW, false)
                .putBoolean(KEY_JUMP_THAW, false)
                .apply();
        ShizukuLite.setEnabled(context, false);
        ShizukuLite.setLockEnabled(context, false);
        ShizukuLite.setBgEnabled(context, false);
    }

    /** 切回极客模式：按 KEY_GEEK_ONLY_BACKUP 原样恢复极客专属开关，然后清空记忆。 */
    public static void restoreGeekOnlyToggles(Context context) {
        SharedPreferences sp = prefs(context);
        String raw = sp.getString(KEY_GEEK_ONLY_BACKUP, "");
        if (raw.isEmpty()) {
            return;
        }
        boolean szChanged = false;
        try {
            org.json.JSONObject backup = new org.json.JSONObject(raw);
            SharedPreferences.Editor ed = sp.edit();
            if (backup.has(KEY_ENABLED)) {
                ed.putBoolean(KEY_ENABLED, backup.getBoolean(KEY_ENABLED));
            }
            if (backup.has(KEY_LOCK_ENABLED)) {
                ed.putBoolean(KEY_LOCK_ENABLED, backup.getBoolean(KEY_LOCK_ENABLED));
            }
            if (backup.has(KEY_BG_ENABLED)) {
                ed.putBoolean(KEY_BG_ENABLED, backup.getBoolean(KEY_BG_ENABLED));
            }
            if (backup.has(KEY_TOMB_MODE)) {
                ed.putString(KEY_TOMB_MODE, backup.getString(KEY_TOMB_MODE));
            }
            if (backup.has(KEY_LAUNCHER_SHOW)) {
                ed.putBoolean(KEY_LAUNCHER_SHOW, backup.getBoolean(KEY_LAUNCHER_SHOW));
            }
            if (backup.has(KEY_SILENT_OPEN)) {
                ed.putBoolean(KEY_SILENT_OPEN, backup.getBoolean(KEY_SILENT_OPEN));
            }
            if (backup.has(KEY_LINK_THAW)) {
                ed.putBoolean(KEY_LINK_THAW, backup.getBoolean(KEY_LINK_THAW));
            }
            if (backup.has(KEY_JUMP_THAW)) {
                ed.putBoolean(KEY_JUMP_THAW, backup.getBoolean(KEY_JUMP_THAW));
            }
                        if (backup.has(ShizukuLite.KEY_SWIPE)) {
                ShizukuLite.setEnabled(context, backup.getBoolean(ShizukuLite.KEY_SWIPE));
                szChanged = true;
            }
            if (backup.has(ShizukuLite.KEY_LOCK)) {
                ShizukuLite.setLockEnabled(context, backup.getBoolean(ShizukuLite.KEY_LOCK));
                szChanged = true;
            }
            if (backup.has(ShizukuLite.KEY_BG)) {
                ShizukuLite.setBgEnabled(context, backup.getBoolean(ShizukuLite.KEY_BG));
                szChanged = true;
            }
            ed.remove(KEY_GEEK_ONLY_BACKUP).apply();
        } catch (Exception e) {
            // 记忆坏了就丢弃，不留悬挂状态
            sp.edit().remove(KEY_GEEK_ONLY_BACKUP).apply();
        }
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
    private static int clampRefreeze(int value) {
        return value < 0 ? REFREEZE_NEVER : Math.min(LOCK_DELAY_MAX, value);
    }

    /** 网页免解链启动后的回冻延时：-1=不回冻（默认），0=立即，1-300=秒。 */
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
    public static int relayRefreezeSeconds(Context context) {
        return clampRefreeze(prefs(context).getInt(KEY_RELAY_REFREEZE, RELAY_REFREEZE_DEFAULT));
    }

    /** RootFlash / Shizuku 无感跳转总开关：默认关，开=全部冻结应用可跳转，关=关闭。 */
    public static final String KEY_RELAY_JUMP = "relay_jump_enabled";

    public static boolean relayJumpEnabled(Context context) {
        android.content.SharedPreferences p = prefs(context);
        // 快捷方式免解已并入无感跳转：旧版只开了快捷方式的用户迁移到 relay_jump_enabled。
        return p.contains(KEY_RELAY_JUMP)
                ? p.getBoolean(KEY_RELAY_JUMP, false)
                : p.getBoolean(KEY_LITE_SHORTCUT_THAW, false);
    }

    public static void setRelayJumpEnabled(Context context, boolean on) {
        prefs(context).edit()
                .putBoolean(KEY_RELAY_JUMP, on)
                .putBoolean(KEY_LITE_SHORTCUT_THAW, on)
                .apply();
    }

    public static void setRelayRefreezeSeconds(Context context, int seconds) {
        prefs(context).edit()
                .putInt(KEY_RELAY_REFREEZE, clampRefreeze(seconds))
                .putInt(KEY_LITE_SHORTCUT_REFREEZE, clampRefreeze(seconds))
                .apply();
    }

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
    public static boolean liteShortcutThawEnabled(Context context) {
        return relayJumpEnabled(context);
    }

    public static void setLiteShortcutThawEnabled(Context context, boolean on) {
        setRelayJumpEnabled(context, on);
    }

    /** RootFlash / Shizuku 快捷方式回冻延时：已并入无感跳转，跟随 relayRefreezeSeconds。 */
    public static int liteShortcutRefreezeSeconds(Context context) {
        return relayRefreezeSeconds(context);
    }

    public static void setLiteShortcutRefreezeSeconds(Context context, int seconds) {
        setRelayRefreezeSeconds(context, seconds);
    }

    /**
     * 通知 RootFlash / Shizuku 常驻进程：某个冻结应用刚由凚的快捷方式 / 磁贴中转解冻并启动，
     * 交给它按「快捷方式回冻」延时托管；目标退到后台后再自动回冻。
     */
    public static void notifyShortcutThawed(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String safe = pkg.replaceAll("[^A-Za-z0-9._@-]", "");
        if (safe.isEmpty()) {
            return;
        }
        // root 模式两条路径都能写；Shizuku 模式只能写 /data/local/tmp，写失败静默忽略。
        PrivShell.exec("mkdir -p /data/system/jin_fast /data/local/tmp/jin_lite 2>/dev/null; "
                + "(echo " + safe + " > /data/system/jin_fast/shortcut_req) 2>/dev/null; "
                + "(echo " + safe + " > /data/local/tmp/jin_lite/shortcut_req) 2>/dev/null", 5);
    }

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

    /** 即停Lite：进程级冻结方式，空字符串 = 未开启。 */
    public static String tombMode(Context context) {
        String mode = prefs(context).getString(KEY_TOMB_MODE, "");
        if (mode == null) {
            return "";
        }
        mode = mode.trim();
        if ("v1".equals(mode) || "v2".equals(mode) || "kill".equals(mode) || "api".equals(mode)) {
            return mode;
        }
        return "";
    }

    public static void setTombMode(Context context, String mode) {
        String value = mode == null ? "" : mode.trim();
        if (!"v1".equals(value) && !"v2".equals(value)
                && !"kill".equals(value) && !"api".equals(value)) {
            value = "";
        }
        prefs(context).edit().putString(KEY_TOMB_MODE, value).apply();
    }

    /** 即停Lite 的分组过滤；null = 从未改过，按「全选」处理。 */
    public static Set<String> tombSelectedTags(Context context) {
        if (!prefs(context).contains(KEY_TOMB_TAGS)) {
            return null;
        }
        Set<String> raw = prefs(context).getStringSet(KEY_TOMB_TAGS, null);
        return raw == null ? null : new HashSet<>(raw);
    }

    public static void setTombSelectedTags(Context context, Set<String> ids) {
        prefs(context).edit().putStringSet(KEY_TOMB_TAGS, new HashSet<>(ids)).apply();
    }

    /** 不执行即停的应用（实例键）；默认空集合。 */
    public static Set<String> tombExemptKeys(Context context) {
        Set<String> raw = prefs(context).getStringSet(KEY_TOMB_EXEMPT, null);
        return raw == null ? new HashSet<>() : new HashSet<>(raw);
    }

    public static void setTombExemptKeys(Context context, Set<String> keys) {
        Set<String> value = keys == null ? new HashSet<>() : new HashSet<>(keys);
        prefs(context).edit().putStringSet(KEY_TOMB_EXEMPT, value).apply();
    }

    /** 执行即停的系统应用（实例键）；默认空集合，即系统应用不参与即停。 */
    public static Set<String> tombSystemKeys(Context context) {
        Set<String> raw = prefs(context).getStringSet(KEY_TOMB_SYSTEM, null);
        return raw == null ? new HashSet<>() : new HashSet<>(raw);
    }

    public static void setTombSystemKeys(Context context, Set<String> keys) {
        Set<String> value = keys == null ? new HashSet<>() : new HashSet<>(keys);
        prefs(context).edit().putStringSet(KEY_TOMB_SYSTEM, value).apply();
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

    public static boolean hasRoot() {
        return PrivShell.mode() == PrivShell.Mode.ROOT;
    }

    // ---------------- 分组 ----------------

    private static List<Tag> allTabs(Context context) {
        List<Tag> tabs = new ArrayList<>();
        String raw = prefs(context).getString(KEY_TABS, "");
        if (!raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) {
                        continue;
                    }
                    String id = o.optString("id", "");
                    String name = o.optString("name", "");
                    if (!id.isEmpty() && !name.isEmpty() && !containsTab(tabs, id)) {
                        tabs.add(new Tag(id, name));
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (!containsTab(tabs, TAB_USER)) {
            tabs.add(0, new Tag(TAB_USER, "用户应用"));
        }
        if (!containsTab(tabs, TAB_SYSTEM)) {
            tabs.add(Math.min(1, tabs.size()), new Tag(TAB_SYSTEM, "系统应用"));
        }
        return tabs;
    }

    private static boolean containsTab(List<Tag> tabs, String id) {
        for (Tag t : tabs) {
            if (t.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Set<String>> appTabMap(Context context) {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        String raw = prefs(context).getString(KEY_APP_TABS, "");
        if (raw.isEmpty()) {
            return map;
        }
        try {
            JSONObject o = new JSONObject(raw);
            JSONArray names = o.names();
            if (names == null) {
                return map;
            }
            for (int i = 0; i < names.length(); i++) {
                String pkg = names.optString(i, "");
                if (pkg.isEmpty()) {
                    continue;
                }
                Set<String> tabs = new LinkedHashSet<>();
                // 新版本存数组（一个应用可属于多个分组），旧版本存单个字符串
                Object v = o.opt(pkg);
                if (v instanceof JSONArray) {
                    JSONArray arr = (JSONArray) v;
                    for (int k = 0; k < arr.length(); k++) {
                        String tab = arr.optString(k, "");
                        if (!tab.isEmpty()) {
                            tabs.add(tab);
                        }
                    }
                } else if (v instanceof String && !((String) v).isEmpty()) {
                    tabs.add((String) v);
                }
                if (!tabs.isEmpty()) {
                    map.put(pkg, tabs);
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    /** 凚 的全部分组（「按分组冻结」勾选界面用），默认全选。 */
    public static List<Tag> allTags(Context context) {
        return allTabs(context);
    }

    /** 名单键可能带「@用户」后缀；只在取包名信息（图标/系统应用判断）时使用，写配置时保留原键。 */
    private static String packagePart(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    private static boolean isSystemApp(Context context, String pkg) {
        try {
            return (context.getPackageManager().getApplicationInfo(pkg, 0).flags
                    & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------- 名单文件 ----------------

    /** 按当前偏好生成配置文件内容；格式与 hook 侧 JinHookConfig 一一对应。 */
    public static String buildConfig(Context context) {
        // 名单按实例键存储（主用户 com.xxx、分身 com.xxx@999），配置也原样写实例键：
        // hook 侧按 @ 拆出 userId 按实例冻结，避免分身在名单里却把主用户同名应用冻掉
        Set<String> raw = prefs(context).getStringSet(KEY_PKGS, new HashSet<>());
        Map<String, Set<String>> mapping = appTabMap(context);
        List<Tag> tabs = allTabs(context);
        Map<String, String> labels = new LinkedHashMap<>();
        for (Tag tag : tabs) {
            labels.put(tag.id, tag.name);
        }
        Set<String> pkgs = new TreeSet<>();
        Map<String, Set<String>> tags = new LinkedHashMap<>();
        for (String key : new TreeSet<>(raw)) {
            if (key.isEmpty() || !pkgs.add(key)) {
                continue;
            }
            String pkg = packagePart(key);
            Set<String> mapped = mapping.get(key);
            if (mapped == null) {
                mapped = mapping.get(pkg);
            }
            // 一个应用可能同时属于多个分组，全部带上；没有归属或分组已被删时落回内置分组
            Set<String> set = new HashSet<>();
            if (mapped != null) {
                for (String tab : mapped) {
                    if (containsTab(tabs, tab)) {
                        set.add(tab);
                    }
                }
            }
            if (set.isEmpty()) {
                set.add(isSystemApp(context, pkg) ? TAB_SYSTEM : TAB_USER);
            }
            tags.put(key, set);
        }
        Set<String> selected = selectedTags(context);
        Set<String> lockSelected = lockSelectedTags(context);
        Set<String> lockUnfreezeSelected = lockUnfreezeSelectedTags(context);
        Set<String> bgSelected = bgSelectedTags(context);
        Set<String> tombSelected = tombSelectedTags(context);
        Set<String> tombExempt = tombExemptKeys(context);
        Set<String> tombSystem = tombSystemKeys(context);

        // 白名单里的实例任何冻结通道都不冻：按实例键精确剔除，主用户与分身互不牵连
        Set<String> white = Whitelist.enabled(context)
                ? context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet("freeze_whitelist", null)
                : null;
        if (white != null && !white.isEmpty()) {
            pkgs.removeAll(white);
        }
        // 不再剔除「普通模式系统保护」应用：普通模式与极客模式的 hook 名单口径一致，
        // 名单里的系统应用照样参与划卡/锁屏/后台定时冻结（2026-12-09 用户要求取消该机制）

        JSONObject root = new JSONObject();
        try {
            root.put("version", 2);
            root.put("enabled", enabled(context));
            // 锁屏冻结独立开关与延时（秒），hook 侧锁屏时读取
            root.put("lock_enabled", lockEnabled(context));
            root.put("lock_delay", lockDelaySeconds(context));
            // 解锁后解冻：只恢复本次锁屏压制新冻住的应用
            root.put("lock_unfreeze", lockUnfreezeEnabled(context));
            root.put("lock_unfreeze_delay", lockUnfreezeDelaySeconds(context));
            // 应用回后台定时冻结（测试）：退到后台后按秒数暂停
            root.put("bg_enabled", bgFreezeEnabled(context));
            root.put("bg_delay", bgDelaySeconds(context));
                        // 活体解冻：hook 侧拦截 startActivity，点图标先把冻结应用解冻再放行
            // 静默打开置灰图标：真正取消暂停后静默打开
            root.put("silent_open", silentOpenEnabled(context));
            // 网页免解与无感跳转（含快捷方式/磁贴）：三方已合并为单一开关，统一写入三个键兼容旧配置与 hook。
            boolean autoJumpOn = autoJumpThawEnabled(context);
            int autoJumpRefreeze = autoJumpRefreezeSeconds(context);
            root.put("link_thaw", autoJumpOn);
            root.put("link_refreeze", autoJumpRefreeze);
            root.put("jump_thaw", autoJumpOn);
            root.put("jump_refreeze", autoJumpRefreeze);
            root.put("shortcut_thaw", autoJumpOn);
            root.put("shortcut_refreeze", autoJumpRefreeze);
            // 免解中继：应用间显式组件跳转（如拼多多拉起支付宝支付页）由 system_server hook 解冻放行
            root.put("relay_enabled", RelayConfig.isEnabled(context));
            root.put("relay_jump_enabled", relayJumpEnabled(context));
            root.put("relay_exceptions", new JSONArray());
            // 保留桌面图标（转暂停）：划卡/锁屏冻结也必须用 suspend，不能 disable
            root.put("suspend", keepLauncherIcon(context));
            // 即停Lite：未冻结应用按该方式做进程级冻结（保留进程），空 = 不启用
            root.put("tomb_mode", tombMode(context));
            // 冻结保护：充电中 / 有通知时不冻结，hook 侧在每次冻结前同步判断
            root.put("protect_charging", FreezeProtect.chargingEnabled(context));
            root.put("protect_notify", FreezeProtect.notifyEnabled(context));
            root.put("protect_foreground", FreezeProtect.foregroundEnabled(context));
            root.put("protect_visible", FreezeProtect.visibleEnabled(context));
            root.put("protect_music", FreezeProtect.musicEnabled(context));
            root.put("protect_call", FreezeProtect.callEnabled(context));
            root.put("protect_ringtone", FreezeProtect.ringtoneEnabled(context));
            root.put("protect_recording", FreezeProtect.recordingEnabled(context));
            root.put("protect_camera", FreezeProtect.cameraEnabled(context));
            root.put("protect_vpn", FreezeProtect.vpnEnabled(context));
            root.put("protect_accessibility", FreezeProtect.accessibilityEnabled(context));
            root.put("protect_ime", FreezeProtect.imeEnabled(context));
            root.put("protect_autofill", FreezeProtect.autofillEnabled(context));
            // 在桌面显示：hook 侧据此把冻结中的列表应用从桌面查询里滤掉
            root.put("launcher_show", launcherShowEnabled(context));
            // 用户标记隐藏的实例键：划卡/锁屏遇到它们改走「隐藏」，不再做冻结。
            // 白名单里的隐藏项不写：白名单允许隐藏，但不允许冻结/重新隐藏（与列表一致）
            Set<String> hiddenKeys = new TreeSet<>(HideSupport.hiddenIntentKeys(context));
            if (white != null && !white.isEmpty()) {
                hiddenKeys.removeAll(white);
                Set<String> drop = new TreeSet<>();
                for (String key : hiddenKeys) {
                    if (white.contains(packagePart(key))) {
                        drop.add(key);
                    }
                }
                hiddenKeys.removeAll(drop);
            }
            root.put("hidden", new JSONArray(hiddenKeys));
            // 每应用冻结方式偏好：pause=暂停、freeze=停用冻结；锁屏/划卡/后台定时按它决定通道
            JSONObject styleObj = new JSONObject();
            for (java.util.Map.Entry<String, String> e : FreezeStyle.all(context).entrySet()) {
                styleObj.put(e.getKey(), e.getValue());
            }
            root.put("freeze_style", styleObj);
            root.put("packages", new JSONArray(pkgs));

            // 主副应用关联：桌面点主应用时（含「桌面始终显示冻结应用」下的图标启动），
            // hook 侧顺手把副应用一起解冻 —— 与从凚列表点开的联动保持一致
            JSONObject pairsObj = new JSONObject();
            for (Map.Entry<String, List<String>> e : CompanionPairs.active(context).entrySet()) {
                pairsObj.put(e.getKey(), new JSONArray(e.getValue()));
            }
            root.put("pairs", pairsObj);

            JSONObject tagsObj = new JSONObject();
            for (Map.Entry<String, Set<String>> e : tags.entrySet()) {
                tagsObj.put(e.getKey(), new JSONArray(e.getValue()));
            }
            root.put("tags", tagsObj);

            JSONObject labelsObj = new JSONObject();
            for (Map.Entry<String, String> e : labels.entrySet()) {
                labelsObj.put(e.getKey(), e.getValue());
            }
            root.put("labels", labelsObj);

            // 没写过勾选：不写 selected，hook 侧按「全选」处理
            if (selected != null) {
                root.put("selected", new JSONArray(selected));
            }
            if (lockSelected != null) {
                root.put("lock_tags", new JSONArray(lockSelected));
            }
            if (lockUnfreezeSelected != null) {
                root.put("lock_unfreeze_tags", new JSONArray(lockUnfreezeSelected));
            }
            if (bgSelected != null) {
                root.put("bg_tags", new JSONArray(bgSelected));
            }
            if (tombSelected != null) {
                root.put("tomb_tags", new JSONArray(tombSelected));
            }
            // 不执行即停的应用：与设置页、快面板共用同一份实例键
            root.put("tomb_exempt", new JSONArray(tombExempt));
            // 执行即停的系统应用：默认不带系统应用，勾选后 hook 侧放行
            root.put("tomb_sys", new JSONArray(tombSystem));
            // 计划任务（定时冻结/定时解冻）：LSPosed 通道由 system_server 里的 ScheduleHook 读取并排系统闹钟
            root.put("plans", PlanStore.hookJson(context));
            // 列表应用更新重新压制：LSPosed 通道由 system_server 里的 RefreezeUpdateHook 原生处理
            root.put("refreeze_on_update", PackageUpdateReceiver.isEnabled(context));
            root.put("refreeze_snapshot", PackageUpdateReceiver.snapshotJson(context));
        } catch (Exception ignored) {
        }
        return root.toString();
    }

    /** 后台同步，不阻塞 UI；非 root 直接跳过（Shizuku 是 uid 2000，写不进 /data/system）。 */
    public static void syncAsync(Context context) {
        Context app = context.getApplicationContext();
        // 独立 SYNC 队列：写 hook 配置、中继/极速守护同步在 Motorola 上可能耗时数秒，
        // 不能占 JinApp.IO，否则紧随其后的 reload() 会被堵住，底部冻结图标迟迟不刷新。
        JinApp.SYNC.execute(() -> {
            sync(app);
            // 冻结/解冻/开关变化后同步支付宝桥接别名：仅在免解中继开启且支付宝冻结时暴露。
            RelayConfig.sync(app);
            // Root极速通道：名单/分组/开关每次变化都无条件同步给 root 守护，
            // 不再看授权方式或 LSPosed 计划通道判定，避免 RootFlash 守护拿旧配置。
            try {
                RootFastLite.syncBlocking(app);
            } catch (Throwable ignored) {
            }
        });
        // 名单/分组/开关的任何变更都顺带推给 Shizuku 通道（未启用时内部直接跳过）
        ShizukuLite.syncAsync(app);
    }

    /**
     * 通知模块清掉某个应用的解冻统计（内存 + 落盘），用户选择「忽略且重新测算」时调用。
     * 复用已有的 ping 广播通道，模块在 system_server 收到后转给看门狗线程处理。
     */
    public static void clearThawStats(Context context, String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        Intent intent = new Intent(ACTION_STATUS_PING).setPackage("android");
        intent.putExtra(EXTRA_THAW_CLEAR_KEY, key);
        context.sendBroadcast(intent);
    }

    /**
     * 按勾选的分组解析出名单里的实例键（含下拉回退、白名单剔除、剔除凚自身）。
     * selected 为 null 时按「全选」处理，与设置页的默认勾选一致。
     */
    public static Set<String> packagesForTags(Context context, Set<String> selected) {
        Set<String> raw = prefs(context).getStringSet(KEY_PKGS, new HashSet<>());
        Map<String, Set<String>> mapping = appTabMap(context);
        List<Tag> tabs = allTabs(context);
        Set<String> picked = selected;
        if (picked == null) {
            picked = new HashSet<>();
            for (Tag t : tabs) {
                picked.add(t.id);
            }
        }
        Set<String> white = Whitelist.enabled(context)
                ? prefs(context).getStringSet("freeze_whitelist", null)
                : null;
        String self = context.getPackageName();
        Set<String> result = new HashSet<>();
        for (String key : raw) {
            if (key.isEmpty() || key.equals(self)) {
                continue;
            }
            if (white != null && white.contains(key)) {
                continue;
            }
            String pkg = packagePart(key);
            Set<String> mapped = mapping.get(key);
            if (mapped == null) {
                mapped = mapping.get(pkg);
            }
            Set<String> set = new HashSet<>();
            if (mapped != null) {
                for (String tab : mapped) {
                    if (containsTab(tabs, tab)) {
                        set.add(tab);
                    }
                }
            }
            if (set.isEmpty()) {
                set.add(isSystemApp(context, pkg) ? TAB_SYSTEM : TAB_USER);
            }
            for (String tab : set) {
                if (picked.contains(tab)) {
                    result.add(key);
                    break;
                }
            }
        }
        return result;
    }

    public static void sync(Context context) {
        if (!hasRoot()) {
            return;
        }
        String json = buildConfig(context);
        if (json.equals(lastWritten)) {
            return;
        }
        if (writeConfig(json)) {
            lastWritten = json;
        }
    }

    private static boolean writeConfig(String json) {
        String cmd = "umask 022; cat > " + CONFIG_PATH + ".tmp"
                + " && chown system:system " + CONFIG_PATH + ".tmp"
                + " && chmod 644 " + CONFIG_PATH + ".tmp"
                + " && mv " + CONFIG_PATH + ".tmp " + CONFIG_PATH;
        try {
            Process process = new ProcessBuilder("su", "-c", cmd)
                    .redirectErrorStream(true)
                    .start();
            try (OutputStream out = process.getOutputStream()) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            boolean finished = process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);
            int code = finished ? process.exitValue() : -1;
            if (!finished) {
                process.destroy();
            }
            if (code == 0) {
                return true;
            }
            android.util.Log.w("JinSwipeFreeze", "写入名单失败，退出码 " + code);
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "写入名单异常", t);
        }
        return false;
    }

    /**
     * 模块是否已在本次开机后进入 system_server。
     * 心跳文件由 hook 加载时写入；没有心跳说明 LSPosed 未激活 / 凚 没被勾选作用域 / 还没重启。
     */
    /** 当前已加载的 system_server 模块是否带「凚自身启动直接 DoL 放行」能力标记。 */
    public static boolean dolSelfActive() {
        if (!hasRoot()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec("cat /data/system/jin_freeze_dol_self 2>/dev/null", 6);
        return r.out != null && r.out.contains("1");
    }

    public static boolean moduleActive() {
        if (!hasRoot()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec("cat " + HEARTBEAT_PATH + " 2>/dev/null", 6);
        if (r.out == null || r.out.trim().isEmpty()) {
            return false;
        }
        String[] parts = r.out.trim().split("\\s+");
        try {
            long written = Long.parseLong(parts[parts.length - 1]);
            long bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime();
            // 允许 2 分钟误差：心跳必须产生在本次开机之后
            return written >= bootAt - 120_000L;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * system_server 里的模块是否带「计划任务调度」能力。
     * 由 ScheduleHook 在 install/refresh 时写入心跳；没有这个文件说明当前开机加载的
     * 模块还是旧版（或未激活），计划调度必须退回 Root。
     */
    public static boolean scheduleActive() {
        if (!hasRoot()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec("cat " + SCHED_HEARTBEAT_PATH + " 2>/dev/null", 6);
        if (r.out == null || r.out.trim().isEmpty()) {
            return false;
        }
        String[] parts = r.out.trim().split("\\s+");
        try {
            long written = Long.parseLong(parts[parts.length - 1]);
            long bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime();
            return written >= bootAt - 120_000L;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * system_server 里的模块是否带「列表应用更新重新压制」原生 hook 能力。
     * 由 RefreezeUpdateHook 安装时写心跳；没有心跳说明当前开机还是旧模块，App 侧继续兜底。
     */
    public static boolean refreezeUpdateActive() {
        if (!hasRoot()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec(
                "cat " + REFREEZE_UPDATE_HEARTBEAT_PATH + " 2>/dev/null", 6);
        if (r.out == null || r.out.trim().isEmpty()) {
            return false;
        }
        String[] parts = r.out.trim().split("\\s+");
        try {
            long written = Long.parseLong(parts[parts.length - 1]);
            long bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime();
            return written >= bootAt - 120_000L;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 前往 LSPosed 管理器；找不到管理器时退回系统「模块管理」入口。 */
    public static void openLsposed(Context context) {
        String[] candidates = {
                "org.lsposed.manager",
                "de.robv.android.xposed.installer",
        };
        for (String pkg : candidates) {
            Intent intent = context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(intent);
                    return;
                } catch (Throwable ignored) {
                }
            }
        }
        // 部分 ROM 用口令码打开管理器
        try {
            Intent secret = new Intent(Intent.ACTION_VIEW,
                    android.net.Uri.parse("android_secret_code://5776733"));
            secret.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(secret);
            return;
        } catch (Throwable ignored) {
        }
        try {
            Intent module = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            module.setData(android.net.Uri.parse("package:" + context.getPackageName()));
            module.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(module);
        } catch (Throwable ignored) {
        }
    }
}
