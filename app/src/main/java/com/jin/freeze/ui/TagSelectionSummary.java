package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import android.content.Context;

import com.jin.freeze.core.lsp.SwipeFreeze;
import com.jin.freeze.core.lsp.SwipeFreezeTags;

import java.util.List;
import java.util.Set;

/** 分组冻结勾选摘要：按各冻结方式（划卡 / 锁屏 / 后台延时）输出启用数/总数。 */
final class TagSelectionSummary {
    private TagSelectionSummary() {
    }

    static String swipe(Context context) {
        return format(context, LspFreezePrefs.selectedTags(context));
    }

    static String lock(Context context) {
        return format(context, LspFreezePrefs.lockSelectedTags(context));
    }

    static String bg(Context context) {
        return format(context, LspFreezePrefs.bgSelectedTags(context));
    }

    static String launcherShow(Context context) {
        return format(context, LspFreezePrefs.launcherShowSelectedTags(context));
    }

    static String format(Context context, Set<String> selected) {
        List<SwipeFreeze.Tag> tags = SwipeFreezeTags.allTags(context);
        int total = tags.size();
        if (total == 0) {
            return "0/0";
        }
        int on = 0;
        for (SwipeFreeze.Tag tag : tags) {
            if (selected == null || selected.contains(tag.id)) {
                on++;
            }
        }
        return on + "/" + total;
    }
}