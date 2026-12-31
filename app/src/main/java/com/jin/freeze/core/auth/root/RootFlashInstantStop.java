package com.jin.freeze.core.auth.root;

import android.content.Context;

import com.jin.freeze.core.AppKey;
import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.lsp.SwipeFreezeTags;
import com.jin.freeze.core.lsp.tomb.TombConfig;

import java.util.HashSet;
import java.util.Set;

/**
 * 即停(RootFlash) 的共享口径：
 * - 只处理列表内、主用户、命中「即停按分组执行」且不在「不执行即停」名单的应用；
 * - 系统应用默认不参与，只有加入「执行即停的系统应用」才处理；
 * - 通道互斥优先级：LSPosed 即停Lite → RootFlash → Shizuku。
 */
public final class RootFlashInstantStop {

    private RootFlashInstantStop() {
    }

    /** RootFlash 即停全版本可用：Android 14+ 用 am freeze，以下自动回退即止强停。 */
    public static boolean supported() {
        return true;
    }

    public static boolean legacyCompat() {
        return android.os.Build.VERSION.SDK_INT < 34;
    }

    /**
     * 当前设备实际能力：Root 能直接写 cgroup.freeze 就显示即停；
     * 否则 Android 14 以下按即止，Android 14+ 看系统冻结器开关，系统也关闭时才回退即止。
     */
    public static boolean compatMode(Context c) {
        if (RootFastLite.rootCgroupFreezeAvailable(c)) {
            return false;
        }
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
        return c != null && supported() && RootFastLite.instantStopEnabled(c);
    }

    private static boolean channelAvailable(Context c) {
        String auth = AuthMode.get(c);
        if (!AuthMode.ROOT_FAST.equals(auth) && !AuthMode.AUTO.equals(auth)) {
            return false;
        }
        return PrivShell.peek() == PrivShell.Mode.ROOT;
    }

    public static boolean effectiveEnabled(Context c) {
        if (c == null || !supported() || !RootFastLite.instantStopEnabled(c)) {
            return false;
        }
        if (!channelAvailable(c)) {
            return false;
        }
        // 三通道互斥优先级：LSPosed 即停Lite → RootFlash → Shizuku。
        if (!TombConfig.tombMode(c).isEmpty()) {
            return false;
        }
        return true;
    }

    /** 当前实际交给 RootFlash 通道即停的主用户包名集合。 */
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
        RootFastLite.clearInstantThawStats(c, key);
    }

    private static boolean containsKey(Set<String> set, String key, String pkg, int user) {
        return set != null && (set.contains(key) || set.contains(pkg)
                || set.contains(AppKey.keyOf(pkg, user))
                || set.contains(AppKey.instanceKey(pkg, user)));
    }
}