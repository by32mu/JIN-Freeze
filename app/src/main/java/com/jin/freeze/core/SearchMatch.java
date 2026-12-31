package com.jin.freeze.core;

import java.util.Locale;

/**
 * 凚内所有搜索框共用的匹配规则：
 * 文本包含、包名/标识包含、拼音首字母、连续全拼都算命中。
 */
public final class SearchMatch {

    private SearchMatch() {
    }

    /** 应用类条目：名称、包名、多用户后缀、名称拼音首字母与全拼。 */
    public static boolean matchesApp(String label, String pkg, int userId, String query) {
        String q = normalize(query);
        if (q.isEmpty()) {
            return true;
        }
        boolean singleAscii = q.length() == 1 && isAsciiLetterOrDigit(q.charAt(0));
        if (containsText(label, q)) {
            return true;
        }
        // 单个字母/数字只匹配名称本身和拼音开头，避免包名或拼音中间字母带出无关应用
        if (singleAscii) {
            return startsWithPinyin(label, q);
        }
        if (containsText(pkg, q)) {
            return true;
        }
        if (userId != 0 && String.valueOf(userId).contains(q)) {
            return true;
        }
        return matchesPinyin(label, q);
    }

    /** 通用文本条目：原文包含，或文本的拼音首字母/连续全拼包含搜索词。 */
    public static boolean matchesText(String text, String query) {
        String q = normalize(query);
        if (q.isEmpty()) {
            return true;
        }
        return containsText(text, q) || matchesPinyin(text, q);
    }

    private static String normalize(String query) {
        return query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    }

    private static String compact(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isWhitespace(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean containsText(String text, String q) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains(q)) {
            return true;
        }
        String qc = compact(q);
        return !qc.isEmpty() && compact(lower).contains(qc);
    }

    private static boolean isAsciiLetterOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    private static boolean startsWithPinyin(String text, String q) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        return Pinyin.initials(text).startsWith(q) || Pinyin.full(text).startsWith(q);
    }

    private static boolean matchesPinyin(String text, String q) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String qc = compact(q);
        if (qc.isEmpty()) {
            return false;
        }
        return Pinyin.initials(text).contains(qc) || Pinyin.full(text).contains(qc);
    }
}
