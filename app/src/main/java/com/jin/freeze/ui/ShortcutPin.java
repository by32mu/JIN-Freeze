package com.jin.freeze.ui;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import com.jin.freeze.R;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.LaunchTarget;
import com.jin.freeze.core.PrivShell;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 桌面快捷方式：照搬 Hail 的 HShortcuts.addPinShortcut。
 * Intent 只带自定义 action + 包名，不解析目标应用的启动页；
 * 点开时由 QuickLaunchActivity 解冻后再用 getLaunchIntentForPackage 拉起，冻结/未冻结都适用。
 * 图标取应用原始图标（Hail 的 app_icon_size = 64dp），名称取应用名。
 *
 * 批量添加不能在一个循环里连续 requestPinShortcut：系统会为每个请求拉起一次桌面的
 * 确认页，后一个请求会把前一个顶掉，最后只有零星几个图标能落到桌面（表现为
 * 「只有一部分应用能加，冻结的那几个都没了」）。这里改成串行队列：等桌面回报
 * 上一个请求的结果（或超时）再发下一个。
 */
public final class ShortcutPin {

    /** 快捷方式 Intent 的 action，必须与 QuickLaunchActivity 的 intent-filter 一致。 */
    public static final String ACTION_LAUNCH = "com.jin.freeze.action.LAUNCH";
    /** 快捷方式里携带的包名 extra。 */
    public static final String KEY_PACKAGE = "package";
    /**
     * 页面级快捷方式（应用管理 → 创建快捷方式）的 action。
     * 不能用 ACTION_LAUNCH：那是「整个应用」的分支，会去读 KEY_PACKAGE 然后按包名拉起；
     * 页面级只带 LaunchTarget 的 key，要落到 QuickLaunchActivity 的 EXTRA_KEY 分支。
     * 同时系统 ShortcutInfo.Builder 要求 intent 必须带 action，所以这里给个专属的。
     */
    public static final String ACTION_LAUNCH_PAGE = "com.jin.freeze.action.LAUNCH_PAGE";
    /** 与 Hail R.dimen.app_icon_size 一致。 */
    private static final int ICON_SIZE_DP = 64;
    /** 单个图标的确认超时：桌面不回结果时也要继续下一个，避免整条队列卡死。 */
    private static final long PIN_TIMEOUT_MS = 15000L;

    private static final ArrayDeque<String> QUEUE = new ArrayDeque<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Context host;
    private static Runnable allDone;
    /** 队列代数：每次前进自增，用来忽略上一个图标的超时回调。 */
    private static int generation;
    /** 当前等待结果的包名：迟到的旧回调不能把队列提前推进。 */
    private static String currentToken;

    private ShortcutPin() {
    }

    /** 纯包名：兼容「pkg@999」的分身实例键。 */
    private static String packagePart(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    /** 实例用户号：主用户 0，双开/分身是 999 等。 */
    private static int userIdPart(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        if (at >= 0) {
            try {
                return Integer.parseInt(key.substring(at + 1).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    /**
     * 单个快捷方式（长按菜单 / 应用页）：直接请求，桌面弹一次确认框。
     * key 可以是「pkg」也可以是「pkg@999」，分身会拿到独立的快捷方式 ID。
     */
    public static void pin(android.app.Activity a, String key, CharSequence name, Drawable icon) {
        request(a, key, name, icon, null);
    }

    /**
     * 页面级快捷方式（应用管理 → 创建快捷方式）：
     * 目标由 LaunchTarget 的 key 描述（可到具体 Activity，也能是非导出页面），
     * 点开时走 QuickLaunchActivity 取回真实目标再启动，冻结/暂停中的包会先解冻。
     *
     * @param shortcutId 固定快捷方式的 ID，必须只含字母数字下划线，且同一页面要稳定
     * @param icon       页面自己的图标（没有则回退应用图标）
     */
    public static void pinTarget(android.app.Activity a, String pkg, String launchKey,
                                 String shortcutId, CharSequence name, Drawable icon) {
        pinTarget(a, pkg, launchKey, shortcutId, name, icon, "");
    }

    /**
     * 同上，另外可以带一个用户上传的图标（本地文件路径）。
     * 路径读不出图时自动退回页面/应用图标，不会做出一张空白图标。
     */
    public static void pinTarget(android.app.Activity a, String pkg, String launchKey,
                                 String shortcutId, CharSequence name, Drawable icon,
                                 String iconPath) {
        if (a == null || launchKey == null || launchKey.isEmpty()
                || shortcutId == null || shortcutId.isEmpty()) {
            return;
        }
        // 与 Hail 一致只用 action + extras 的隐式 Intent：显式指定 QuickLaunchActivity 或带
        // FLAG_ACTIVITY_NEW_TASK 会让 HyperOS 桌面按“打开应用页面”播图标放大动画。
        Intent intent = new Intent(ACTION_LAUNCH_PAGE)
                .putExtra(QuickLaunchActivity.EXTRA_KEY, launchKey);
        if (userIdPart(launchKey) != 0) {
            com.jin.freeze.core.LaunchTarget.rememberClone(a, packagePart(pkg), true);
        }
        Bitmap custom = com.jin.freeze.core.IconPick.load(iconPath);
        Bitmap bmp = custom != null ? custom : appIcon(a, pkg, icon);
        CharSequence label = name == null || name.length() == 0 ? pkg : name;
        pinRaw(a, shortcutId, label, bmp, intent, null);
    }

    /**
     * 「凚自身」快捷方式（一键冻结 / 一键解冻，可带分组）：Intent 由调用方拼好，
     * 这里只负责落桌面。图标优先用户上传的；没传就用调用方给的默认位图
     * （与长按凚图标里那两条一键冻结/解冻同一个图，146px 渲染，桌面不会糊）。
     */
    public static void pinSelf(android.app.Activity a, String shortcutId, CharSequence name,
                               Bitmap defaultIcon, String iconPath, Intent intent) {
        if (a == null || shortcutId == null || shortcutId.isEmpty() || intent == null) {
            return;
        }
        Bitmap custom = com.jin.freeze.core.IconPick.load(iconPath);
        Bitmap bmp = custom != null ? custom : defaultIcon;
        if (bmp == null) {
            bmp = appIcon(a, a.getPackageName(), null);
        }
        CharSequence label = name == null || name.length() == 0 ? a.getPackageName() : name;
        pinRaw(a, shortcutId, label, bmp, intent, null);
    }

    /**
     * 原地刷新一个已固定快捷方式的名字 / 图标（自身快捷方式重复创建同名同分组时用）。
     * 与 {@link #updatePinned} 的差别是图标由调用方给定位图：那套按包名取应用图标，
     * 对「一键冻结」这种没有目标应用的快捷方式会错拿成凚自己的图标。
     */
    public static boolean updatePinnedBitmap(Context c, String shortcutId,
                                             CharSequence name, Bitmap bmp) {
        return updatePinnedBitmap(c, shortcutId, name, bmp, null);
    }

    /**
     * 只刷新名字 / 图标时沿用桌面记录的 Intent。
     *
     * <p>{@code newIntent} 非空时一并换掉：老版本建的是「显式指向中转页」的 Intent，
     * 换成只带 action 的隐式 Intent 才能做到 Hail 那种静默启动，
     * 单靠 update 图标是刷不新的（Intent 原样留着）。
     */
    public static boolean updatePinnedBitmap(Context c, String shortcutId,
                                             CharSequence name, Bitmap bmp, Intent newIntent) {
        if (c == null || shortcutId == null || shortcutId.isEmpty()
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return false;
        }
        android.content.pm.ShortcutManager sm =
                c.getSystemService(android.content.pm.ShortcutManager.class);
        if (sm == null) {
            return false;
        }
        try {
            android.content.pm.ShortcutInfo old = null;
            for (android.content.pm.ShortcutInfo si : sm.getPinnedShortcuts()) {
                if (si != null && shortcutId.equals(si.getId())) {
                    old = si;
                    break;
                }
            }
            if (old == null || old.getIntent() == null) {
                return false;
            }
            android.content.pm.ShortcutInfo.Builder b =
                    new android.content.pm.ShortcutInfo.Builder(c, shortcutId)
                            .setShortLabel(name == null ? "" : name)
                            .setIntent(newIntent != null ? newIntent : old.getIntent())
                            // 老图标里记着 activity=QuickLaunchActivity，桌面据此按「打开凚的
                            // 一个页面」播图标放大动画。显式清空，让桌面只认 Intent。
                            .setActivity((android.content.ComponentName) null);
            if (bmp != null) {
                b.setIcon(android.graphics.drawable.Icon.createWithBitmap(bmp));
            }
            sm.updateShortcuts(java.util.Collections.singletonList(b.build()));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 收走一个固定快捷方式：disableShortcuts 之后启动器会把图标移除。
     * 只删本地记录不动桌面图标的话，用户会看到「列表里没了、桌面上还在」。
     *
     * <p>注意：Pixel 一系的启动器会把图标从桌面删掉，MIUI / HyperOS 只是把它置灰留在原位
     * （点不开但仍占格子），所以 {@link #restorePinned} 能把置灰的图标原地复原，
     * 这条路径不要改成本地记录直接删 —— 删了就再也恢复不了了。
     */
    public static void removePinned(Context c, String shortcutId) {
        if (c == null || shortcutId == null || shortcutId.isEmpty()
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        android.content.pm.ShortcutManager sm =
                c.getSystemService(android.content.pm.ShortcutManager.class);
        if (sm == null) {
            return;
        }
        try {
            sm.disableShortcuts(java.util.Collections.singletonList(shortcutId), null);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 系统里是否还有这条快捷方式（不管是否被停用）。
     *
     * <p>「停用」在 MIUI/HyperOS 上是把图标置灰留在原位，{@code getPinnedShortcuts()}
     * 仍会返回它（isEnabled=false），所以列表页据此区分「可以原地恢复」和
     * 「图标已被删掉、得重新添加」。
     */
    /** 是否有一条仍然启用、当前就在桌面的快捷方式（停用置灰的不算，需重新发起固定）。 */
    private static boolean hasEnabledPinned(Context c, String shortcutId) {
        if (c == null || shortcutId == null || shortcutId.isEmpty()
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        try {
            android.content.pm.ShortcutManager sm =
                    c.getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null) {
                return false;
            }
            for (android.content.pm.ShortcutInfo si : sm.getPinnedShortcuts()) {
                if (si != null && shortcutId.equals(si.getId()) && si.isEnabled()) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static boolean hasPinned(Context c, String shortcutId) {
        if (c == null || shortcutId == null || shortcutId.isEmpty()
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        android.content.pm.ShortcutManager sm =
                c.getSystemService(android.content.pm.ShortcutManager.class);
        if (sm == null) {
            return false;
        }
        try {
            for (android.content.pm.ShortcutInfo si : sm.getPinnedShortcuts()) {
                if (si != null && shortcutId.equals(si.getId())) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * 升级后自动把旧版固定快捷方式的显式 Intent（组件 + NEW_TASK）换成 Hail 同款隐式 Intent。
     * 不重建图标：位置、名字、图标都保持不动；不跑这一步，旧图标会在 HyperOS 上继续按
     * 「打开凚的页面」播图标放大动画，用户必须删掉重加才会变成静默启动。
     */
    public static int migrateLegacyPinned(Context c) {
        if (c == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return 0;
        }
        android.content.pm.ShortcutManager sm =
                c.getSystemService(android.content.pm.ShortcutManager.class);
        if (sm == null) {
            return 0;
        }
        try {
            java.util.List<android.content.pm.ShortcutInfo> updates = new java.util.ArrayList<>();
            for (android.content.pm.ShortcutInfo si : sm.getPinnedShortcuts()) {
                if (si == null || !si.isEnabled() || si.getIntent() == null) {
                    continue;
                }
                android.content.Intent old = si.getIntent();
                if (old.getAction() == null) {
                    continue;
                }
                boolean legacy = old.getComponent() != null || old.getPackage() != null
                        || old.getFlags() != 0;
                if (!legacy) {
                    continue;
                }
                // 不重建图标：updateShortcuts 只改 label/Intent 时系统会保留原 bitmapPath。
                // 之前试过 setIcon(getIcon())，但 ShortcutInfo 没有公开 getIcon()，没必要绕反射。
                android.content.Intent intent = new android.content.Intent(old);
                intent.setComponent(null);
                intent.setPackage(null);
                intent.setFlags(0);
                android.content.pm.ShortcutInfo.Builder b =
                        new android.content.pm.ShortcutInfo.Builder(c, si.getId())
                                .setShortLabel(si.getShortLabel() == null ? "" : si.getShortLabel())
                                .setIntent(intent);
                if (si.getLongLabel() != null) {
                    b.setLongLabel(si.getLongLabel());
                }
                updates.add(b.build());
            }
            if (!updates.isEmpty()) {
                sm.updateShortcuts(updates);
            }
            return updates.size();
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 把 {@link #removePinned} 置灰的图标原地恢复：enableShortcuts 是官方 API，
     * 不用重新走一次固定请求，桌面位置也不会变。
     *
     * @return true 表示 ID 还在系统里、已重新启用；false 表示这条已经没了（用户把图标删了）
     */
    public static boolean restorePinned(Context c, String shortcutId) {
        if (c == null || shortcutId == null || shortcutId.isEmpty()
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        android.content.pm.ShortcutManager sm =
                c.getSystemService(android.content.pm.ShortcutManager.class);
        if (sm == null) {
            return false;
        }
        try {
            sm.enableShortcuts(java.util.Collections.singletonList(shortcutId));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 原地改一个已固定快捷方式的名字 / 图标（设置页里「添加到桌面」时改名换图用）。
     *
     * <p>用系统的 {@code updateShortcuts}：同一个 ID 直接刷新分组和图标，桌面上的位置不变，
     * 不用先停用再重新固定（那样会多一次确认框、位置也会变）。
     *
     * @return true 表示系统里确实有这条、并且已经改好
     */
    public static boolean updatePinned(Context c, String shortcutId, String pkg,
                                      CharSequence name, String iconPath) {
        if (c == null || shortcutId == null || shortcutId.isEmpty()
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return false;
        }
        android.content.pm.ShortcutManager sm =
                c.getSystemService(android.content.pm.ShortcutManager.class);
        if (sm == null) {
            return false;
        }
        try {
            android.content.pm.ShortcutInfo old = null;
            for (android.content.pm.ShortcutInfo si : sm.getPinnedShortcuts()) {
                if (si != null && shortcutId.equals(si.getId())) {
                    old = si;
                    break;
                }
            }
            if (old == null || old.getIntent() == null) {
                return false;
            }
            android.content.pm.ShortcutInfo.Builder b =
                    new android.content.pm.ShortcutInfo.Builder(c, shortcutId)
                            .setShortLabel(name == null ? "" : name)
                            .setIntent(old.getIntent());
            Bitmap custom = com.jin.freeze.core.IconPick.load(iconPath);
            // 没换图就沿用这个页面的默认取图逻辑（主题图标 → 应用图标）
            Bitmap bmp = custom != null ? custom : appIcon(c, pkg, null);
            if (bmp != null) {
                b.setIcon(android.graphics.drawable.Icon.createWithBitmap(bmp));
            }
            sm.updateShortcuts(java.util.Collections.singletonList(b.build()));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 批量添加：串行请求，等桌面回报结果再发下一个。
     * 已固定、未安装的自动跳过；队列跑完回调 done（主线程）。
     */
    public static void pinAll(Context c, List<String> pkgs, Runnable done) {
        if (c == null || pkgs == null || pkgs.isEmpty()) {
            if (done != null) {
                done.run();
            }
            return;
        }
        QUEUE.clear();
        Set<String> pinned = pinnedPackages(c);
        PackageManager pm = c.getPackageManager();
        for (String key : pkgs) {
            if (key == null || key.isEmpty()) {
                continue;
            }
            try {
                pm.getApplicationInfo(packagePart(key), PackageManager.MATCH_DISABLED_COMPONENTS);
            } catch (Exception e) {
                continue;
            }
            String pkg = packagePart(key);
            int userId = userIdPart(key);
            String shortcutId = userId == 0 ? pkg : pkg + "_u" + userId;
            if (pinned.contains(key) && hasEnabledPinned(c, shortcutId)) {
                // 已在桌面的图标不重新弹固定确认，但要把列表里的重命名/新图标同步过去，
                // 否则「重命名后添加到桌面」看到的仍是旧名字。
                Intent intent = new Intent(ACTION_LAUNCH)
                        .putExtra(KEY_PACKAGE, userId == 0 ? pkg : pkg + "@" + userId);
                updatePinnedBitmap(c, shortcutId, resolveLabel(c, key, null),
                        appIcon(c, pkg, null), intent);
                continue;
            }
            if (!QUEUE.contains(key)) {
                QUEUE.add(key);
            }
        }
        // 用 Application Context 当宿主：恢复全部时页面会 recreate，队列不能跟着中断
        host = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        allDone = done;
        advance();
    }

    /** 桌面回报「已固定 / 被拒绝」：继续下一个。由 PinResultReceiver 调用。 */
    static void onPinResult(String token) {
        MAIN.post(() -> {
            // 只接受当前这一条的回报；超时后迟到的旧回调直接丢弃
            if (token != null && token.equals(currentToken)) {
                advance();
            }
        });
    }

    private static void advance() {
        final int gen = ++generation;
        Context c = host;
        if (c == null || QUEUE.isEmpty()) {
            currentToken = null;
            Runnable cb = allDone;
            host = null;
            allDone = null;
            if (cb != null) {
                cb.run();
            }
            return;
        }
        String key = QUEUE.poll();
        currentToken = key;
        request(c, key, null, null, key);
        // 桌面没回结果（部分 ROM 不回调）时按超时继续
        MAIN.postDelayed(() -> {
            if (gen == generation) {
                advance();
            }
        }, PIN_TIMEOUT_MS);
    }

    /**
     * 发起一次固定请求。
     * @param token 非空表示批量队列里的一个：带上回调，桌面确认/拒绝后继续下一个
     */
    private static void request(Context ctx, String key, CharSequence name, Drawable icon,
                                String token) {
        final String pkg = packagePart(key);
        final int userId = userIdPart(key);
        // 桌面固定分身快捷方式时就把「该包有双开」记进缓存：之后即使 clone_pkgs 被清掉，
        // 点图标也不会退化成直接 startActivity 触发 HyperOS 的「主应用/分身二选一」。
        if (userId != 0) {
            com.jin.freeze.core.LaunchTarget.rememberClone(ctx, pkg, true);
        }
        // 快捷方式 ID 用只含字母数字下划线的形式区分主应用和分身，
        // 避免「已固定主应用后，分身因 ID 冲突无法再添加」
        final String shortcutId = userId == 0 ? pkg : pkg + "_u" + userId;
        // 携带的实例键仍用 pkg@用户号，交给 QuickLaunchActivity 解析
        final String launchKey = userId == 0 ? pkg : pkg + "@" + userId;
        Intent intent = new Intent(ACTION_LAUNCH).putExtra(KEY_PACKAGE, launchKey);
        Bitmap bmp = appIcon(ctx, pkg, icon);
        CharSequence label = resolveLabel(ctx, key, name);
        // 这个应用已经固定在桌面：直接原地更新名称/图标，避免系统把旧图标当成已存在
        // 不刷新文案。重命名后再点「添加到桌面」走这里，桌面图标立刻跟着改名。
        if (hasEnabledPinned(ctx, shortcutId)
                && updatePinnedBitmap(ctx, shortcutId, label, bmp, intent)) {
            if (token != null) {
                onPinResult(token);
            } else {
                JinToast.show(ctx, "已更新桌面快捷方式");
            }
            return;
        }
        // 图标被停用置灰后仍在系统里：直接按同一个 ID 再发固定请求，HyperOS 不会再弹确认框，
        // 表现就是「点添加没反应 / 无法创建」。先原地刷新并重新启用，能复原就不重复请求。
        if (hasPinned(ctx, shortcutId)
                && updatePinnedBitmap(ctx, shortcutId, label, bmp, intent)
                && restorePinned(ctx, shortcutId)) {
            if (token != null) {
                onPinResult(token);
            } else {
                JinToast.show(ctx, "已恢复到桌面");
            }
            return;
        }
        pinRaw(ctx, shortcutId, label, bmp, intent, token);
    }

    /** 真正落桌面：26+ 走系统固定弹窗，24/25 走旧广播；MIUI 先兜「桌面快捷方式」权限。 */
    private static void pinRaw(Context ctx, String shortcutId, CharSequence label,
                               Bitmap bmp, Intent intent, String token) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (Boolean.FALSE.equals(miuiShortcutAllowed(ctx))) {
                // MIUI/HyperOS 的「桌面快捷方式」权限没开时，系统不会弹确认框，图标加不上。
                // 有 root/Shizuku 就先 appops 静默授予（AppOps 10017）再复查，
                // 授上了直接继续添加；确实授不上才提示用户去手动开启。
                PrivShell.exec("appops set " + ctx.getPackageName() + " 10017 allow", 8);
                if (Boolean.FALSE.equals(miuiShortcutAllowed(ctx))) {
                    if (token != null) {
                        QUEUE.clear();
                    }
                    JinToast.show(ctx, "请先开启「桌面快捷方式」权限");
                    return;
                }
            }
            if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) {
                JinToast.show(ctx, "添加到桌面失败：当前桌面不支持固定快捷方式");
                return;
            }
            IconCompat iconCompat = bmp != null
                    ? IconCompat.createWithBitmap(bmp)
                    : IconCompat.createWithResource(ctx, R.drawable.ic_launcher);
            // 只给 setIcon / setShortLabel / setIntent 三项，与 Hail 的 HShortcuts.addPinShortcut
            // 完全一致。绝不能 setActivity：一旦告诉桌面「这个快捷方式属于某个 Activity」，
            // HyperOS 就会按应用打开那套给它做图标放大 + 启动画面；留空才走静默启动。
            // Builder 和 requestPinShortcut 都用 Application context——Hail 传的是 app，
            // 传 Activity 会让桌面把图标关联到那个页面，点击时仍播启动动画。
            android.content.Context app = ctx.getApplicationContext();
            ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(app, shortcutId)
                    .setIcon(iconCompat)
                    .setShortLabel(label)
                    .setIntent(intent)
                    .build();
            android.content.IntentSender sender = null;
            if (token != null) {
                Intent cb = new Intent(ctx, PinResultReceiver.class)
                        .putExtra(PinResultReceiver.EXTRA_TOKEN, token);
                PendingIntent pi = PendingIntent.getBroadcast(ctx, token.hashCode(), cb,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                sender = pi.getIntentSender();
            }
            ShortcutManagerCompat.requestPinShortcut(app, info, sender);
        } else {
            Intent legacy = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            legacy.putExtra(Intent.EXTRA_SHORTCUT_INTENT, intent);
            legacy.putExtra(Intent.EXTRA_SHORTCUT_NAME, label);
            if (bmp != null) {
                legacy.putExtra(Intent.EXTRA_SHORTCUT_ICON, bmp);
            } else {
                legacy.putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                        Intent.ShortcutIconResource.fromContext(ctx, R.drawable.ic_launcher));
            }
            ctx.sendBroadcast(legacy);
        }
    }

    /** 当前已被桌面固定的凚快捷方式（包名）。API 25 以下返回空集。 */
    public static Set<String> pinnedPackages(Context c) {
        Set<String> out = new HashSet<>();
        if (c == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return out;
        }
        try {
            android.content.pm.ShortcutManager sm =
                    c.getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null) {
                return out;
            }
            for (android.content.pm.ShortcutInfo si : sm.getPinnedShortcuts()) {
                if (si == null) {
                    continue;
                }
                String pkg = null;
                Intent it = si.getIntent();
                if (it != null && ACTION_LAUNCH.equals(it.getAction())) {
                    pkg = it.getStringExtra(KEY_PACKAGE);
                }
                if (pkg == null || pkg.isEmpty()) {
                    pkg = si.getId();
                    // 分身快捷方式 ID 是 pkg_u999，转回实例键 pkg@999 再比较
                    int u = pkg.lastIndexOf("_u");
                    if (u > 0) {
                        String tail = pkg.substring(u + 2);
                        if (tail.matches("\\d+")) {
                            pkg = pkg.substring(0, u) + "@" + tail;
                        }
                    }
                }
                if (pkg != null && !pkg.isEmpty()) {
                    out.add(pkg);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 应用原始图标，按 Hail 的 64dp 画成位图；冻结包查不到时退回列表里已加载的图标。 */
    private static Bitmap appIcon(Context c, String pkg, Drawable fallback) {
        int size = Ui.dp(c, ICON_SIZE_DP);
        Drawable d = null;
        try {
            ApplicationInfo ai = c.getPackageManager()
                    .getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
            // 与列表同一套取图逻辑：优先主题图标，取不到再退回应用自身图标
            d = AppIconCache.load(c, pkg, ai);
        } catch (Exception ignored) {
        }
        if (d == null) {
            d = fallback;
        }
        if (d == null) {
            try {
                d = c.getPackageManager().getDefaultActivityIcon();
            } catch (Exception ignored) {
            }
        }
        return LaunchTarget.bitmap(d, size);
    }

    /** 批量/恢复没有显式名称时：重命名过的用自定义名，否则用系统应用名。 */
    private static CharSequence fallbackLabel(Context c, String key) {
        String custom = customName(c, key);
        return custom.isEmpty() ? appLabel(c, packagePart(key)) : custom;
    }

    /**
     * 快捷方式名称统一口径：列表里重命名过的永远优先，其次用调用方给的名称，
     * 最后才回退系统应用名。分身沿用重命名后的原名，不额外拼「(双开)」。
     */
    private static CharSequence resolveLabel(Context c, String key, CharSequence name) {
        String custom = customName(c, key);
        if (custom.isEmpty()) {
            custom = customName(c, packagePart(key));
        }
        if (!custom.isEmpty()) {
            return custom;
        }
        if (name != null && name.length() > 0) {
            return name;
        }
        return fallbackLabel(c, key);
    }

    /**
     * MIUI/HyperOS 的「桌面快捷方式」权限对应自身的 AppOps 10017：
     * 允许 / 拒绝 / 其它（或非小米设备、取不到）三种结果，后者返回 null 不拦。
     */
    private static Boolean miuiShortcutAllowed(Context c) {
        if (!"xiaomi".equalsIgnoreCase(Build.MANUFACTURER)) {
            return null;
        }
        try {
            android.app.AppOpsManager am = (android.app.AppOpsManager)
                    c.getSystemService(Context.APP_OPS_SERVICE);
            if (am == null) {
                return null;
            }
            java.lang.reflect.Method m = android.app.AppOpsManager.class.getMethod(
                    "checkOpNoThrow", int.class, int.class, String.class);
            int mode = (int) m.invoke(am, 10017,
                    android.os.Process.myUid(), c.getPackageName());
            if (mode == android.app.AppOpsManager.MODE_ALLOWED) {
                return Boolean.TRUE;
            }
            return mode == android.app.AppOpsManager.MODE_IGNORED ? Boolean.FALSE : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 名单里保存的自定义显示名（空 = 没重命名）。 */
    private static String customName(Context c, String key) {
        try {
            String raw = c.getSharedPreferences("freeze_list", Context.MODE_PRIVATE)
                    .getString("app_names", "{}");
            return new org.json.JSONObject(raw).optString(key, "");
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static CharSequence appLabel(Context c, String pkg) {
        try {
            ApplicationInfo ai = c.getPackageManager()
                    .getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
            CharSequence l = ai.loadLabel(c.getPackageManager());
            if (l != null && l.length() > 0) {
                return l;
            }
        } catch (Exception ignored) {
        }
        return pkg;
    }
}
