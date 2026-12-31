package com.jin.freeze.core;

import com.jin.freeze.core.lsp.SwipeFreezeTags;

import com.jin.freeze.core.lsp.SwipeFreeze;

import com.jin.freeze.core.lsp.LspStatus;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 计划任务：定时冻结 / 定时解冻。
 *
 * 规则存 App 偏好（freeze_list / plans_json），与 LSPosed / Root / Shizuku 三条通道无关；
 * 真正由哪条通道执行由 {@link #channel(Context)} 按当前权限通道实时决定。
 */
public final class PlanStore {

    public static final String ACTION_FREEZE = "freeze";
    public static final String ACTION_UNFREEZE = "unfreeze";

    public static final String TARGET_APPS = "apps";
    public static final String TARGET_TAGS = "tags";

    public static final String REPEAT_ONCE = "once";
    public static final String REPEAT_DAILY = "daily";
    public static final String REPEAT_WEEKLY = "weekly";

    /** 星期掩码：周一 bit0 … 周日 bit6（与 Calendar.DAY_OF_WEEK 换算见 {@link #bitOf(int)}）。 */
    public static final int WD_MON = 1;
    public static final int WD_TUE = 2;
    public static final int WD_WED = 4;
    public static final int WD_THU = 8;
    public static final int WD_FRI = 16;
    public static final int WD_SAT = 32;
    public static final int WD_SUN = 64;
    public static final int WD_WORKDAY = WD_MON | WD_TUE | WD_WED | WD_THU | WD_FRI;
    public static final int WD_WEEKEND = WD_SAT | WD_SUN;

    /** 执行通道：LSPosed（激活）> Root > Shizuku；Dhizuku / 无权限 = NONE。 */
    public static final int CH_NONE = 0;
    public static final int CH_LSPOSED = 1;
    public static final int CH_ROOT = 2;
    public static final int CH_SHIZUKU = 3;
    /** Root（极速）：uid=0 常驻守护执行计划，不依赖 App 存活。 */
    public static final int CH_ROOT_FAST = 4;

    private static final String PREFS = "freeze_list";
    private static final String KEY = "plans_json";

    private PlanStore() {
    }

    /** 一条计划。 */
    public static final class Plan {
        public String id = "";
        public String action = ACTION_FREEZE;
        public String target = TARGET_APPS;
        public List<String> apps = new ArrayList<>();
        public List<String> tags = new ArrayList<>();
        public String repeat = REPEAT_DAILY;
        public int hour = 8;
        public int minute = 0;
        /** 单次计划用：公历年、月(1-12)、日。 */
        public int year = 0;
        public int month = 1;
        public int day = 1;
        public int weekdays = WD_WORKDAY;
        public boolean enabled = true;
        /** 计划列表里这条记录的备注（显示在「记录 1」位置）。 */
        public String note = "";

        public boolean isFreeze() {
            return ACTION_FREEZE.equals(action);
        }

        public boolean byTags() {
            return TARGET_TAGS.equals(target);
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id == null ? "" : id);
            o.put("action", action);
            o.put("target", target);
            o.put("apps", new JSONArray(apps == null ? new ArrayList<String>() : apps));
            o.put("tags", new JSONArray(tags == null ? new ArrayList<String>() : tags));
            o.put("repeat", repeat);
            o.put("h", hour);
            o.put("m", minute);
            o.put("y", year);
            o.put("mo", month);
            o.put("d", day);
            o.put("wd", weekdays);
            o.put("enabled", enabled);
            o.put("note", note == null ? "" : note);
            return o;
        }

        static Plan fromJson(JSONObject o) {
            Plan p = new Plan();
            p.id = o.optString("id", "");
            p.action = ACTION_UNFREEZE.equals(o.optString("action", ""))
                    ? ACTION_UNFREEZE : ACTION_FREEZE;
            p.target = TARGET_TAGS.equals(o.optString("target", ""))
                    ? TARGET_TAGS : TARGET_APPS;
            JSONArray a = o.optJSONArray("apps");
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    String k = a.optString(i, "").trim();
                    if (!k.isEmpty() && !p.apps.contains(k)) {
                        p.apps.add(k);
                    }
                }
            }
            JSONArray t = o.optJSONArray("tags");
            if (t != null) {
                for (int i = 0; i < t.length(); i++) {
                    String k = t.optString(i, "").trim();
                    if (!k.isEmpty() && !p.tags.contains(k)) {
                        p.tags.add(k);
                    }
                }
            }
            p.repeat = o.optString("repeat", REPEAT_DAILY);
            if (!REPEAT_ONCE.equals(p.repeat) && !REPEAT_WEEKLY.equals(p.repeat)) {
                p.repeat = REPEAT_DAILY;
            }
            p.hour = Math.max(0, Math.min(23, o.optInt("h", 8)));
            p.minute = Math.max(0, Math.min(59, o.optInt("m", 0)));
            p.year = o.optInt("y", 0);
            p.month = Math.max(1, Math.min(12, o.optInt("mo", 1)));
            p.day = Math.max(1, Math.min(31, o.optInt("d", 1)));
            p.weekdays = o.optInt("wd", WD_WORKDAY) & 0x7F;
            if (p.weekdays == 0) {
                p.weekdays = WD_WORKDAY;
            }
            p.enabled = o.optBoolean("enabled", true);
            p.note = o.optString("note", "");
            return p;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<Plan> load(Context c) {
        List<Plan> out = new ArrayList<>();
        try {
            String raw = prefs(c).getString(KEY, "");
            if (raw == null || raw.trim().isEmpty()) {
                return out;
            }
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    out.add(Plan.fromJson(o));
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static void save(Context c, List<Plan> plans) {
        JSONArray arr = new JSONArray();
        try {
            for (Plan p : plans) {
                arr.put(p.toJson());
            }
        } catch (Throwable ignored) {
        }
        prefs(c).edit().putString(KEY, arr.toString()).apply();
    }

    /** Calendar.DAY_OF_WEEK → 本类的星期掩码位。 */
    public static int bitOf(int dayOfWeek) {
        return dayOfWeek == Calendar.SUNDAY ? WD_SUN : (1 << (dayOfWeek - Calendar.MONDAY));
    }

    /**
     * 严格大于 now 的下一次触发时刻（毫秒）；单次计划已过期返回 -1。
     */
    public static long nextFire(Plan p, long now) {
        Calendar base = Calendar.getInstance();
        base.setTimeInMillis(now);
        if (REPEAT_ONCE.equals(p.repeat)) {
            Calendar t = Calendar.getInstance();
            t.clear();
            t.set(Math.max(1970, p.year), Math.max(1, p.month) - 1, Math.max(1, p.day),
                    p.hour, p.minute, 0);
            long ts = t.getTimeInMillis();
            return ts > now ? ts : -1L;
        }
        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(now);
        at.set(Calendar.HOUR_OF_DAY, p.hour);
        at.set(Calendar.MINUTE, p.minute);
        at.set(Calendar.SECOND, 0);
        at.set(Calendar.MILLISECOND, 0);
        if (REPEAT_DAILY.equals(p.repeat)) {
            if (at.getTimeInMillis() <= now) {
                at.add(Calendar.DAY_OF_MONTH, 1);
            }
            return at.getTimeInMillis();
        }
        // 每周：从今天起往后找第一个命中星期掩码且严格晚于 now 的时刻
        int mask = p.weekdays & 0x7F;
        if (mask == 0) {
            mask = WD_WORKDAY;
        }
        for (int i = 0; i <= 7; i++) {
            Calendar cand = (Calendar) at.clone();
            cand.add(Calendar.DAY_OF_MONTH, i);
            if (cand.getTimeInMillis() <= now) {
                continue;
            }
            if ((mask & bitOf(cand.get(Calendar.DAY_OF_WEEK))) != 0) {
                return cand.getTimeInMillis();
            }
        }
        return -1L;
    }

    /** 摘要：未设置 / 每天 / 工作日 / 周末 / 单次 / 每周 / 已设置。 */
    public static String summary(Context c) {
        List<Plan> plans = load(c);
        if (plans.isEmpty()) {
            return "未设置";
        }
        Set<String> labels = new LinkedHashSet<>();
        boolean anyEnabled = false;
        for (Plan p : plans) {
            if (p.enabled) {
                anyEnabled = true;
                if (isCompleteTagTask(p)) {
                    labels.add(planLabel(p));
                }
            }
        }
        if (!anyEnabled) {
            return "未开启";
        }
        if (labels.isEmpty()) {
            // 已开启但没有完整任务（分组 / 定时模式 / 定时时间缺一）
            return "未设定";
        }
        if (labels.size() == 1) {
            return labels.iterator().next();
        }
        return "已设置";
    }

    /** 分组计划是否完整：分组、定时模式、定时时间都已选好。 */
    public static boolean isCompleteTagTask(Plan p) {
        if (p == null || !p.byTags()) {
            return false;
        }
        if (p.tags == null || p.tags.isEmpty()) {
            return false;
        }
        String r = p.repeat;
        if (REPEAT_DAILY.equals(r)) {
            // 每天：时间有效即完整
        } else if (REPEAT_WEEKLY.equals(r)) {
            if ((p.weekdays & 0x7F) == 0) {
                return false;
            }
        } else if (REPEAT_ONCE.equals(r)) {
            // 仅一次不要求选日期：时间有效即完整（保存时会自动补最近日期）
        } else {
            return false;
        }
        return p.hour >= 0 && p.hour <= 23 && p.minute >= 0 && p.minute <= 59;
    }

    /** 是否至少有一条启用中的计划（首页提示用）。 */
    /** 是否至少有一条启用中的计划（首页提示用）。 */
    public static boolean hasEnabled(Context c) {
        for (Plan p : load(c)) {
            if (p.enabled) {
                return true;
            }
        }
        return false;
    }

    /** 是否至少有一条启用且完整的分组任务（分组、定时模式、定时时间都已选）。 */
    public static boolean hasCompleteEnabled(Context c) {
        for (Plan p : load(c)) {
            if (p.enabled && isCompleteTagTask(p)) {
                return true;
            }
        }
        return false;
    }

    public static String planLabel(Plan p) {
        if (REPEAT_DAILY.equals(p.repeat)) {
            return "每天";
        }
        if (REPEAT_ONCE.equals(p.repeat)) {
            return "仅一次";
        }
        int m = p.weekdays & 0x7F;
        if (m == WD_WORKDAY) {
            return "工作日";
        }
        if (m == WD_WEEKEND) {
            return "周末";
        }
        return "每周";
    }

    /** 当前生效通道：按当前权限通道判定，LSPosed(真激活) > Root > Shizuku；Dhizuku / 无权限 = NONE。 */
    public static int channel(Context c) {
        try {
            if (AuthMode.isDhizuku(c)) {
                return CH_NONE;
            }
            PrivShell.Mode m = PrivShell.mode();
            if (m == PrivShell.Mode.ROOT) {
                // Root 与 LSPosed 同时激活时以 LSPosed 为准；但只有真正支持计划调度的
                // LSPosed 模块（写过程序化心跳）才算激活，旧模块/未重启的模块回退到 Root。
                try {
                    if (LspStatus.moduleActive() && LspStatus.scheduleActive()) {
                        return CH_LSPOSED;
                    }
                } catch (Throwable ignored) {
                }
                // 自动授权和手动 Root极速 都用 Root极速守护；普通 Root 仅手动选 Root 时才走
                if (AuthMode.ROOT_FAST.equals(AuthMode.get(c))
                        || AuthMode.AUTO.equals(AuthMode.get(c))) {
                    return CH_ROOT_FAST;
                }
                return CH_ROOT;
            }
            if (m == PrivShell.Mode.SHIZUKU) {
                return CH_SHIZUKU;
            }
        } catch (Throwable ignored) {
        }
        return CH_NONE;
    }

    /**
     * 写给 Shizuku 侧常驻服务（JinLiteService / jin_lite 守护）的计划 JSON：
     * 分组在这里就解析成实例键，守护进程只认 keys。
     */
    public static JSONArray liteJson(Context c) {
        JSONArray arr = new JSONArray();
        long now = System.currentTimeMillis();
        for (Plan p : load(c)) {
            try {
                java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>();
                if (p.byTags()) {
                    if (p.tags != null && !p.tags.isEmpty()) {
                        keys.addAll(SwipeFreezeTags.packagesForTags(c, new java.util.HashSet<>(p.tags)));
                    }
                } else if (p.apps != null) {
                    keys.addAll(p.apps);
                }
                boolean onceExpired = REPEAT_ONCE.equals(p.repeat) && nextFire(p, now) < 0;
                JSONObject o = new JSONObject();
                o.put("id", p.id == null ? "" : p.id);
                o.put("action", p.action);
                o.put("keys", new JSONArray(keys));
                o.put("repeat", p.repeat);
                o.put("h", p.hour);
                o.put("m", p.minute);
                o.put("y", p.year);
                o.put("mo", p.month);
                o.put("d", p.day);
                o.put("wd", p.weekdays);
                o.put("enabled", p.enabled && !onceExpired);
                arr.put(o);
            } catch (Throwable ignored) {
            }
        }
        return arr;
    }

    /** 写给 system_server 里 LSPosed hook 的 plans 数组。 */
    public static JSONArray hookJson(Context c) {
        JSONArray arr = new JSONArray();
        for (Plan p : load(c)) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", p.id == null ? "" : p.id);
                o.put("action", p.action);
                o.put("target", p.target);
                o.put("apps", new JSONArray(p.apps == null ? new ArrayList<String>() : p.apps));
                o.put("tags", new JSONArray(p.tags == null ? new ArrayList<String>() : p.tags));
                o.put("repeat", p.repeat);
                o.put("h", p.hour);
                o.put("m", p.minute);
                o.put("y", p.year);
                o.put("mo", p.month);
                o.put("d", p.day);
                o.put("wd", p.weekdays);
                // 单次计划过期后不再下发给 hook
                boolean onceExpired = REPEAT_ONCE.equals(p.repeat)
                        && nextFire(p, System.currentTimeMillis()) < 0;
                o.put("enabled", p.enabled && !onceExpired);
                arr.put(o);
            } catch (Throwable ignored) {
            }
        }
        return arr;
    }
}