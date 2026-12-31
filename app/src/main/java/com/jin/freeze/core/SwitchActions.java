package com.jin.freeze.core;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.lsp.SwipeFreeze;

import android.content.Context;
import android.content.Intent;

import com.jin.freeze.ui.FreezeListActivity;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 「凚自身快捷方式」用的全局开关动作：开/关隐藏应用、开/关白名单。
 *
 * <p>与快捷设置里的磁贴（HideModeTileService / WhitelistTileService）同一套做法：
 * 关隐藏是「临时取消隐藏、保留账本」，再开就把账本里的应用重新藏起来；
 * 白名单只切总开关，然后同步给 LSPosed / 专属 Shizuku 侧。
 *
 * <p>调用方在后台线程调用；这里不起线程。
 */
public final class SwitchActions {

    private SwitchActions() {
    }

    /**
     * 开关隐藏应用模式。
     *
     * @return false 表示当前权限（Root / Shizuku / Dhizuku）都不支持隐藏，什么都没做
     */
    public static boolean setHideMode(Context c, boolean on) {
        if (on && !HideSupport.available(c)) {
            return false;
        }
        HideSupport.setModeOn(c, on);
        // 列表正开着时先把 × 标识切成灰 / 红，不用等回到前台
        notifyList(c);
        for (String key : new LinkedHashSet<>(HideSupport.hiddenIntentKeys(c))) {
            String pkg = HideSupport.pkgOf(key);
            int uid = HideSupport.userIdOf(key);
            if (on) {
                // 恢复：按账本重新隐藏
                HideSupport.hide(c, pkg, uid);
            } else {
                // 临时关闭：取消系统隐藏位但保留账本，应用可以正常使用
                HideSupport.unhideForLaunch(c, pkg, uid);
                PrivShell.exec("pm enable --user " + uid + " " + pkg, 20);
            }
        }
        FreezeSync.syncAsync(c);
        notifyList(c);
        return true;
    }

    /** 开关白名单保护：关闭后所有冻结通道都不再保护白名单里的应用。 */
    public static void setWhitelist(Context c, boolean on) {
        Whitelist.setEnabled(c, on);
        FreezeSync.syncAsync(c);
        notifyList(c);
    }

    /**
     * 按分组开关隐藏应用（自身快捷方式用）：空分组 = 整机，原行为；
     * 带分组 = 只隐藏 / 只恢复这些分组下的应用，总开关状态不动。
     */
    public static boolean setHideMode(Context c, boolean on, Set<String> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return setHideMode(c, on);
        }
        if (on && !HideSupport.available(c)) {
            return false;
        }
        Set<String> keys = new LinkedHashSet<>(TagIndex.keysInTags(c, tagIds));
        if (on) {
            // 隐藏总开关要打开，不然这批应用下次解冻/启动时又被放出来
            HideSupport.setModeOn(c, true);
        }
        for (String key : keys) {
            String pkg = HideSupport.pkgOf(key);
            if (pkg == null || pkg.isEmpty()) {
                continue;
            }
            int uid = HideSupport.userIdOf(key);
            if (on) {
                HideSupport.hide(c, pkg, uid);
            } else {
                HideSupport.unhideForLaunch(c, pkg, uid);
                PrivShell.exec("pm enable --user " + uid + " " + pkg, 20);
            }
        }
        FreezeSync.syncAsync(c);
        notifyList(c);
        return true;
    }

    /**
     * 按分组改白名单（自身快捷方式用）：空分组 = 整机开关，原行为；
     * 带分组 = 只把这些应用加入 / 移出白名单，总开关状态不动。
     */
    public static void setWhitelist(Context c, boolean on, Set<String> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            setWhitelist(c, on);
            return;
        }
        Set<String> cur = Whitelist.keys(c);
        Set<String> targets = new LinkedHashSet<>(TagIndex.keysInTags(c, tagIds));
        if (on) {
            cur.addAll(targets);
        } else {
            cur.removeAll(targets);
        }
        Whitelist.setKeys(c, cur);
        FreezeSync.syncAsync(c);
        notifyList(c);
    }

    private static void notifyList(Context c) {
        if (c == null) {
            return;
        }
        c.sendBroadcast(new Intent(FreezeListActivity.ACTION_TILE_REFRESH)
                .setPackage(c.getPackageName()));
    }
}