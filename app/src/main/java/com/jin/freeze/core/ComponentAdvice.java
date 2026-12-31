package com.jin.freeze.core;

import android.text.TextUtils;

/**
 * 组件离线建议：由内置离线规则或精确组件说明匹配得到。
 *
 * <p>只做本地信息展示，不联网、不调用 AI，也不改变组件状态。
 */
public final class ComponentAdvice {

    /** 建议关闭。 */
    public static final int LEVEL_SUGGEST_DISABLE = 0;
    /** 按需开关。 */
    public static final int LEVEL_OPTIONAL = 1;
    /** 切勿关闭。 */
    public static final int LEVEL_KEEP_ENABLED = 2;

    public final int level;
    /** SDK / 规则名称，可为空。 */
    public final String sdk;
    /** 分类：广告 / 统计 / 推送 / 支付 / 登录等，可为空。 */
    public final String category;
    /** 作用或组件说明。 */
    public final String purpose;
    /** 关闭后的影响。 */
    public final String impact;
    /** 是否来自精确组件说明库。 */
    public final boolean exact;

    public ComponentAdvice(int level, String sdk, String category,
                           String purpose, String impact, boolean exact) {
        this.level = level;
        this.sdk = sdk == null ? "" : sdk;
        this.category = category == null ? "" : category;
        this.purpose = purpose == null ? "" : purpose;
        this.impact = impact == null ? "" : impact;
        this.exact = exact;
    }

    public String levelLabel() {
        if (level == LEVEL_SUGGEST_DISABLE) {
            return "建议关闭";
        }
        if (level == LEVEL_OPTIONAL) {
            return "按需开关";
        }
        return "切勿关闭";
    }

    /** 用于组件页搜索：等级、SDK、分类、作用、关闭影响都参与匹配。 */
    public String searchText() {
        return (levelLabel() + " " + sdk + " " + category + " " + purpose + " " + impact)
                .toLowerCase(java.util.Locale.US);
    }

    /** 行内显示的说明正文；精确说明把「关闭影响」单独换行。 */
    public String detailText() {
        StringBuilder sb = new StringBuilder();
        String head = headerText();
        if (!head.isEmpty()) {
            sb.append(head);
        }
        if (!purpose.isEmpty()) {
            if (sb.length() > 0) {
                sb.append("：");
            }
            sb.append(purpose);
        }
        if (!impact.isEmpty() && (exact || !impact.equals(purpose))) {
            if (exact) {
                if (sb.length() > 0) {
                    sb.append("\n");
                }
                sb.append("关闭影响：").append(impact);
            } else {
                if (sb.length() > 0) {
                    sb.append("；");
                }
                sb.append(impact);
            }
        }
        if (sb.length() == 0) {
            sb.append("离线规则");
        }
        return sb.toString();
    }

    private String headerText() {
        if (!TextUtils.isEmpty(sdk) && !TextUtils.isEmpty(category)) {
            return sdk + " · " + category;
        }
        if (!TextUtils.isEmpty(sdk)) {
            return sdk;
        }
        return category;
    }
}