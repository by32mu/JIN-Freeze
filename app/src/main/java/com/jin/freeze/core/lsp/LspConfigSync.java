package com.jin.freeze.core.lsp;

import static com.jin.freeze.core.lsp.LspFreezePrefs.*;
import com.jin.freeze.core.lsp.SwipeFreeze.Tag;
import static com.jin.freeze.core.lsp.SwipeFreezeTags.*;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.jin.freeze.core.CompanionPairs;
import com.jin.freeze.core.FreezeProtect;
import com.jin.freeze.core.FreezeStyle;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.PackageUpdateReceiver;
import com.jin.freeze.core.PlanStore;
import com.jin.freeze.core.Whitelist;
import com.jin.freeze.core.lsp.tomb.TombConfig;
import com.jin.freeze.core.relay.RelayConfig;

/**
 * LSPosed 冻结配置生成与写入：将应用侧偏好整理为 system_server 可读的
 * /data/system/jin_freeze_list.json，并按变更去重写入。
 */
public final class LspConfigSync {
    private static volatile String lastWritten;

    private LspConfigSync() {
    }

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
        Set<String> tombSelected = TombConfig.tombSelectedTags(context);
        Set<String> tombExempt = TombConfig.tombExemptKeys(context);
        Set<String> tombSystem = TombConfig.tombSystemKeys(context);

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
            root.put("relay_jump_enabled", RelayConfig.relayJumpEnabled(context));
            root.put("relay_exceptions", new JSONArray());
            // 保留桌面图标（转暂停）：划卡/锁屏冻结也必须用 suspend，不能 disable
            root.put("suspend", keepLauncherIcon(context));
            // 即停Lite：未冻结应用按该方式做进程级冻结（保留进程），空 = 不启用
            root.put("tomb_mode", TombConfig.tombMode(context));
            // 冻结保护：充电中 / 有通知时不冻结，hook 侧在每次冻结前同步判断
            root.put("protect_charging", FreezeProtect.chargingEnabled(context));
            root.put("protect_notify", FreezeProtect.notifyEnabled(context));
            root.put("protect_foreground", FreezeProtect.foregroundEnabled(context));
            root.put("protect_visible", FreezeProtect.visibleEnabled(context));
            root.put("protect_music", FreezeProtect.musicEnabled(context));
            root.put("protect_recording", FreezeProtect.recordingEnabled(context));
            root.put("protect_vpn", FreezeProtect.vpnEnabled(context));
            root.put("protect_accessibility", FreezeProtect.accessibilityEnabled(context));
            // 在桌面显示：hook 侧据此把冻结中的列表应用从桌面查询里滤掉
            root.put("launcher_show", launcherShowEnabled(context));
            // 桌面始终显示按分组执行：只放行勾选分组命中的应用；字段缺失 = 全部应用
            Set<String> launcherShowTags = launcherShowSelectedTags(context);
            if (launcherShowTags != null) {
                Set<String> launcherShowPkgs = new TreeSet<>();
                for (String key : pkgs) {
                    Set<String> appTags = tags.get(key);
                    if (appTags == null) {
                        continue;
                    }
                    for (String tag : appTags) {
                        if (launcherShowTags.contains(tag)) {
                            launcherShowPkgs.add(key);
                            break;
                        }
                    }
                }
                root.put("launcher_show_packages", new JSONArray(launcherShowPkgs));
            }
            // 禁止系统唤起冻结通知：冻结应用期间拦截系统推送/应用自身通知
            root.put("block_frozen_notify", blockFrozenNotifyEnabled(context));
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

    public static void sync(Context context) {
        if (!SwipeFreeze.hasRoot()) {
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
}
