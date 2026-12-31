package com.jin.freeze.lite;

import android.content.ComponentName;

import java.lang.reflect.Method;

/**
 * Root 通道的组件状态 CLI：由凚用 su / root 身份 Shizuku 起一个短命 app_process（uid 0），
 * 直接调用 IPackageManager.setComponentEnabledSetting。
 *
 * <p>部分 ROM 上 {@code pm disable pkg/component} 会被拒，或者组件名带 {@code $} 时
 * 容易被 shell 展开；这里不经过 shell 解析组件名，作为 Root 下的兜底路径。
 *
 * <p>用法：
 * {@code CLASSPATH=<apk> app_process /system/bin com.jin.freeze.lite.ComponentCli <pkg> <cls> <userId> <state>}
 * state: 1=启用，2=停用；输出 JIN_COMPONENT_OK / JIN_COMPONENT_ERR:原因
 */
public final class ComponentCli {

    private static final String CALLING_PACKAGE = "com.android.shell";

    private ComponentCli() {
    }

    public static void main(String[] args) {
        if (args == null || args.length < 4) {
            fail("args");
            return;
        }
        String pkg = args[0];
        String cls = args[1];
        int userId = parseInt(args[2], 0);
        int state = parseInt(args[3], 2);
        try {
            Object pm = packageManager();
            Method set = findSetMethod(pm);
            if (set == null) {
                fail("no setComponentEnabledSetting");
                return;
            }
            ComponentName cn = new ComponentName(pkg, cls);
            Object[] call = buildSetArgs(set, cn, state, userId);
            set.invoke(pm, call);

            Integer after = getState(pm, cn, userId);
            if (after != null && after != state) {
                fail("state=" + after);
                return;
            }
            System.out.println("JIN_COMPONENT_OK");
            System.out.flush();
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            fail(String.valueOf(cause));
        }
    }

    private static Method findSetMethod(Object pm) {
        try {
            for (Method m : pm.getClass().getMethods()) {
                if (!"setComponentEnabledSetting".equals(m.getName())) {
                    continue;
                }
                Class<?>[] types = m.getParameterTypes();
                if (types.length >= 4 && types[0] == ComponentName.class) {
                    return m;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 按实际方法参数签名填参，兼容不同 Android 版本多出来的 callingPackage / flags 参数。 */
    private static Object[] buildSetArgs(Method m, ComponentName cn, int state, int userId) {
        Class<?>[] types = m.getParameterTypes();
        Object[] call = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            Class<?> type = types[i];
            if (i == 0 && type == ComponentName.class) {
                call[i] = cn;
            } else if (type == int.class) {
                if (i == 1) {
                    call[i] = state;
                } else if (i == 2) {
                    call[i] = 0; // flags
                } else if (i == 3) {
                    call[i] = userId;
                } else {
                    call[i] = 0;
                }
            } else if (type == String.class) {
                call[i] = CALLING_PACKAGE;
            } else {
                call[i] = null;
            }
        }
        return call;
    }

    private static Integer getState(Object pm, ComponentName cn, int userId) {
        try {
            Method best = null;
            for (Method m : pm.getClass().getMethods()) {
                if (!"getComponentEnabledSetting".equals(m.getName())) {
                    continue;
                }
                Class<?>[] types = m.getParameterTypes();
                if (types.length >= 1 && types[0] == ComponentName.class) {
                    best = m;
                    if (types.length >= 2) {
                        break;
                    }
                }
            }
            if (best == null) {
                return null;
            }
            Class<?>[] types = best.getParameterTypes();
            Object[] call = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                if (i == 0 && types[i] == ComponentName.class) {
                    call[i] = cn;
                } else if (types[i] == int.class) {
                    call[i] = i == 1 ? userId : 0;
                } else if (types[i] == String.class) {
                    call[i] = CALLING_PACKAGE;
                } else {
                    call[i] = null;
                }
            }
            Object r = best.invoke(pm, call);
            return r instanceof Integer ? (Integer) r : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object packageManager() throws Exception {
        Object binder = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "package");
        return Class.forName("android.content.pm.IPackageManager$Stub")
                .getMethod("asInterface", Class.forName("android.os.IBinder"))
                .invoke(null, binder);
    }

    private static void fail(String why) {
        System.out.println("JIN_COMPONENT_ERR:" + why);
        System.out.flush();
        System.exit(3);
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }
}
