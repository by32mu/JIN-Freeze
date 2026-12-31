package com.jin.freeze.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 应用实例键的统一解析工具（主用户纯包名，分身「pkg@用户号」）。
 *
 * <p>历史上 packagePart / userIdPart / cloneTag 在多个类里各写一遍，口径容易漂移；
 * 这里集中成唯一实现，各调用方保留原有方法名做薄封装。
 */
public final class AppKey {

    private static final Pattern PAREN_USER = Pattern.compile("\\(\\s*(\\d+)\\s*\\)\\s*$");

    private AppKey() {
    }

    /**
     * 取纯包名：兼容本应用的「pkg@10」写法，以及系统/其他工具常见的
     * 「com.android.settings (10)」写法（用户号放在包名后的括号里）。
     */
    public static String packagePart(String key) {
        if (key == null) {
            return "";
        }
        int at = key.lastIndexOf('@');
        if (at > 0) {
            return key.substring(0, at);
        }
        return key.replaceFirst("\\s*\\(\\s*\\d+\\s*\\)$", "").trim();
    }

    /** 取用户号：同时兼容「pkg@10」与「pkg (10)」。 */
    public static int userIdPart(String key) {
        if (key == null) {
            return 0;
        }
        int at = key.lastIndexOf('@');
        if (at >= 0) {
            try {
                return Integer.parseInt(key.substring(at + 1).trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        Matcher m = PAREN_USER.matcher(key);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** 多用户实例的名称后缀：999 是双开，其余（如 10）是分身。括号用半角。 */
    public static String cloneTag(int userId) {
        return userId == 999 ? "(双开)" : "(分身)";
    }

    /** 实例键：始终带「@用户号」（主用户也会得到 pkg@0）。 */
    public static String instanceKey(String pkg, int userId) {
        return pkg + "@" + userId;
    }

    /** 名单/落盘键：主用户沿用纯包名，分身才带「@用户号」。 */
    public static String keyOf(String pkg, int userId) {
        return userId == 0 ? pkg : pkg + "@" + userId;
    }

    /** 与 keyOf 同义的落盘键。 */
    public static String storageKey(String pkg, int userId) {
        return keyOf(pkg, userId);
    }
}