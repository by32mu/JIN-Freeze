package com.jin.freeze.core.dhizuku;
import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.shizuku.ShizukuGate;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.rosan.dhizuku.api.Dhizuku;
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Dhizuku（Device Owner 代理）通道：无 root / Shizuku 时用设备所有者权限
 * 暂停（suspend）/恢复应用。委托 DELEGATION_PACKAGE_ACCESS 后在本进程直接调
 * DevicePolicyManager.setPackagesSuspended(null, ...)，与 Hail 同款接法。
 *
 * 限制：
 * - 只能「暂停」，做不到 pm disable-user 停用（对应凚的暂停态：图标置灰 + 暂停标识）。
 * - 委托权限自 Android 8.0 起，API 24/25 上此通道不可用。
 * - 设备所有者只作用 user 0，分身（userId≠0）不受影响。
 */
public final class DhizukuGate {

    public static final String PKG = "com.rosan.dhizuku";
    private static final String PREFS = "dhizuku_gate";
    private static final String KEY_GRANTED = "authorized";
    private static final String TAG = "JinPm";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static Context app() {
        return DhizukuServiceStatus.app();
    }

    static void setReadyCache(boolean v) {
        DhizukuServiceStatus.setReadyCache(v);
    }

    static void markProviderSeen() {
        DhizukuServiceStatus.markProviderSeen();
    }

    static void remember(Context c) {
        DhizukuServiceStatus.remember(c);
    }

    /** 用户是否真的在 Dhizuku 弹窗里点过「允许」（与 ShizukuGate 同口径）。 */
    public static boolean authorized(Context c) {
        return DhizukuAuthFlow.authorized(c);
    }

    /**
     * 用 Dhizuku 服务端的真实授权状态校正本地记录。
     * 用户在 Dhizuku 应用里撤销授权后，本地布尔值不会自己变，必须主动核对一次，
     * 否则凚会一直显示「Dhizuku 授权」并挡住重新申请 Shizuku。
     * 服务连不上（init 失败）时保持原记录，避免临时不可用被误判成撤销。
     */
    public static void refresh(Context c) {
        DhizukuAuthFlow.refresh(c);
    }

    /** 授权变了 / binder 调用失败后清缓存，下一次操作重新校验一次。 */
    static void invalidateReady() {
        DhizukuServiceStatus.invalidateReady();
    }

    static DevicePolicyManager dpm() {
        return DhizukuServiceStatus.dpm();
    }

    public static boolean installed(Context c) {
        return DhizukuServiceStatus.installed(c);
    }

    /** Dhizuku 服务可连通（不代表已授权给凚）；以官方 API 的 init 结果为准，不写死包名。 */
    public static boolean available(Context c) {
        return DhizukuServiceStatus.available(c);
    }

    static boolean init() {
        return DhizukuServiceStatus.init();
    }

    /** Dhizuku 服务连通且凚已被授权（含委托权限可用性）。 */
    static boolean ready() {
        return DhizukuServiceStatus.ready();
    }

    static boolean ensureDelegation() {
        return DhizukuServiceStatus.ensureDelegation();
    }

    /**
     * 当前是否该走 Dhizuku 通道。
     * - 手动选了 Dhizuku：只要还授权就只走 Dhizuku；明确被撤销/卸载才回退自动。
     * - 自动：仅在 root/Shizuku 都不可用时才兜底。
     */
    public static boolean only(Context c) {
        return DhizukuChannelPolicy.only(c);
    }


    /**
     * 快捷方式热路径用：AUTO 模式下如果设备根本没装 Dhizuku，直接判 false，
     * 不为了确认「不是 Dhizuku-only」去触发 PrivShell.mode() 的 su 探测（实测 95ms）。
     */
    public static boolean onlyFast(Context c) {
        return DhizukuChannelPolicy.onlyFast(c);
    }


    /** 向 Dhizuku 发一次授权请求；已授权时直接回调不弹窗。 */
    public static void requestAnyway(Runnable onDone) {
        DhizukuAuthFlow.requestAnyway(onDone);
    }


    /** 暂停一个包。label 用不上（DPM 通道只有系统默认提示框）。 */
    public static PrivShell.Result suspend(Context c, String pkg, String label) {
        return DhizukuSuspendOps.suspend(c, pkg, label);
    }


    public static PrivShell.Result unsuspend(Context c, String pkg) {
        return DhizukuSuspendOps.unsuspend(c, pkg);
    }


    

    /**
     * 批量暂停/恢复：与 Hail 相同，一次 DPM binder 调用传入整个包数组，避免逐包循环。
     * 返回 DPM 拒绝的包集合（空集合=全部成功；授权不可用/异常时返回全部输入包）。
     */
    public static Set<String> setSuspendedBatch(Context c, Collection<String> pkgs, boolean suspended) {
        return DhizukuSuspendOps.setSuspendedBatch(c, pkgs, suspended);
    }


    /**
     * 单包暂停真值：TRUE=已暂停、FALSE=未暂停、null=没读到。
     * 读 ApplicationInfo.flags 的 FLAG_SUSPENDED（暂停不隐藏包，能正常查到）。
     */
    public static Boolean isSuspended(Context c, String pkg) {
        return DhizukuSuspendOps.isSuspended(c, pkg);
    }


    /** 批量读真值：返回已暂停的包集合（读不到时返回空集合，调用方需要三态请用 suspendedMap）。 */
    public static Set<String> suspendedAmong(Context c, Collection<String> pkgs) {
        return DhizukuSuspendOps.suspendedAmong(c, pkgs);
    }


    /**
     * 批量读暂停真值，保留「这次没读到」：返回 null 表示读失败，
     * 正常读到返回包名 → 是否暂停（查不到的包按未暂停记 false）。
     * 调用方不能用空集合覆盖暂停缓存，否则一次读取失败就会把暂停标识清掉。
     */
    public static Map<String, Boolean> suspendedMap(Context c, Collection<String> pkgs) {
        return DhizukuSuspendOps.suspendedMap(c, pkgs);
    }

}