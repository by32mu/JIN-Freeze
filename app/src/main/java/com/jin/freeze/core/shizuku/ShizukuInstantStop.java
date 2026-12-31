package com.jin.freeze.core.shizuku;

import android.content.Context;

import com.jin.freeze.core.AppKey;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.lsp.SwipeFreezeTags;
import com.jin.freeze.core.lsp.tomb.TombConfig;

import java.util.HashSet;
import java.util.Set;

/**
 * 即停(Shizuku) 的共享口径：
 * - 只处理列表内、主用户、命中「即停按分组执行」且不在「不执行即停」名单的应用；
 * - 系统应用默认不参与，只有加入「执行即停的系统应用」才处理；
 * - 通道互斥：LSPosed 即停Lite开启时由 LSPosed 接管，Shizuku 目标为空。
 */
public final class ShizukuInstantStop {

    private ShizukuInstantStop() {
    }

    /** 即停(Shizuku) 全版本可用：Android 14+ 用 am freeze，以下用兼容强停。 */
    public static boolean supported() {
        return true;
    }

    /** Android 14 以下兼容模式：Shizuku 强停（force-stop），不是进程冻结。 */
    public static boolean legacyCompat() {
        return android.os.Build.VERSION.SDK_INT < 34;
    }

    /**
     * 当前设备实际能力：Android 14 以下，或系统关闭 cached_apps_freezer
     * （如部分 HyperOS 把 use_freezer 固定为 false）都按即止显示。
     */
    public static boolean compatMode(Context c) {
        if (legacyCompat()) {
            return true;
        }
        if (c == null) {
            return false;
        }
        try {
            String v = android.provider.Settings.Global.getString(
                    c.getContentResolver(), "cached_apps_freezer");
            if ("disabled".equalsIgnoreCase(v)) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static boolean switchOn(Context c) {
        return c != null && supported() && ShizukuLite.instantStopEnabled(c);
    }

    public static boolean effectiveEnabled(Context c) {
        if (c == null || !supported() || !ShizukuLite.instantStopEnabled(c)) {
            return false;
        }
        // Shizuku 已卸载/未授权/服务未运行时，开关虽然还记着，但通道实际不可用，不显示 S 标识也不下发目标。
        if (!ShizukuGate.installed(c) || !ShizukuGate.authorized() || !ShizukuGate.available(c)) {
            return false;
        }
        // 三通道互斥优先级：LSPosed 即停Lite → RootFlash → Shizuku。
        if (!TombConfig.tombMode(c).isEmpty()) {
            return false;
        }
        if (com.jin.freeze.core.auth.root.RootFlashInstantStop.effectiveEnabled(c)) {
            return false;
        }
        return true;
    }

    /** 当前实际交给 Shizuku 通道即停的主用户包名集合。 */
    public static Set<String> targets(Context c) {
        Set<String> out = new HashSet<>();
        if (!effectiveEnabled(c)) {
            return out;
        }
        Set<String> raw = SwipeFreezeTags.packagesForTags(c, TombConfig.tombSelectedTags(c));
        Set<String> exempt = TombConfig.tombExemptKeys(c);
        Set<String> systemAllowed = TombConfig.tombSystemKeys(c);
        Set<String> hidden = HideSupport.hiddenIntentKeys(c);
        String self = c.getPackageName();
        for (String key : raw) {
            if (key == null || key.isEmpty()) {
                continue;
            }
            String pkg = AppKey.packagePart(key);
            int user = AppKey.userIdPart(key);
            if (user != 0 || pkg.isEmpty() || self.equals(pkg)) {
                continue;
            }
            if (containsKey(exempt, key, pkg, user) || containsKey(hidden, key, pkg, user)) {
                continue;
            }
            if (SwipeFreezeTags.isSystemApp(c, pkg)
                    && !containsKey(systemAllowed, key, pkg, user)) {
                continue;
            }
            out.add(pkg);
        }
        return out;
    }

    public static boolean isTarget(Context c, String pkg, int userId) {
        return c != null && userId == 0 && pkg != null && !pkg.isEmpty()
                && targets(c).contains(pkg);
    }

    public static void clearThawStats(Context c, String key) {
        ShizukuLite.clearInstantThawStats(c, key);
    }

    private static boolean containsKey(Set<String> set, String key, String pkg, int user) {
        return set != null && (set.contains(key) || set.contains(pkg)
                || set.contains(AppKey.keyOf(pkg, user))
                || set.contains(AppKey.instanceKey(pkg, user)));
    }
}