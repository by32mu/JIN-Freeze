package com.jin.freeze.xposed.runtime;

import com.jin.freeze.xposed.runtime.JinHookConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JinHookConfig 的 JSON 解析器：快照字段、计划任务、分组与异常名单解析。
 * 解析规则从 JinHookConfig 原样迁出，字段默认值与兼容口径不变。
 */
public final class JinHookConfigParser {

    private JinHookConfigParser() {
    }

    public static JinHookConfig.Snapshot parse(File file) throws Exception {
        String text = read(file);
        JSONObject root = new JSONObject(text);
        boolean enabled = root.optBoolean("enabled", false);
        boolean lockEnabled = root.optBoolean("lock_enabled", false);
        int lockDelaySeconds = Math.max(0, Math.min(300, root.optInt("lock_delay", 0)));
        boolean lockUnfreeze = root.optBoolean("lock_unfreeze", false);
        int lockUnfreezeDelaySeconds = Math.max(0, Math.min(300,
                root.optInt("lock_unfreeze_delay", 0)));

        Set<String> packages = new HashSet<>();
        JSONArray array = root.optJSONArray("packages");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String pkg = array.optString(i, "").trim();
                if (!pkg.isEmpty()) {
                    packages.add(pkg);
                }
            }
        }

        Map<String, Set<String>> tags = new HashMap<>();
        JSONObject tagsObj = root.optJSONObject("tags");
        if (tagsObj != null) {
            JSONArray names = tagsObj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String pkg = names.optString(i, "");
                    JSONArray values = tagsObj.optJSONArray(pkg);
                    if (pkg.isEmpty() || values == null) {
                        continue;
                    }
                    Set<String> set = new HashSet<>();
                    for (int j = 0; j < values.length(); j++) {
                        String id = values.optString(j, "").trim();
                        if (!id.isEmpty()) {
                            set.add(id);
                        }
                    }
                    if (!set.isEmpty()) {
                        tags.put(pkg, set);
                    }
                }
            }
        }

        Map<String, String> labels = new HashMap<>();
        JSONObject labelsObj = root.optJSONObject("labels");
        if (labelsObj != null) {
            JSONArray names = labelsObj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String id = names.optString(i, "");
                    if (!id.isEmpty()) {
                        labels.put(id, labelsObj.optString(id, id));
                    }
                }
            }
        }

        Set<String> selected = readIds(root, "selected");
        Set<String> lockSelected = readIds(root, "lock_tags");
        Set<String> lockUnfreezeSelected = readIds(root, "lock_unfreeze_tags");
        Set<String> bgSelected = readIds(root, "bg_tags");
        Set<String> tombSelected = readIds(root, "tomb_tags");
        Set<String> launcherShowPackages = readIds(root, "launcher_show_packages");
        Set<String> tombExempt = readIds(root, "tomb_exempt");
        Set<String> tombSystem = readIds(root, "tomb_sys");
        boolean silentOpen = root.optBoolean("silent_open", false);
        boolean linkRaw = root.optBoolean("link_thaw", false);
        boolean jumpRaw = root.optBoolean("jump_thaw", false);
        boolean shortcutRaw = root.optBoolean("shortcut_thaw", false);
        // 网页免解与无感跳转（含快捷方式/磁贴）合并：任意一个开启即全部视为开启
        boolean linkThaw = linkRaw || jumpRaw || shortcutRaw;
        int linkRefreeze = JinHookConfig.clampRefreeze(root.optInt("link_refreeze",
                root.optInt("jump_refreeze", root.optInt("shortcut_refreeze", 120))));
        boolean jumpThaw = linkThaw;
        int jumpRefreeze = JinHookConfig.clampRefreeze(root.optInt("jump_refreeze", linkRefreeze));
        boolean shortcutThaw = linkThaw;
        int shortcutRefreeze = JinHookConfig.clampRefreeze(root.optInt("shortcut_refreeze", linkRefreeze));
        boolean suspend = root.optBoolean("suspend", false);
        boolean bgEnabled = root.optBoolean("bg_enabled", false);
        int bgDelaySeconds = Math.max(0, Math.min(300, root.optInt("bg_delay", 0)));
        String tombMode = root.optString("tomb_mode", "").trim();
        if (!"v1".equals(tombMode) && !"v2".equals(tombMode)
                && !"kill".equals(tombMode) && !"api".equals(tombMode)) {
            tombMode = "";
        }
        Set<String> hiddenIntent = new HashSet<>();
        JSONArray hiddenArr = root.optJSONArray("hidden");
        if (hiddenArr != null) {
            for (int i = 0; i < hiddenArr.length(); i++) {
                String k = hiddenArr.optString(i, "").trim();
                if (!k.isEmpty()) {
                    hiddenIntent.add(k);
                }
            }
        }
        java.util.Map<String, String> freezeStyle = new java.util.HashMap<>();
        JSONObject styleObj = root.optJSONObject("freeze_style");
        if (styleObj != null) {
            java.util.Iterator<String> it = styleObj.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = styleObj.optString(k, "");
                if ("pause".equals(v) || "freeze".equals(v)) {
                    freezeStyle.put(k, v);
                }
            }
        }
        // 主副应用关联：主键 → 副键列表。桌面点主应用时，副应用也要一起解冻，
        // 否则只有从凚列表里点开才会联动（2.10.50 修）
        java.util.Map<String, List<String>> pairs = new java.util.HashMap<>();
        JSONObject pairsObj = root.optJSONObject("pairs");
        if (pairsObj != null) {
            java.util.Iterator<String> it = pairsObj.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONArray arr = pairsObj.optJSONArray(k);
                if (k == null || k.isEmpty() || arr == null) {
                    continue;
                }
                List<String> subs = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    String v = arr.optString(i, "").trim();
                    if (!v.isEmpty() && !v.equals(k) && !subs.contains(v)) {
                        subs.add(v);
                    }
                }
                if (!subs.isEmpty()) {
                    pairs.put(k, subs);
                }
            }
        }
        // 计划任务（定时冻结/定时解冻）
        List<JinHookConfig.Snapshot.PlanSched> plans = new ArrayList<>();
        JSONArray plansArr = root.optJSONArray("plans");
        if (plansArr != null) {
            for (int i = 0; i < plansArr.length(); i++) {
                JSONObject po = plansArr.optJSONObject(i);
                if (po == null) {
                    continue;
                }
                JinHookConfig.Snapshot.PlanSched ps = new JinHookConfig.Snapshot.PlanSched();
                ps.id = po.optString("id", "");
                ps.action = "unfreeze".equals(po.optString("action", "")) ? "unfreeze" : "freeze";
                ps.target = "tags".equals(po.optString("target", "")) ? "tags" : "apps";
                JSONArray pa = po.optJSONArray("apps");
                if (pa != null) {
                    for (int j = 0; j < pa.length(); j++) {
                        String k = pa.optString(j, "").trim();
                        if (!k.isEmpty() && !ps.apps.contains(k)) {
                            ps.apps.add(k);
                        }
                    }
                }
                JSONArray pt = po.optJSONArray("tags");
                if (pt != null) {
                    for (int j = 0; j < pt.length(); j++) {
                        String k = pt.optString(j, "").trim();
                        if (!k.isEmpty() && !ps.tags.contains(k)) {
                            ps.tags.add(k);
                        }
                    }
                }
                ps.repeat = po.optString("repeat", "daily");
                if (!"once".equals(ps.repeat) && !"weekly".equals(ps.repeat)) {
                    ps.repeat = "daily";
                }
                ps.hour = Math.max(0, Math.min(23, po.optInt("h", 8)));
                ps.minute = Math.max(0, Math.min(59, po.optInt("m", 0)));
                ps.year = po.optInt("y", 0);
                ps.month = Math.max(1, Math.min(12, po.optInt("mo", 1)));
                ps.day = Math.max(1, Math.min(31, po.optInt("d", 1)));
                ps.weekdays = po.optInt("wd", 31) & 0x7F;
                if (ps.weekdays == 0) {
                    ps.weekdays = 31;
                }
                ps.enabled = po.optBoolean("enabled", true);
                plans.add(ps);
            }
        }
        int protectExtraMask = 0;
        if (root.optBoolean("protect_visible", false)) protectExtraMask |= 1;
        if (root.optBoolean("protect_music", false)) protectExtraMask |= 2;
        if (root.optBoolean("protect_recording", false)) protectExtraMask |= 16;
        if (root.optBoolean("protect_vpn", false)) protectExtraMask |= 64;
        if (root.optBoolean("protect_accessibility", false)) protectExtraMask |= 128;
        boolean relayEnabled = root.optBoolean("relay_enabled", false);
        Set<String> relayExceptions = readIds(root, "relay_exceptions");
        if (relayExceptions == null) {
            relayExceptions = new HashSet<>();
        }
        boolean refreezeOnUpdate = root.optBoolean("refreeze_on_update", false);
        Map<String, Long> refreezeSnapshot = new HashMap<>();
        JSONObject refreezeObj = root.optJSONObject("refreeze_snapshot");
        if (refreezeObj != null) {
            java.util.Iterator<String> rit = refreezeObj.keys();
            while (rit.hasNext()) {
                String rk = rit.next();
                long rv = refreezeObj.optLong(rk, 0L);
                if (rv > 0) {
                    refreezeSnapshot.put(rk, rv);
                }
            }
        }
        return new JinHookConfig.Snapshot(enabled, lockEnabled, lockDelaySeconds,
                lockUnfreeze, lockUnfreezeDelaySeconds,
                Collections.unmodifiableSet(packages),
                Collections.unmodifiableMap(tags), Collections.unmodifiableMap(labels),
                selected, lockSelected, lockUnfreezeSelected, silentOpen, linkThaw, linkRefreeze,
                jumpThaw, jumpRefreeze, suspend,
                Collections.unmodifiableSet(hiddenIntent),
                Collections.unmodifiableMap(freezeStyle),
                bgEnabled, bgDelaySeconds, bgSelected, tombSelected, tombExempt, tombSystem,
                tombMode,
                root.optBoolean("protect_charging", false),
                root.optBoolean("protect_notify", false),
                root.optBoolean("protect_foreground", false),
                protectExtraMask,
                root.optBoolean("launcher_show", false),
                launcherShowPackages,
                root.optBoolean("block_frozen_notify", false),
                Collections.unmodifiableMap(pairs), shortcutThaw, shortcutRefreeze,
                plans, relayEnabled, Collections.unmodifiableSet(relayExceptions),
                refreezeOnUpdate, Collections.unmodifiableMap(refreezeSnapshot));
    }

    /** 读字符串数组字段；字段缺失（或 null）= 未设置，返回 null；空数组 = 一个都没勾。 */
    private static Set<String> readIds(JSONObject root, String key) {
        if (!root.has(key) || root.isNull(key)) {
            return null;
        }
        Set<String> ids = new HashSet<>();
        JSONArray array = root.optJSONArray(key);
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String id = array.optString(i, "").trim();
                if (!id.isEmpty()) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    private static String read(File file) throws Exception {
        if (file.length() > 4L * 1024 * 1024) {
            throw new IllegalStateException("配置过大: " + file.length());
        }
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}