package com.jin.freeze.core.dhizuku;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.util.Log;

import com.jin.freeze.core.PrivShell;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Dhizuku 暂停/恢复执行与暂停状态查询组件。 */
final class DhizukuSuspendOps {

    private static final String TAG = "JinPm";

    private DhizukuSuspendOps() {
    }

static PrivShell.Result suspend(Context c, String pkg, String label) {
        DhizukuGate.remember(c);
        return setSuspended(pkg, true);
    }

static PrivShell.Result unsuspend(Context c, String pkg) {
        DhizukuGate.remember(c);
        return setSuspended(pkg, false);
    }

private static PrivShell.Result setSuspended(String pkg, boolean suspended) {
        // 与 Hail 的 HDhizuku.setAppSuspended 对齐：校验通过后只保留一次 DPM binder 调用，
        // 不再每个应用都重复 init / isPermissionGranted / getDelegatedScopes（批量暂停会慢很多）。
        if (!DhizukuGate.ready()) {
            return new PrivShell.Result(1, "error: dhizuku not authorized", false);
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                DevicePolicyManager dpm = DhizukuGate.dpm();
                if (dpm == null) {
                    return new PrivShell.Result(1, "error: dhizuku no dpm", false);
                }
                String[] failed = dpm.setPackagesSuspended(null, new String[]{pkg}, suspended);
                if (failed == null || failed.length == 0) {
                    return new PrivShell.Result(0, "", false);
                }
                return new PrivShell.Result(1, "error: dhizuku rejected " + pkg, false);
            } catch (SecurityException se) {
                // 授权/委托被撤销或进程重建：清缓存完整再验证一次，仍失败就报错
                DhizukuGate.invalidateReady();
                if (attempt == 0 && DhizukuGate.ready()) {
                    continue;
                }
                Log.w(TAG, "dhizuku setPackagesSuspended denied: " + pkg, se);
                return new PrivShell.Result(1, "error: dhizuku failed " + pkg, false);
            } catch (Throwable t) {
                Log.w(TAG, "dhizuku setPackagesSuspended failed: " + pkg, t);
                return new PrivShell.Result(1, "error: dhizuku failed " + pkg, false);
            }
        }
        return new PrivShell.Result(1, "error: dhizuku failed " + pkg, false);
    }

static Set<String> setSuspendedBatch(Context c, Collection<String> pkgs, boolean suspended) {
        DhizukuGate.remember(c);
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
        if (pkgs != null) {
            for (String p : pkgs) {
                if (p != null && !p.isEmpty()) {
                    all.add(p);
                }
            }
        }
        if (all.isEmpty()) {
            return new HashSet<>();
        }
        if (!DhizukuGate.ready()) {
            return new HashSet<>(all);
        }
        String[] arr = all.toArray(new String[0]);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                DevicePolicyManager dpm = DhizukuGate.dpm();
                if (dpm == null) {
                    return new HashSet<>(all);
                }
                String[] failed = dpm.setPackagesSuspended(null, arr, suspended);
                Set<String> out = new HashSet<>();
                if (failed != null) {
                    for (String f : failed) {
                        if (f != null) {
                            out.add(f);
                        }
                    }
                }
                return out;
            } catch (SecurityException se) {
                DhizukuGate.invalidateReady();
                if (attempt == 0 && DhizukuGate.ready()) {
                    continue;
                }
                Log.w(TAG, "dhizuku batch setPackagesSuspended denied", se);
                return new HashSet<>(all);
            } catch (Throwable t) {
                Log.w(TAG, "dhizuku batch setPackagesSuspended failed", t);
                return new HashSet<>(all);
            }
        }
        return new HashSet<>(all);
    }

static Boolean isSuspended(Context c, String pkg) {
        DhizukuGate.remember(c);
        if (DhizukuGate.app() == null || pkg == null) {
            return null;
        }
        try {
            // 隐藏的应用在默认查询里等同未安装，必须带 MATCH_UNINSTALLED_PACKAGES 才能读到暂停位；
            // 否则隐藏后会读成 null，刷新时把暂停缓存清掉，暂停标就退回雪花。
            ApplicationInfo ai = DhizukuGate.app().getPackageManager().getApplicationInfo(pkg,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (ai.flags & ApplicationInfo.FLAG_SUSPENDED) != 0;
        } catch (Throwable t) {
            return null;
        }
    }

static Set<String> suspendedAmong(Context c, Collection<String> pkgs) {
        Map<String, Boolean> map = suspendedMap(c, pkgs);
        if (map == null) {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<>();
        for (Map.Entry<String, Boolean> e : map.entrySet()) {
            if (Boolean.TRUE.equals(e.getValue())) {
                result.add(e.getKey());
            }
        }
        return result;
    }

static Map<String, Boolean> suspendedMap(Context c, Collection<String> pkgs) {
        DhizukuGate.remember(c);
        if (DhizukuGate.app() == null || pkgs == null) {
            return null;
        }
        Map<String, Boolean> result = new HashMap<>();
        try {
            PackageManager pm = DhizukuGate.app().getPackageManager();
            for (String p : pkgs) {
                if (p == null || p.isEmpty()) {
                    continue;
                }
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(
                            p, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    result.put(p, (ai.flags & ApplicationInfo.FLAG_SUSPENDED) != 0);
                } catch (PackageManager.NameNotFoundException e) {
                    result.put(p, false);
                }
            }
            return result;
        } catch (Throwable t) {
            return null;
        }
    }
}
