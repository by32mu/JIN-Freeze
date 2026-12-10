package com.jin.freeze.core;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Build;

import com.jin.freeze.R;
import com.jin.freeze.ui.QuickLaunchActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * 「打开列表 / 一键冻结 / 一键解冻」三条快捷方式。
 * 现在只发布动态快捷方式：manifest 里的静态声明已清空，因为 MIUI 桌面按 iconRes 取图时
 * 会把三条画成同一个图标；动态快捷方式把渲染好的位图直接带在 ShortcutInfo 里，逐条独立。
 */
public final class ShortcutSync {

    public static final String ID_OPEN_LIST = "open_freeze_list";
    public static final String ID_FREEZE_ALL = "freeze_all";
    public static final String ID_UNFREEZE_ALL = "unfreeze_all";
    /** 动态快捷方式用独立 id，避免与历史版本残留的静态 id 混淆。 */
    private static final String DYN_PREFIX = "dyn_";

    private ShortcutSync() {
    }

    /** 上次发布的签名：位图内容只跟「图标边长 + 三枚资源」有关，这两样没变就不必重发。 */
    private static final String PREF_SIG = "shortcut_sig";
    private static final String PREFS = "freeze_list";

    public static void publish(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            return;
        }
        ShortcutManager sm = ctx.getSystemService(ShortcutManager.class);
        if (sm == null) {
            return;
        }
        // 每次冷启动都 setDynamicShortcuts 会让 ShortcutService 把三张位图另存三份新文件
        // （/data/system_ce/0/shortcut_service/bitmaps/<包名>/ 只增不删，实测每次冷启动 +3）。
        // 位图内容只由「边长 + 资源 id」决定，两者没变、快捷方式也没被用户删掉，就直接跳过。
        String sig = iconSize(ctx) + "|" + R.drawable.ic_shortcut_list + "|"
                + R.drawable.ic_shortcut_freeze + "|" + R.drawable.ic_shortcut_unfreeze;
        boolean sameSig = sig.equals(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(PREF_SIG, null));
        if (sameSig && sameShortcutSet(sm)) {
            return;
        }
        try {
            List<ShortcutInfo> list = new ArrayList<>();
            // 一比一照抄 Hail 的 HShortcuts.addDynamicShortcutAction：Intent 只带 action，
            // 不 setClass / setComponent / setPackage，也不加任何 FLAG。
            // 一旦带 component，桌面会把它当「打开凚的页面」，播图标放大成卡片的启动动画；
            // 只有 action 才走系统隐式分发，落到透明落地壳静默执行（Hail 就是这么做的）。
            list.add(build(ctx, DYN_PREFIX + ID_OPEN_LIST,
                    R.string.sc_open_list, R.string.sc_open_list_long,
                    R.drawable.ic_shortcut_list,
                    new Intent(QuickLaunchActivity.ACTION_OPEN_FREEZE_LIST)));
            list.add(build(ctx, DYN_PREFIX + ID_FREEZE_ALL,
                    R.string.sc_freeze_all, R.string.sc_freeze_all_long,
                    R.drawable.ic_shortcut_freeze,
                    new Intent(QuickLaunchActivity.ACTION_FREEZE_ALL)));
            list.add(build(ctx, DYN_PREFIX + ID_UNFREEZE_ALL,
                    R.string.sc_unfreeze_all, R.string.sc_unfreeze_all_long,
                    R.drawable.ic_shortcut_unfreeze,
                    new Intent(QuickLaunchActivity.ACTION_UNFREEZE_ALL)));
            sm.setDynamicShortcuts(list);
            // 发布成功才记签名：失败时下次冷启动还会重试
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(PREF_SIG, sig).apply();
        } catch (Exception e) {
            android.util.Log.e("ShortcutSync", "publish dynamic shortcuts failed", e);
        }
    }

    /** 系统里的三条动态快捷方式还在不在（用户长按移除过就会缺，缺了必须重发）。 */
    private static boolean sameShortcutSet(ShortcutManager sm) {
        try {
            List<ShortcutInfo> cur = sm.getDynamicShortcuts();
            if (cur == null || cur.size() != 3) {
                return false;
            }
            java.util.Set<String> ids = new java.util.HashSet<>();
            for (ShortcutInfo s : cur) {
                ids.add(s.getId());
            }
            return ids.contains(DYN_PREFIX + ID_OPEN_LIST)
                    && ids.contains(DYN_PREFIX + ID_FREEZE_ALL)
                    && ids.contains(DYN_PREFIX + ID_UNFREEZE_ALL);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 桌面期望的大图标边长（取不到按 192）。 */
    private static int iconSize(Context ctx) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                int s = am.getLauncherLargeIconSize();
                if (s > 0) {
                    return s;
                }
            }
        } catch (Throwable ignored) {
            // 取不到就用 192 兜底
        }
        return 192;
    }

    private static ShortcutInfo build(Context ctx, String id, int shortLabel,
                                      int longLabel, int icon, Intent intent) {
        return new ShortcutInfo.Builder(ctx, id)
                .setShortLabel(ctx.getString(shortLabel))
                .setLongLabel(ctx.getString(longLabel))
                // 位图跨进程可用；资源 id 在某些启动器会被当成单色图标重绘
                .setIcon(Icon.createWithBitmap(renderIcon(ctx, icon)))
                .setIntent(intent)
                .build();
    }

    /**
     * 把矢量图标渲染成位图（ARGB_8888、透明底）。
     *
     * <p>尺寸取桌面自己期望的大图标边长（{@code getLauncherLargeIconSize}），不要写死小数值：
     * 桌面图标槽位是固定的，位图比槽位小的话启动器只会居中留白、不会放大，
     * 落在桌面上就比旁边的应用图标「小一截」。
     */
    public static android.graphics.Bitmap renderIcon(Context ctx, int resId) {
        int size = iconSize(ctx);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
        android.graphics.drawable.Drawable d =
                androidx.core.content.ContextCompat.getDrawable(ctx, resId);
        if (d == null) {
            return bmp;
        }
        d = d.mutate();
        d.setBounds(0, 0, size, size);
        d.draw(canvas);
        return bmp;
    }
}
