package com.jin.freeze.core;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 「凚自身快捷方式」的本地台账：一个动作（冻结 / 解冻 / 隐藏开关 / 白名单开关）+ 勾选的标签。
 *
 * <p>与应用页面级快捷方式（{@link ShortcutStore}）分开存：那套记的是 pkg/cls，
 * 点开要拉起别的应用；这套点开是对名单整批动手，没有目标应用，硬塞进同一个
 * 记录结构里会让 {@code pkg.isEmpty()} 的过滤把它整条丢掉。
 *
 * <p>id 与 requestPinShortcut 的 shortcutId 一致，桌面是否还固定着用
 * {@link ShortcutStore#pinnedIds(Context)} 判断（同一个 ShortcutManager）。
 */
public final class SelfShortcutStore {

    /** 一键冻结（按标签）。 */
    public static final String ACT_FREEZE = "freeze";
    /** 一键解冻（按标签）。 */
    public static final String ACT_UNFREEZE = "unfreeze";
    /** 开启隐藏应用。 */
    public static final String ACT_HIDE_ON = "hide_on";
    /** 关闭隐藏应用（临时取消隐藏，账本保留）。 */
    public static final String ACT_HIDE_OFF = "hide_off";
    /** 开启白名单。 */
    public static final String ACT_WL_ON = "wl_on";
    /** 关闭白名单。 */
    public static final String ACT_WL_OFF = "wl_off";
    /** 只锁屏（不动应用状态）。 */
    public static final String ACT_LOCK = "lock";
    /** 冻结全部 + 锁屏（Hail 的 LOCK_FREEZE 同款）。 */
    public static final String ACT_LOCK_FREEZE = "lock_freeze";
    /** 无动画打开原本的半屏列表；复用长按图标「打开列表」的透明壳直启链路。 */
    public static final String ACT_OPEN_PANEL = "open_panel";
    /** 旧版自绘悬浮入口：已从添加项下线，仅保留常量以兼容此前已 pin 的桌面图标（按打开半屏列表处理）。 */
    public static final String ACT_OPEN_PANEL_OVERLAY = "open_panel_overlay";

    /** 与应用页面级快捷方式共用一份偏好，免得再多一个 prefs 文件。 */
    private static final String PREFS = "quick_launch";
    private static final String KEY_RECORDS = "self_shortcut_records";

    /** 一条「凚自身」快捷方式。 */
    public static final class Rec {
        /** requestPinShortcut 的 shortcutId（只含字母数字下划线）。 */
        public final String id;
        /** 动作，取 {@link #ACT_FREEZE} 等常量。 */
        public final String action;
        /** 勾选的标签 id；空集 = 名单里全部应用（与桌面「一键冻结」一致）。 */
        public final Set<String> tags;
        public final String name;
        /** 自定义图标在私有目录里的路径，空 = 用内置雪花 / 解冻图标。 */
        public final String iconPath;
        public final long createdAt;

        public Rec(String id, String action, Set<String> tags, String name,
                   String iconPath, long createdAt) {
            this.id = id == null ? "" : id;
            this.action = action == null || action.isEmpty() ? ACT_FREEZE : action;
            this.tags = tags == null ? new HashSet<>() : new HashSet<>(tags);
            this.name = name == null ? "" : name;
            this.iconPath = iconPath == null ? "" : iconPath;
            this.createdAt = createdAt;
        }

        /** 这个动作是否按标签执行（冻结 / 解冻才看标签，开关与锁屏都是全局的）。 */
        public boolean usesTags() {
            return SelfShortcutStore.usesTags(action);
        }
    }

    /** 只有冻结 / 解冻看标签；隐藏、白名单、锁屏都是整机动作。 */
    /** 八个动作都能勾标签（2026-12-13 用户口径）：冻结/解冻按标签筛应用，
     *  隐藏/白名单按标签只处理这些应用，两个锁屏走整批时同样按标签筛。 */
    public static boolean usesTags(String action) {
        // 两个悬浮列表入口都是全局入口，没有「按标签打开」的含义；其余动作仍按用户口径都可勾标签。
        return !ACT_OPEN_PANEL.equals(action) && !ACT_OPEN_PANEL_OVERLAY.equals(action);
    }

    private SelfShortcutStore() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 动作的中文名：列表副标题、默认名都用它。 */
    public static String actionLabel(String action) {
        if (ACT_UNFREEZE.equals(action)) {
            return "一键解禁";
        }
        if (ACT_HIDE_ON.equals(action)) {
            return "开启隐藏应用";
        }
        if (ACT_HIDE_OFF.equals(action)) {
            return "关闭隐藏应用";
        }
        if (ACT_WL_ON.equals(action)) {
            return "开启白名单";
        }
        if (ACT_WL_OFF.equals(action)) {
            return "关闭白名单";
        }
        if (ACT_LOCK.equals(action)) {
            return "解禁并锁屏";
        }
        if (ACT_LOCK_FREEZE.equals(action)) {
            return "压制并锁屏";
        }
        if (ACT_OPEN_PANEL.equals(action)) {
            return "打开半屏列表";
        }
        if (ACT_OPEN_PANEL_OVERLAY.equals(action)) {
            return "打开半屏列表";
        }
        return "一键压制";
    }

    /** 全部记录，最近创建的在前。 */
    public static List<Rec> list(Context c) {
        List<Rec> out = new ArrayList<>();
        String raw = prefs(c).getString(KEY_RECORDS, "");
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                Set<String> tags = new HashSet<>();
                JSONArray t = o.optJSONArray("tags");
                if (t != null) {
                    for (int k = 0; k < t.length(); k++) {
                        String id = t.optString(k, "");
                        if (!id.isEmpty()) {
                            tags.add(id);
                        }
                    }
                }
                // 旧版本只存 freeze 布尔：读不到 action 时按它还原
                String action = o.optString("action", "");
                if (action.isEmpty()) {
                    action = o.optBoolean("freeze", true) ? ACT_FREEZE : ACT_UNFREEZE;
                }
                Rec r = new Rec(o.optString("id", ""), action, tags,
                        o.optString("name", ""), o.optString("icon", ""),
                        o.optLong("at", 0L));
                if (!r.id.isEmpty()) {
                    out.add(r);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static Rec find(Context c, String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (Rec r : list(c)) {
            if (r.id.equals(id)) {
                return r;
            }
        }
        return null;
    }

    /** 记一条（同 id 覆盖，其余保持原顺序）；新记录排最前，刚建的一眼能看到。 */
    public static void add(Context c, Rec rec) {
        if (rec == null || rec.id.isEmpty()) {
            return;
        }
        List<Rec> all = list(c);
        JSONArray arr = new JSONArray();
        try {
            arr.put(toJson(rec));
            for (Rec r : all) {
                if (r.id.equals(rec.id)) {
                    continue;
                }
                arr.put(toJson(r));
            }
        } catch (Throwable ignored) {
        }
        // 同步落盘：建完快捷方式马上要请求固定，随后进程可能被系统回收（桌面切到前台），
        // apply() 的异步写没机会刷盘，记录就丢了——桌面有图标、列表里却空着。
        prefs(c).edit().putString(KEY_RECORDS, arr.toString()).commit();
    }

    private static JSONObject toJson(Rec r) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", r.id);
        o.put("action", r.action);
        JSONArray tags = new JSONArray();
        for (String t : r.tags) {
            tags.put(t);
        }
        o.put("tags", tags);
        o.put("name", r.name);
        o.put("icon", r.iconPath);
        o.put("at", r.createdAt);
        return o;
    }

    public static void remove(Context c, String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        JSONArray arr = new JSONArray();
        try {
            for (Rec r : list(c)) {
                if (r.id.equals(id)) {
                    continue;
                }
                arr.put(toJson(r));
            }
        } catch (Throwable ignored) {
        }
        prefs(c).edit().putString(KEY_RECORDS, arr.toString()).commit();
    }

    /**
     * 生成一个合法的 shortcutId：只能含字母数字下划线，同一「动作 + 标签组合」要稳定，
     * 这样重复创建时能原地更新桌面图标，而不是多出一个重复的。
     */
    public static String newId(String action, Set<String> tags) {
        List<String> sorted = new ArrayList<>(tags == null ? new HashSet<String>() : tags);
        Collections.sort(sorted);
        StringBuilder sb = new StringBuilder(String.join("_", sorted));
        // 简单稳定哈希：避免标签 id 里的中文/符号带进 shortcutId
        int h = 0;
        for (int i = 0; i < sb.length(); i++) {
            h = h * 31 + sb.charAt(i);
        }
        String suffix = Integer.toHexString(h == 0 ? 1 : h);
        String act = action == null || action.isEmpty() ? ACT_FREEZE : action;
        return "jin_self_" + act + "_" + suffix;
    }

    /** 标签集合的可读描述（用于列表副标题）：空集 = 全部应用。 */
    public static String tagsText(Context c, Set<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return "全部应用";
        }
        List<TagIndex.Tag> all = TagIndex.tabs(c);
        List<String> names = new ArrayList<>();
        for (TagIndex.Tag t : all) {
            if (tags.contains(t.id)) {
                names.add(t.name);
            }
        }
        if (names.isEmpty()) {
            // 标签被删掉后只剩残留 id：至少说清楚有几个，不让副标题变空白
            return tags.size() + " 个已删除的标签";
        }
        return String.join("、", names) + (names.size() < tags.size() ? " 等" : "");
    }

    /** 便利：把 id 列表转集合（读 Intent extra 用）。 */
    public static Set<String> toSet(List<String> ids) {
        Set<String> out = new HashSet<>();
        if (ids != null) {
            out.addAll(ids);
        }
        return out;
    }

    /** 排序后的标签数组（写 Intent extra 用，保证同一个组合得到同一个 id）。 */
    public static ArrayList<String> sortedList(Set<String> tags) {
        ArrayList<String> out = new ArrayList<>(tags == null ? new HashSet<String>() : tags);
        Collections.sort(out);
        return out;
    }

    /** 动作对应的默认图标（与「长按凚图标」里那两条同源）。 */
    public static int iconResOf(String action) {
        if (ACT_UNFREEZE.equals(action)) {
            return com.jin.freeze.R.drawable.ic_shortcut_unfreeze;
        }
        if (ACT_HIDE_ON.equals(action) || ACT_HIDE_OFF.equals(action)) {
            return com.jin.freeze.R.drawable.ic_shortcut_hide;
        }
        if (ACT_WL_ON.equals(action) || ACT_WL_OFF.equals(action)) {
            return com.jin.freeze.R.drawable.ic_shortcut_whitelist;
        }
        if (ACT_LOCK_FREEZE.equals(action)) {
            return com.jin.freeze.R.drawable.ic_shortcut_freeze_lock;
        }
        if (ACT_LOCK.equals(action)) {
            return com.jin.freeze.R.drawable.ic_shortcut_unfreeze_lock;
        }
        if (ACT_OPEN_PANEL.equals(action)) {
            return com.jin.freeze.R.drawable.ic_shortcut_list;
        }
        if (ACT_OPEN_PANEL_OVERLAY.equals(action)) {
            return com.jin.freeze.R.drawable.ic_shortcut_list;
        }
        return com.jin.freeze.R.drawable.ic_shortcut_freeze;
    }

    /**
     * 一个动作对应的快捷方式 Intent —— <b>只带 action（+ 标签）的隐式 Intent</b>。
     *
     * <p>与 Hail 的 {@code HShortcuts} 一模一样：{@code Intent(ACTION_XXX)}，没有 component、
     * 没有 package、没有 addFlags。一旦带上 component（哪怕只是 {@code new Intent(ctx, 壳类)}），
     * 桌面就会把它当成「打开凚的某个页面」，点下去先来一段应用打开动画 / 启动画面。
     * 隐式 Intent 由系统按 action 解析到清单里登记的那个透明壳，才是静默的。
     */
    public static Intent buildIntent(String action, Set<String> tags) {
        Intent in = new Intent();
        if (ACT_UNFREEZE.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_UNFREEZE_ALL);
        } else if (ACT_HIDE_ON.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_HIDE_ON);
        } else if (ACT_HIDE_OFF.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_HIDE_OFF);
        } else if (ACT_WL_ON.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_WL_ON);
        } else if (ACT_WL_OFF.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_WL_OFF);
        } else if (ACT_LOCK.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_LOCK);
        } else if (ACT_LOCK_FREEZE.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_LOCK_FREEZE);
        } else if (ACT_OPEN_PANEL.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_OPEN_PANEL_FLOAT);
        } else if (ACT_OPEN_PANEL_OVERLAY.equals(action)) {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_OPEN_PANEL_FLOAT);
        } else {
            in.setAction(com.jin.freeze.ui.QuickLaunchActivity.ACTION_FREEZE_ALL);
        }
        if (usesTags(action) && tags != null && !tags.isEmpty()) {
            // 必须 String[]：快捷方式 Intent 会被系统转成 PersistableBundle，
            // ArrayList 不支持，build 时直接抛「Bad value in PersistableBundle」
            in.putExtra(com.jin.freeze.ui.QuickLaunchActivity.EXTRA_TAGS,
                    sortedList(tags).toArray(new String[0]));
        }
        return in;
    }

    /**
     * 把台面上已有的图标就地刷成隐式 Intent。
     *
     * <p>旧版本建的是「显式指向落地壳」的 Intent，光改主题不会生效（桌面记的是旧 Intent），
     * 用户还得逐条删掉重建。这里在启动时扫一遍台账，凡是仍固定着的就原地换 Intent，
     * 位置和图标都不动。
     */
    public static void migratePinned(Context c) {
        if (c == null) {
            return;
        }
        for (Rec r : list(c)) {
            if (r == null || r.id == null) {
                continue;
            }
            if (!com.jin.freeze.ui.ShortcutPin.hasPinned(c, r.id)) {
                continue;
            }
            // 没自定义过图标的，图标也一并按当前桌面尺寸重绘：
            // 旧版按 144px 渲染，落在桌面上比旁边的应用图标小一截。
            android.graphics.Bitmap bmp = null;
            if (r.iconPath == null || r.iconPath.isEmpty()) {
                bmp = ShortcutSync.renderIcon(c, iconResOf(r.action));
            }
            com.jin.freeze.ui.ShortcutPin.updatePinnedBitmap(
                    c, r.id, r.name, bmp, buildIntent(r.action, r.tags));
        }
    }
}
