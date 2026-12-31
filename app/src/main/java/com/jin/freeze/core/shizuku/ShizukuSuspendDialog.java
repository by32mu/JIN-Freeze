package com.jin.freeze.core.shizuku;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcelable;
import android.os.Process;
import android.text.TextUtils;
import android.util.Log;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/**
 * 系统「应用已被暂停」提示框的定制：标题、正文、左下按钮。
 *
 * 通道差异（AOSP 源码核对）：
 * - {@code pm suspend} 的 shell 命令只支持 --user 与 --dialogMessage，标题和按钮改不了；
 * - {@code SuspendDialogInfo} 才能带 title / message / 中性按钮文案 + 动作，
 *   且中性按钮动作 UNSUSPEND 由系统自己撤销暂停并继续启动，不需要我们再接 Intent；
 * - 右侧那颗确认按钮在 SuspendDialogInfo 里没有对应字段，属于系统固定文案。
 *
 * 调用方式与雹(Hail)一致：Shizuku 的 ShizukuBinderWrapper 把身份换成 shell(uid 2000)，
 * 再用 {@code IPackageManager$Stub.asInterface} 拿代理，按真实方法签名调用。
 * 代理内部自己处理 transaction code 与参数顺序，比手工写 Parcel 更稳（参数个数随
 * Android 版本变化：29~34 是 7 个，35+ 是 9 个，这里按运行期方法签名自适应）。
 * 这条通道依赖 {@code SUSPEND_APPS}，com.android.shell 在系统清单里声明并持有它。
 *
 * 只有 root 没有 Shizuku 时无法以 root 身份发 binder，只能退回 pm suspend 带正文。
 * 本机 SDK 平台的 android.jar 里没有 SuspendDialogInfo，故用反射构造。
 */
public final class ShizukuSuspendDialog {

    /** 提示框标题：只有 API 通道能设。 */
    public static final String TITLE = "应用已被凚冻结";
    /** 左下按钮文案；动作是系统的「撤销暂停并继续启动」。 */
    public static final String BUTTON = "打开应用";

    private static final String DESC = "android.content.pm.IPackageManager";
    /** TRANSACTION_* / asInterface 都在 $Stub 上。 */
    private static final String STUB = DESC + "$Stub";
    private static final String METHOD = "setPackagesSuspendedAsUser";
    private static final String CLS_INFO = "android.content.pm.SuspendDialogInfo";
    private static final String CLS_BUILDER = CLS_INFO + "$Builder";
    /** 暂停记录统一挂在 shell 名下：pm unsuspend / shell 身份的 Shizuku 都能撤销。 */
    private static final String CALLER = "com.android.shell";

    /** 隐藏 API 豁免只做一次。 */
    private static volatile Boolean exempted;
    /** 反射结果缓存：IPackageManager 相关 Method 每次撤销都重新查找太浪费。 */
    private static volatile Method sAsInterface;
    private static volatile Method sUnsuspend;
    private static volatile Method sIsSuspended;

    private static synchronized boolean loadMethods() {
        if (sAsInterface != null && sUnsuspend != null) {
            return true;
        }
        try {
            Method asInterface = Class.forName(STUB).getMethod("asInterface", IBinder.class);
            Method target = null;
            Method isSuspended = null;
            for (Method m : Class.forName(DESC).getMethods()) {
                if (METHOD.equals(m.getName())) {
                    target = m;
                } else if ("isPackageSuspendedForUser".equals(m.getName())
                        && m.getParameterTypes().length == 2) {
                    isSuspended = m;
                }
            }
            if (target == null) {
                return false;
            }
            // 完整找到后再一次性发布，避免并发线程看到半初始化缓存
            sIsSuspended = isSuspended;
            sUnsuspend = target;
            sAsInterface = asInterface;
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private ShizukuSuspendDialog() {
    }

    /** 正文：<应用名>已被凚暂停，左下角打开应用。 */
    public static String message(String label) {
        String name = TextUtils.isEmpty(label) ? "该应用" : label;
        return name + "已被凚暂停，左下角打开应用。";
    }

    /** 能不能走 SuspendDialogInfo 通道：需要 Shizuku 在线且已授权。 */
    public static boolean available() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 用 SuspendDialogInfo 暂停一个包。成功返回 true；任何一步不成立都返回 false，
     * 由调用方退回 pm suspend 通道，不在这里假装成功。
     */
    public static boolean suspend(Context c, String pkg, String label) {
        if (!available() || pkg == null) {
            return false;
        }
        try {
            exemptHiddenApi();
            IBinder service = SystemServiceHelper.getSystemService("package");
            if (service == null) {
                Log.w("JinPm", "no package service binder");
                return false;
            }
            Object pm = Class.forName(STUB)
                    .getMethod("asInterface", IBinder.class)
                    .invoke(null, new ShizukuBinderWrapper(service));
            Method target = null;
            for (Method m : Class.forName(DESC).getMethods()) {
                if (METHOD.equals(m.getName())) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                Log.w("JinPm", "no method " + METHOD + " on " + DESC);
                return false;
            }
            Parcelable info = buildDialogInfo(label);
            if (info == null) {
                Log.w("JinPm", "SuspendDialogInfo unavailable");
                return false;
            }
            int userId = Process.myUid() / 100000;
            // 不能因为 Shizuku 以 root 运行就改成凚的包名：
            // 之后用 shell 身份的 pm unsuspend / Shizuku 撤不掉，点列表就报「本机不允许取消暂停」。
            // root 调用方不受 suspender 包名校验限制，统一写 shell 即可。
            String caller = CALLER;
            boolean newSignature = target.getParameterTypes().length >= 9;
            Object[] args = newSignature
                    // Android 15+：…, dialogInfo, flags, suspendingPackage, suspendingUserId, targetUserId
                    ? new Object[]{new String[]{pkg}, Boolean.TRUE, null, null, info, 0,
                            caller, userId, userId}
                    // Android 10~14：…, dialogInfo, callingPackage, userId
                    : new Object[]{new String[]{pkg}, Boolean.TRUE, null, null, info,
                            caller, userId};
            String[] rejected = (String[]) target.invoke(pm, args);
            return rejected == null || rejected.length == 0;
        } catch (Throwable t) {
            Throwable cause = t instanceof InvocationTargetException && t.getCause() != null
                    ? t.getCause() : t;
            Log.w("JinPm", "suspend with dialog failed: " + cause);
            return false;
        }
    }

    /**
     * 通过 Shizuku binder 直接撤销暂停，并按系统真值复核。
     * 兼容旧版本错误写在 com.jin.freeze / root 名下的暂停记录：
     * 逐个候选 suspender 尝试，只有 isPackageSuspendedForUser 变成 false 才算成功。
     */
    public static boolean unsuspend(Context c, String pkg, int userId) {
        if (c == null || pkg == null || !available()) {
            return false;
        }
        try {
            exemptHiddenApi();
            IBinder service = SystemServiceHelper.getSystemService("package");
            if (service == null || !loadMethods()) {
                return false;
            }
            Object pm = sAsInterface.invoke(null, new ShizukuBinderWrapper(service));
            Method target = sUnsuspend;
            Method isSuspended = sIsSuspended;
            if (target == null) {
                return false;
            }
            Class<?>[] types = target.getParameterTypes();
            String[] candidates = new String[]{CALLER, c.getPackageName(), "root"};
            for (String caller : candidates) {
                try {
                    Object[] args = new Object[types.length];
                    for (int i = 0; i < types.length; i++) {
                        Class<?> type = types[i];
                        if (type == String[].class) {
                            args[i] = new String[]{pkg};
                        } else if (type == boolean.class) {
                            args[i] = Boolean.FALSE;
                        } else if (type == int.class) {
                            if (types.length >= 9) {
                                // flags=0；suspendingUserId 是暂停方所在用户（shell 恒为 0）
                                args[i] = i == 5 || i == 7 ? 0 : userId;
                            } else {
                                args[i] = userId;
                            }
                        } else if (type == String.class) {
                            args[i] = caller;
                        } else {
                            args[i] = null;
                        }
                    }
                    Object rejected = target.invoke(pm, args);
                    if (rejected instanceof String[] && ((String[]) rejected).length > 0) {
                        continue;
                    }
                    if (isSuspended == null) {
                        return true;
                    }
                    Object still = isSuspended.invoke(pm, pkg, userId);
                    if (Boolean.FALSE.equals(still)) {
                        return true;
                    }
                } catch (Throwable ignored) {
                    // 当前 caller 不被系统接受（如 shell 身份报凚包名会被 SecurityException 拒绝）
                }
            }
        } catch (Throwable t) {
            Log.w("JinPm", "unsuspend via dialog channel failed: " + t);
        }
        return false;
    }

    /**
     * 通过 Shizuku binder 直接启用/停用应用（对齐 Hail 的 HShizuku.setAppDisabled）。
     * 桌面快捷方式解冻热路径用它替代再 spawn 一次 pm 进程，避免 50~100ms 的进程启动延迟。
     */
    public static boolean setEnabled(Context c, String pkg, boolean enabled, int userId) {
        if (c == null || pkg == null || !available()) {
            return false;
        }
        try {
            exemptHiddenApi();
            IBinder service = SystemServiceHelper.getSystemService("package");
            if (service == null) {
                return false;
            }
            Object pm = Class.forName(STUB)
                    .getMethod("asInterface", IBinder.class)
                    .invoke(null, new ShizukuBinderWrapper(service));
            boolean root = false;
            try {
                root = Shizuku.getUid() == 0;
            } catch (Throwable ignored) {
            }
            int state = enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : (root ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER);
            // 与 Hail 的 HShizuku.setAppDisabled 一致：callingPackage 传凚自身包名；
            // 启用时带 DONT_KILL_APP，避免 enable 触发的 PMS 包变更 kill 晚到把刚拉起的应用杀回去。
            String caller = c.getPackageName();
            int flags = enabled ? PackageManager.DONT_KILL_APP : 0;
            Method m = pm.getClass().getMethod("setApplicationEnabledSetting",
                    String.class, int.class, int.class, int.class, String.class);
            m.invoke(pm, pkg, state, flags, userId, caller);
            // 对齐 Hail：调用后回读本进程 PackageManager 的启用状态，确认已生效才返回成功。
            // 读到的仍是旧状态时返回 false，由调用方回退现有 pm enable 路径。
            if (userId == Process.myUserHandle().hashCode()) {
                try {
                    ApplicationInfo ai = c.getPackageManager().getApplicationInfo(
                            pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    return ai != null && ai.enabled == enabled;
                } catch (Throwable t) {
                    Log.w("JinPm", "verify enabled state failed: " + t);
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            Throwable cause = t instanceof InvocationTargetException && t.getCause() != null
                    ? t.getCause() : t;
            Log.w("JinPm", "setEnabled via binder failed: " + cause);
            return false;
        }
    }

    /** 出问题时能看出是「Shizuku 没连上」还是「权限没给」。 */

    /**
     * 豁免隐藏 API：IPackageManager / SuspendDialogInfo$Builder / TRANSACTION_* 都是非 SDK 成员，
     * Android 9+ 的反射过滤会让它们「不存在」，所以调用前先豁免（只影响本进程）。
     */
    private static void exemptHiddenApi() {
        if (Boolean.TRUE.equals(exempted)) {
            return;
        }
        synchronized (ShizukuSuspendDialog.class) {
            if (Boolean.TRUE.equals(exempted)) {
                return;
            }
            boolean ok = false;
            try {
                // "L" 是「豁免全部」的通配前缀；同一个库也是雹(Hail)用的那套
                HiddenApiBypass.setHiddenApiExemptions("L");
                ok = true;
            } catch (Throwable t) {
                Log.w("JinPm", "hidden api exemption failed: " + t);
            }
            exempted = ok;
        }
    }

    /** 反射拼出 SuspendDialogInfo；系统不给这个类（API &lt; 29）时返回 null。 */
    private static Parcelable buildDialogInfo(String label) throws Exception {
        Class<?> builderCls = Class.forName(CLS_BUILDER);
        Class<?> infoCls = Class.forName(CLS_INFO);
        Object builder = builderCls.getConstructor().newInstance();
        builderCls.getMethod("setTitle", String.class).invoke(builder, TITLE);
        builderCls.getMethod("setMessage", String.class).invoke(builder, message(label));
        builderCls.getMethod("setNeutralButtonText", String.class).invoke(builder, BUTTON);
        int unsuspend = infoCls.getField("BUTTON_ACTION_UNSUSPEND").getInt(null);
        builderCls.getMethod("setNeutralButtonAction", int.class).invoke(builder, unsuspend);
        Object info = builderCls.getMethod("build").invoke(builder);
        return info instanceof Parcelable ? (Parcelable) info : null;
    }
}