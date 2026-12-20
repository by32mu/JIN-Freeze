package com.jin.freeze.core;

import android.content.Context;
import android.os.BatteryManager;
import android.os.SystemClock;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 冻结保护：冻结动作发生前同步判断一次，不做常驻监听、不轮询、不补冻。
 *
 * - 充电时不冻结：充电中任何冻结入口都不执行。
 * - 有通知不冻结：有活跃通知的应用跳过本次冻结（通知划掉后也不补冻）。
 *
 * 普通模式原先的「42 个系统关键应用永不冻结」名单已取消（2026-12-09 用户要求）：
 * 两种模式的冻结口径完全一致，系统应用可以正常加入列表、冻结、参与冻结/暂停互转。
 *
 * 通知必须借 root / Shizuku 通道查（普通 App 进程与 Dhizuku 都查不到其它应用的通知）；
 * 查询结果缓存 2 秒，一次批量冻结只起一次 shell，避免逐包 dumpsys 慢到卡顿。
 * 任何查询失败都按「没有通知」放行，避免保护失效导致应用永远冻不住。
 */
public final class FreezeProtect {

    /** 充电中所有冻结都不执行。 */
    public static final String KEY_CHARGING = "freeze_protect_charging";
    /** 有通知的应用跳过本次冻结。 */
    public static final String KEY_NOTIFY = "freeze_protect_notify";
    /** 正在前台使用的应用跳过本次冻结/暂停；除划卡外全部入口生效。 */
    public static final String KEY_FOREGROUND = "freeze_protect_foreground";
    public static final String KEY_VISIBLE = "freeze_protect_visible";
    public static final String KEY_MUSIC = "freeze_protect_music";
    public static final String KEY_CALL = "freeze_protect_call";
    public static final String KEY_RINGTONE = "freeze_protect_ringtone";
    public static final String KEY_RECORDING = "freeze_protect_recording";
    public static final String KEY_CAMERA = "freeze_protect_camera";
    public static final String KEY_VPN = "freeze_protect_vpn";
    public static final String KEY_ACCESSIBILITY = "freeze_protect_accessibility";
    public static final String KEY_IME = "freeze_protect_ime";
    public static final String KEY_AUTOFILL = "freeze_protect_autofill";
    /** 功能模式偏好键，与凚列表（freeze_list）里的 geek_mode 同一份 prefs。 */
    public static final String KEY_GEEK_MODE = "geek_mode";

    private static final long NOTIFY_CACHE_MS = 2000L;
    private static volatile long notifyAt;
    private static volatile Set<String> notifyPkgs = Collections.emptySet();
    private static volatile Set<String> shellCache;

    private FreezeProtect() {
    }

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(SwipeFreeze.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean chargingEnabled(Context c) {
        return c != null && prefs(c).getBoolean(KEY_CHARGING, false);
    }

    public static void setChargingEnabled(Context c, boolean on) {
        if (c != null) {
            prefs(c).edit().putBoolean(KEY_CHARGING, on).apply();
        }
    }

    public static boolean notifyEnabled(Context c) {
        return c != null && prefs(c).getBoolean(KEY_NOTIFY, false);
    }

    public static void setNotifyEnabled(Context c, boolean on) {
        if (c != null) {
            prefs(c).edit().putBoolean(KEY_NOTIFY, on).apply();
        }
    }

    public static boolean foregroundEnabled(Context c) {
        return c != null && prefs(c).getBoolean(KEY_FOREGROUND, false);
    }

    public static void setForegroundEnabled(Context c, boolean on) {
        if (c != null) {
            prefs(c).edit().putBoolean(KEY_FOREGROUND, on).apply();
        }
    }

    public static boolean boolEnabled(Context c, String key) {
        return c != null && prefs(c).getBoolean(key, false);
    }

    public static void setBoolEnabled(Context c, String key, boolean on) {
        if (c != null) {
            prefs(c).edit().putBoolean(key, on).apply();
        }
    }

    public static boolean visibleEnabled(Context c) { return boolEnabled(c, KEY_VISIBLE); }
    public static boolean musicEnabled(Context c) { return boolEnabled(c, KEY_MUSIC); }
    public static boolean callEnabled(Context c) { return boolEnabled(c, KEY_CALL); }
    public static boolean ringtoneEnabled(Context c) { return boolEnabled(c, KEY_RINGTONE); }
    public static boolean recordingEnabled(Context c) { return boolEnabled(c, KEY_RECORDING); }
    public static boolean cameraEnabled(Context c) { return boolEnabled(c, KEY_CAMERA); }
    public static boolean vpnEnabled(Context c) { return boolEnabled(c, KEY_VPN); }
    public static boolean accessibilityEnabled(Context c) { return boolEnabled(c, KEY_ACCESSIBILITY); }
    public static boolean imeEnabled(Context c) { return boolEnabled(c, KEY_IME); }
    public static boolean autofillEnabled(Context c) { return boolEnabled(c, KEY_AUTOFILL); }

    public static boolean anyExtraEnabled(Context c) {
        return c != null && (visibleEnabled(c) || musicEnabled(c) || callEnabled(c)
                || ringtoneEnabled(c) || recordingEnabled(c) || cameraEnabled(c)
                || vpnEnabled(c) || accessibilityEnabled(c) || imeEnabled(c)
                || autofillEnabled(c));
    }

    public static String extraJson(Context c) {
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            o.put("protectVisible", visibleEnabled(c));
            o.put("protectMusic", musicEnabled(c));
            o.put("protectCall", callEnabled(c));
            o.put("protectRingtone", ringtoneEnabled(c));
            o.put("protectRecording", recordingEnabled(c));
            o.put("protectCamera", cameraEnabled(c));
            o.put("protectVpn", vpnEnabled(c));
            o.put("protectAccessibility", accessibilityEnabled(c));
            o.put("protectIme", imeEnabled(c));
            o.put("protectAutofill", autofillEnabled(c));
        } catch (Throwable ignored) {
        }
        return o.toString();
    }

    /** 桌面 / 系统界面 / 输入法等壳包：不算“正在使用的前台应用”。 */
    public static Set<String> shellPackages(Context c) {
        Set<String> cached = shellCache;
        if (cached != null) {
            return cached;
        }
        Set<String> out = new HashSet<>();
        out.add("com.android.systemui");
        out.add("com.android.launcher");
        out.add("com.android.launcher3");
        out.add("com.miui.home");
        out.add("com.android.settings");
        out.add("com.android.permissioncontroller");
        out.add("com.google.android.permissioncontroller");
        out.add("com.android.packageinstaller");
        out.add("com.google.android.packageinstaller");
        out.add("com.android.intentresolver");
        out.add("com.google.android.intentresolver");
        out.add("com.android.documentsui");
        out.add("com.android.phone");
        out.add("com.android.server.telecom");
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            android.content.Intent home = new android.content.Intent(
                    android.content.Intent.ACTION_MAIN);
            home.addCategory(android.content.Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = pm.resolveActivity(home,
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null
                    && ri.activityInfo.packageName != null) {
                out.add(ri.activityInfo.packageName);
            }
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            c.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                for (android.view.inputmethod.InputMethodInfo info : imm.getEnabledInputMethodList()) {
                    if (info != null && info.getPackageName() != null) {
                        out.add(info.getPackageName());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        out.remove(c.getPackageName());
        shellCache = out;
        return out;
    }

    public static boolean foregroundMatches(Set<String> fgSkip, String key) {
        if (fgSkip == null || fgSkip.isEmpty() || key == null || key.isEmpty()) {
            return false;
        }
        return fgSkip.contains(key) || fgSkip.contains(packageOf(key));
    }

    /**
     * 当前该跳过的前台实例键集合（返回空集合 = 没开保护或查不到，放行）。
     * 除划卡外的冻结/暂停入口在冻结前查一次；划卡允许强行冻结。
     */
    public static Set<String> foregroundSkipKeys(Context c) {
        if (c == null || !foregroundEnabled(c)) {
            return Collections.emptySet();
        }
        String raw = daemonForegroundRaw(c);
        Set<String> out = parseForegroundJson(c, raw);
        return out == null ? Collections.emptySet() : out;
    }

    /** 有可见窗口的非前台应用（分屏 / 小窗 / 画中画）实例键；不含正在打开的前台应用。 */
    public static Set<String> visibleWindowKeys(Context c) {
        if (c == null || !visibleEnabled(c)) {
            return Collections.emptySet();
        }
        String raw = daemonForegroundRaw(c);
        Set<String> out = parseVisibleJson(c, raw);
        if (out == null || out.isEmpty()) {
            return Collections.emptySet();
        }
        // 正在打开的前台应用归「前台时不压制」管，这里剔除，避免两个开关重叠
        Set<String> fg = parseForegroundJson(c, raw);
        if (fg != null && !fg.isEmpty()) {
            java.util.Iterator<String> it = out.iterator();
            while (it.hasNext()) {
                String k = it.next();
                if (foregroundMatches(fg, k)) {
                    it.remove();
                }
            }
        }
        return out;
    }

    private static String daemonForegroundRaw(Context c) {
        String mode = AuthMode.get(c);
        String raw = "";
        if (AuthMode.ROOT_FAST.equals(mode) || AuthMode.AUTO.equals(mode)) {
            try {
                raw = RootFastLite.requestForegroundInfo(c);
            } catch (Throwable ignored) {
            }
        }
        if (raw == null || raw.isEmpty()) {
            if (AuthMode.SHIZUKU.equals(mode) || AuthMode.AUTO.equals(mode)) {
                try {
                    raw = ShizukuLite.foregroundInfo(c);
                } catch (Throwable ignored) {
                }
            }
        }
        if (raw != null && !raw.isEmpty()) {
            return raw;
        }
        if (!AuthMode.DHIZUKU.equals(mode)) {
            return dumpsysForegroundRaw(c);
        }
        return "";
    }

    private static Set<String> parseForegroundJson(Context c, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptySet();
        }
        try {
            org.json.JSONObject o = new org.json.JSONObject(raw);
            Set<String> shell = shellPackages(c);
            String self = c.getPackageName();
            Set<String> out = new HashSet<>();
            java.util.LinkedHashSet<String> vis = new java.util.LinkedHashSet<>();
            String cur = o.optString("cur", "").trim();
            String last = o.optString("lastReal", "").trim();
            String curPkg = packageOf(cur);
            if (!cur.isEmpty()) {
                if (self.equals(curPkg)) {
                    addIfReal(out, shell, self, last);
                } else if (!shell.contains(curPkg)) {
                    addIfReal(out, shell, self, cur);
                } else {
                    // 锁屏后栈顶为 SystemUI 等壳包：沿用最后一个真实应用
                    addIfReal(out, shell, self, last);
                }
            } else {
                addIfReal(out, shell, self, last);
            }
            return out;
        } catch (Throwable t) {
            return Collections.emptySet();
        }
    }

    private static Set<String> parseVisibleJson(Context c, String raw) {
        Set<String> out = new HashSet<>();
        if (raw == null || raw.trim().isEmpty()) {
            return out;
        }
        try {
            org.json.JSONObject o = new org.json.JSONObject(raw);
            Set<String> shell = shellPackages(c);
            String self = c.getPackageName();
            org.json.JSONArray arr = o.optJSONArray("visible");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    addIfReal(out, shell, self, arr.optString(i, "").trim());
                }
            }
            // 栈顶也算有可见窗口（个别 ROM 可见任务列表为空时兜底）
            String cur = o.optString("cur", "").trim();
            if (!cur.isEmpty() && !self.equals(packageOf(cur))) {
                addIfReal(out, shell, self, cur);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void addIfReal(Set<String> out, Set<String> shell, String self, String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        String pkg = packageOf(key);
        if (pkg.isEmpty() || self.equals(pkg) || shell.contains(pkg)) {
            return;
        }
        out.add(key);
    }

    /**
     * 守护不可用时的兜底：解析 dumpsys activity activities 的栈顶/可见任务。
     * 凚已在前台时，按任务顺序取紧随其后的第一个任务；若那是桌面等壳包则视为无前台可跳。
     */
    private static String dumpsysForegroundRaw(Context c) {
        try {
            PrivShell.Result r = PrivShell.exec(
                    "dumpsys activity activities 2>/dev/null | grep -E "
                            + "'mResumedActivity|ResumedActivity|\\* Task\\{'", 10);
            if (r == null || r.out == null || r.out.trim().isEmpty()) {
                return "";
            }
            String resumedPkg = "";
            int resumedUser = 0;
            java.util.LinkedHashMap<String, String> taskOrder = new java.util.LinkedHashMap<>();
            Set<String> visible = new java.util.LinkedHashSet<>();
            java.util.regex.Pattern resumedPat = java.util.regex.Pattern.compile(
                    "\\su(\\d+)\\s+([A-Za-z0-9_.]+)/");
            java.util.regex.Pattern pkgPat = java.util.regex.Pattern.compile(
                    "(?:A=\\d+:|I=)([A-Za-z0-9_.]+)(?:/|[\\s}])");
            java.util.regex.Pattern userPat = java.util.regex.Pattern.compile("\\bU=(\\d+)");
            java.util.regex.Pattern idPat = java.util.regex.Pattern.compile("#(\\d+)");
            for (String line : r.out.split("\n")) {
                if (line.contains("mResumedActivity:") || line.contains("ResumedActivity:")) {
                    if (resumedPkg.isEmpty()) {
                        java.util.regex.Matcher m = resumedPat.matcher(line);
                        if (m.find()) {
                            try {
                                resumedUser = Integer.parseInt(m.group(1));
                            } catch (Throwable ignored) {
                            }
                            resumedPkg = m.group(2);
                        }
                    }
                    continue;
                }
                if (!line.contains("* Task{")) {
                    continue;
                }
                java.util.regex.Matcher pm = pkgPat.matcher(line);
                if (!pm.find()) {
                    continue;
                }
                String pkg = pm.group(1);
                if (pkg.equals("??") || pkg.isEmpty()) {
                    continue;
                }
                int u = 0;
                java.util.regex.Matcher um = userPat.matcher(line);
                if (um.find()) {
                    try {
                        u = Integer.parseInt(um.group(1));
                    } catch (Throwable ignored) {
                    }
                }
                String id = line;
                java.util.regex.Matcher im = idPat.matcher(line);
                if (im.find()) {
                    id = im.group(1);
                }
                String key = u == 0 ? pkg : pkg + "@" + u;
                if (!taskOrder.containsKey(id)) {
                    taskOrder.put(id, key);
                }
                if (line.contains("visible=true")) {
                    visible.add(key);
                }
            }
            String self = c.getPackageName();
            String cur = resumedPkg.isEmpty() ? "" : (resumedUser == 0
                    ? resumedPkg : resumedPkg + "@" + resumedUser);
            String lastReal = "";
            if (self.equals(packageOf(cur))) {
                boolean afterSelf = false;
                for (String k : taskOrder.values()) {
                    if (!afterSelf) {
                        if (self.equals(packageOf(k))) {
                            afterSelf = true;
                        }
                        continue;
                    }
                    String p = packageOf(k);
                    if (self.equals(p)) {
                        continue;
                    }
                    if (shellPackages(c).contains(p)) {
                        break;
                    }
                    lastReal = k;
                    break;
                }
            }
            org.json.JSONObject out = new org.json.JSONObject();
            out.put("cur", cur);
            out.put("lastReal", lastReal);
            out.put("visible", new org.json.JSONArray(visible));
            return out.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** 当前是否正在充电（电池服务，毫秒级）。 */
    public static boolean isCharging(Context c) {
        if (c == null) {
            return false;
        }
        try {
            BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
            return bm != null && bm.isCharging();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 当前进程能否查其它应用的通知：
     * root / Shizuku 通道可以；Dhizuku 只有 DPM 权限，查不到。
     */
    public static boolean canQueryNotifications(Context c) {
        if (c == null || AuthMode.DHIZUKU.equals(AuthMode.get(c))) {
            return false;
        }
        PrivShell.Mode m = PrivShell.peek();
        return m == PrivShell.Mode.ROOT || m == PrivShell.Mode.SHIZUKU;
    }

    /** 功能模式：true = 极客（全部功能不限制），false = 普通（精简部分功能）。 */
    public static boolean geekMode(Context c) {
        return c == null || prefs(c).getBoolean(KEY_GEEK_MODE, true);
    }

    private static volatile long extraAt;
    private static volatile int extraMask;
    private static volatile Map<String, String> extraMap = Collections.emptyMap();

    private static int extraMask(Context c) {
        int m = 0;
        if (musicEnabled(c)) m |= 1;
        if (recordingEnabled(c)) m |= 8;
        if (vpnEnabled(c)) m |= 32;
        if (accessibilityEnabled(c)) m |= 64;
        return m;
    }

    /**
     * 播放音乐 / 通话 / 铃声 / 录音 / 相机 / VPN / 无障碍 / 输入法 / 自动填充
     * 当前命中的应用 → 跳过原因。一次调用只起一个 shell，结果缓存 800ms。
     */
    public static Map<String, String> extraProtectReasons(Context c) {
        if (c == null || AuthMode.DHIZUKU.equals(AuthMode.get(c))) {
            return Collections.emptyMap();
        }
        int mask = extraMask(c);
        if (mask == 0) {
            return Collections.emptyMap();
        }
        long now = SystemClock.elapsedRealtime();
        Map<String, String> cached = extraMap;
        if (cached != null && extraMask == mask && now - extraAt < 800L) {
            return cached;
        }
        Map<String, String> out = queryExtra(c, mask);
        extraMap = out;
        extraMask = mask;
        extraAt = now;
        return out;
    }

    private static Map<String, String> queryExtra(Context c, int mask) {
        Map<String, String> out = new LinkedHashMap<>();
        boolean needAudio = (mask & (1 | 2 | 4 | 8)) != 0;
        boolean needTelecom = (mask & (2 | 4)) != 0;
        boolean needCamera = (mask & 16) != 0;
        boolean needVpn = (mask & 32) != 0;
        boolean needAcc = (mask & 64) != 0;
        boolean needIme = (mask & 128) != 0;
        boolean needAutofill = (mask & 256) != 0;
        boolean needPs = needVpn || needAudio;
        StringBuilder s = new StringBuilder();
        if (needPs) {
            s.append("echo @@PS@@; ps -A -o UID,PID,NAME 2>/dev/null; ");
        }
        if (needAudio) {
            s.append("echo @@AUDIO@@; _a=$(dumpsys audio 2>/dev/null); ")
                    .append("printf '%s\\n' \"$_a\" | sed -n '/^  players:/,/ducked players/p'; ")
                    .append("printf '%s\\n' \"$_a\" | grep -E 'mode = MODE_|rec (start|update|stop)'; ");
        }
        if (needTelecom) {
            s.append("echo @@TELECOM@@; dumpsys telecom 2>/dev/null | ")
                    .append("sed -n '/^  mCalls:/,/^  mCallAudioManager:/p'; ");
        }
        if (needCamera) {
            s.append("echo @@CAMERA@@; dumpsys media.camera 2>/dev/null | ")
                    .append("sed -n '/Active Camera Clients:/,/Allowed user IDs/p'; ");
        }
        if (needVpn) {
            s.append("echo @@VPN_ON@@; settings get secure always_on_vpn_app 2>/dev/null; ")
                    .append("echo @@CONN@@; dumpsys connectivity 2>/dev/null | ")
                    .append("sed -n '/Current Networks:/,/Current per-app/p'; ");
        }
        if (needAcc) {
            s.append("echo @@ACC@@; dumpsys accessibility 2>/dev/null | ")
                    .append("sed -n '/Bound services:/,/Client list info:/p'; ");
        }
        if (needIme) {
            s.append("echo @@IME@@; dumpsys input_method 2>/dev/null | ")
                    .append("grep -E 'mCurMethodId=|mCurId=|mEnabledInputMethodsStrCache='; ");
        }
        if (needAutofill) {
            s.append("echo @@AUTOFILL@@; settings get secure autofill_service 2>/dev/null; ");
        }
        PrivShell.Result r = PrivShell.exec(s.toString(), 12);
        if (r == null || r.out == null) {
            return out;
        }
        Map<String, StringBuilder> sec = new HashMap<>();
        String cur = "";
        for (String line : r.out.split("\n")) {
            if (line.startsWith("@@") && line.endsWith("@@")) {
                cur = line;
                sec.computeIfAbsent(cur, k -> new StringBuilder());
                continue;
            }
            StringBuilder b = sec.get(cur);
            if (b != null) {
                b.append(line).append('\n');
            }
        }
        ProtectParse.UidLookup lookup = null;
        if (needPs) {
            lookup = ProtectParse.mapLookup(ProtectParse.parsePsUidMap(text(sec, "@@PS@@")));
        }
        Set<String> phone = phonePackages(c);
        String audio = text(sec, "@@AUDIO@@");
        if ((mask & 1) != 0) {
            for (String p : ProtectParse.musicPkgs(audio, lookup)) {
                out.putIfAbsent(p, REASON_MUSIC);
            }
        }
        if ((mask & 2) != 0) {
            for (String p : ProtectParse.callPkgs(text(sec, "@@TELECOM@@"), audio, phone)) {
                out.putIfAbsent(p, REASON_CALL);
            }
        }
        if ((mask & 4) != 0) {
            for (String p : ProtectParse.ringtonePkgs(audio, lookup, phone)) {
                out.putIfAbsent(p, REASON_RINGTONE);
            }
        }
        if ((mask & 8) != 0) {
            for (String p : ProtectParse.recordingPkgs(audio)) {
                out.putIfAbsent(p, REASON_RECORDING);
            }
        }
        if ((mask & 16) != 0) {
            for (String p : ProtectParse.cameraPkgs(text(sec, "@@CAMERA@@"))) {
                out.putIfAbsent(p, REASON_CAMERA);
            }
        }
        if ((mask & 32) != 0) {
            for (String p : ProtectParse.vpnPkgs(text(sec, "@@CONN@@"),
                    text(sec, "@@VPN_ON@@"), lookup)) {
                out.putIfAbsent(p, REASON_VPN);
            }
        }
        if ((mask & 64) != 0) {
            for (String p : ProtectParse.accessibilityPkgs(text(sec, "@@ACC@@"))) {
                out.putIfAbsent(p, REASON_ACCESSIBILITY);
            }
        }
        if ((mask & 128) != 0) {
            for (String p : ProtectParse.inputMethodPkgs(text(sec, "@@IME@@"))) {
                out.putIfAbsent(p, REASON_IME);
            }
        }
        if ((mask & 256) != 0) {
            String p = ProtectParse.autofillPkg(text(sec, "@@AUTOFILL@@"));
            if (p != null) {
                out.putIfAbsent(p, REASON_AUTOFILL);
            }
        }
        return out;
    }

    private static String text(Map<String, StringBuilder> sec, String tag) {
        StringBuilder b = sec.get(tag);
        return b == null ? "" : b.toString();
    }

    private static Set<String> phonePackages(Context c) {
        Set<String> out = new HashSet<>();
        out.add("com.android.phone");
        out.add("com.android.server.telecom");
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            android.content.Intent dial = new android.content.Intent(android.content.Intent.ACTION_DIAL);
            android.content.pm.ResolveInfo ri = pm.resolveActivity(dial,
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                out.add(ri.activityInfo.packageName);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * 本次冻结是否该跳过：返回 null = 放行，否则返回原因。
     * 必须在 IO 线程调用（可能要起一次 shell 查通知 / 系统状态）。
     */
    public static String skipReason(Context c, String key) {
        return skipReason(c, key, extraProtectReasons(c));
    }

    public static String skipReason(Context c, String key, Map<String, String> extra) {
        if (c == null || key == null || key.isEmpty()) {
            return null;
        }
        if (chargingEnabled(c) && isCharging(c)) {
            return REASON_CHARGING;
        }
        if (notifyEnabled(c) && activeNotificationPkgs(c).contains(packageOf(key))) {
            return REASON_NOTIFY;
        }
        if (extra != null) {
            String r = extra.get(packageOf(key));
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    public static final String REASON_CHARGING = "charging";
    public static final String REASON_NOTIFY = "notification";
    public static final String REASON_FOREGROUND = "foreground";
    public static final String REASON_VISIBLE = "visible";
    public static final String REASON_MUSIC = "music";
    public static final String REASON_CALL = "call";
    public static final String REASON_RINGTONE = "ringtone";
    public static final String REASON_RECORDING = "recording";
    public static final String REASON_CAMERA = "camera";
    public static final String REASON_VPN = "vpn";
    public static final String REASON_ACCESSIBILITY = "accessibility";
    public static final String REASON_IME = "ime";
    public static final String REASON_AUTOFILL = "autofill";

    /** 跳过原因给用户看的中文。 */
    public static String reasonText(String reason) {
        if (REASON_CHARGING.equals(reason)) return "充电中";
        if (REASON_NOTIFY.equals(reason)) return "有通知";
        if (REASON_FOREGROUND.equals(reason)) return "当前应用";
        if (REASON_VISIBLE.equals(reason)) return "分屏/小窗/画中画";
        if (REASON_MUSIC.equals(reason)) return "正在播放";
        if (REASON_CALL.equals(reason)) return "通话中";
        if (REASON_RINGTONE.equals(reason)) return "播放铃声";
        if (REASON_RECORDING.equals(reason)) return "正在录音";
        if (REASON_CAMERA.equals(reason)) return "正在使用相机";
        if (REASON_VPN.equals(reason)) return "已连接VPN";
        if (REASON_ACCESSIBILITY.equals(reason)) return "无障碍服务";
        if (REASON_IME.equals(reason)) return "输入法服务";
        if (REASON_AUTOFILL.equals(reason)) return "自动填充服务";
        return "";
    }

    /** 当前有活跃通知的包名集合；查不到返回空集合（放行）。 */
    public static Set<String> activeNotificationPkgs(Context c) {
        long now = SystemClock.elapsedRealtime();
        if (now - notifyAt < NOTIFY_CACHE_MS) {
            return notifyPkgs;
        }
        Set<String> out = new HashSet<>();
        if (canQueryNotifications(c)) {
            PrivShell.Result r = PrivShell.exec(
                    "dumpsys notification --noredact 2>/dev/null | grep -o 'pkg=[^ ]*'", 10);
            if (r != null && r.out != null && r.code == 0) {
                for (String line : r.out.split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("pkg=") && t.length() > 4) {
                        out.add(t.substring(4).trim());
                    }
                }
            }
        }
        notifyPkgs = out;
        notifyAt = now;
        return out;
    }

    /** 实例键（pkg 或 pkg@用户）取纯包名。 */
    public static String packageOf(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }
}
