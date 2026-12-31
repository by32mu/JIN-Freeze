package com.jin.freeze.xposed.hook;

import android.app.Notification;

import com.jin.freeze.xposed.runtime.HookDiag;
import com.jin.freeze.xposed.runtime.HookKit;
import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.JinHookConfig;

import java.lang.reflect.Method;
import java.util.Set;

/**
 * 禁止系统唤起冻结通知：在系统通知服务入队入口按包名匹配凚名单，
 * 名单内处于冻结/停用/暂停/隐藏状态的应用通知直接丢弃。
 * 同时检查入队包名与 opPkg，覆盖系统推送服务代发场景；不限定 ROM。
 */
public final class NotifyBlockHook {

    private static final String NMS_CLASS = "com.android.server.notification.NotificationManagerService";

    private NotifyBlockHook() {
    }

    public static void install(ClassLoader classLoader, HookKit kit) {
        Class<?> clazz = findClass(NMS_CLASS, classLoader);
        if (clazz == null) {
            kit.log("NotifyBlock Hook: 未找到 NotificationManagerService");
            return;
        }
        int count = 0;
        for (Method method : clazz.getDeclaredMethods()) {
            String name = method.getName();
            if (!"enqueueNotificationInternal".equals(name)
                    && !"enqueueNotification".equals(name)) {
                continue;
            }
            Handler handler = Handler.of(method);
            if (handler == null) {
                continue;
            }
            if (kit.hook(method, handler)) {
                count++;
            }
        }
        kit.log("NotifyBlock Hook: 已挂 " + count + " 个通知入队入口");
    }

    private static Class<?> findClass(String name, ClassLoader classLoader) {
        try {
            return Class.forName(name, false, classLoader);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final class Handler implements HookKit.Around {
        private final int pkgIndex;
        private final int opPkgIndex;
        private final int userIdIndex;
        private final Class<?> returnType;

        private Handler(int pkgIndex, int opPkgIndex, int userIdIndex, Class<?> returnType) {
            this.pkgIndex = pkgIndex;
            this.opPkgIndex = opPkgIndex;
            this.userIdIndex = userIdIndex;
            this.returnType = returnType;
        }

        static Handler of(Method method) {
            Class<?>[] types = method.getParameterTypes();
            int pkgIndex = -1;
            int opPkgIndex = -1;
            int notificationIndex = -1;
            for (int i = 0; i < types.length; i++) {
                if (types[i] == String.class) {
                    if (pkgIndex < 0) {
                        pkgIndex = i;
                    } else if (opPkgIndex < 0) {
                        opPkgIndex = i;
                    }
                } else if (Notification.class.isAssignableFrom(types[i])) {
                    notificationIndex = i;
                }
            }
            if (pkgIndex < 0 || notificationIndex < 0) {
                return null;
            }
            int userIdIndex = -1;
            for (int i = notificationIndex + 1; i < types.length; i++) {
                if (types[i] == int.class) {
                    userIdIndex = i;
                    break;
                }
            }
            if (userIdIndex < 0) {
                for (int i = types.length - 1; i >= 0; i--) {
                    if (types[i] == int.class) {
                        userIdIndex = i;
                        break;
                    }
                }
            }
            if (userIdIndex < 0) {
                return null;
            }
            return new Handler(pkgIndex, opPkgIndex, userIdIndex, method.getReturnType());
        }

        @Override
        public Object invoke(Object thisObj, Object[] args, HookKit.Proceed proceed)
                throws Throwable {
            try {
                if (shouldBlock(args)) {
                    return defaultValue(returnType);
                }
            } catch (Throwable ignored) {
            }
            return proceed.run();
        }

        private boolean shouldBlock(Object[] args) {
            if (args == null || args.length <= Math.max(pkgIndex, userIdIndex)) {
                return false;
            }
            JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
            if (snap == null || !snap.blockFrozenNotify || snap.packages.isEmpty()) {
                return false;
            }
            int userId = intArg(args, userIdIndex, 0);
            String pkg = stringArg(args, pkgIndex);
            if (isFrozenListed(snap.packages, pkg, userId)) {
                HookDiag.hit("notify", pkg, "拦截冻结应用通知");
                return true;
            }
            String opPkg = stringArg(args, opPkgIndex);
            if (!pkgEquals(pkg, opPkg) && isFrozenListed(snap.packages, opPkg, userId)) {
                HookDiag.hit("notify", opPkg, "拦截系统代发冻结应用通知");
                return true;
            }
            return false;
        }

        private static boolean pkgEquals(String a, String b) {
            return a == null ? b == null : a.equals(b);
        }

        private static boolean isFrozenListed(Set<String> packages, String pkg, int userId) {
            if (pkg == null || pkg.isEmpty()) {
                return false;
            }
            String instanceKey = pkg + "@" + userId;
            if (userId != 0) {
                if (!packages.contains(instanceKey)) {
                    return false;
                }
            } else if (!packages.contains(pkg) && !packages.contains(instanceKey)) {
                return false;
            }
            try {
                return JinFreeze.stronglyFrozen(pkg, userId);
            } catch (Throwable ignored) {
                return false;
            }
        }

        private static String stringArg(Object[] args, int index) {
            if (index < 0 || index >= args.length || !(args[index] instanceof String)) {
                return null;
            }
            return (String) args[index];
        }

        private static int intArg(Object[] args, int index, int def) {
            if (index < 0 || index >= args.length || !(args[index] instanceof Integer)) {
                return def;
            }
            return (Integer) args[index];
        }

        private static Object defaultValue(Class<?> type) {
            if (type == null || type == void.class) {
                return null;
            }
            if (type == boolean.class) {
                return Boolean.FALSE;
            }
            if (type == int.class) {
                return 0;
            }
            if (type == long.class) {
                return 0L;
            }
            if (type == short.class) {
                return (short) 0;
            }
            if (type == byte.class) {
                return (byte) 0;
            }
            if (type == char.class) {
                return (char) 0;
            }
            if (type == float.class) {
                return 0f;
            }
            if (type == double.class) {
                return 0d;
            }
            return null;
        }
    }
}