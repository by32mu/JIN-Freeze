package com.jin.freeze.widget;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import com.jin.freeze.R;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.FreezeStyle;
import com.jin.freeze.core.LaunchTarget;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.SuspendSupport;
import com.jin.freeze.ui.QuickLaunchActivity;
import com.jin.freeze.ui.ShortcutPin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 给桌面「大文件夹」小组件的 GridView 供数。
 *
 * <p>每个 item 的点击都走 {@link QuickLaunchActivity} 的
 * {@code com.jin.freeze.action.LAUNCH}（和快捷方式同一条解冻+启动链路），
 * 只多带一个 {@code jin_from_widget} 标记，让 QuickLaunchActivity 收尾时刷新小组件。
 */
public class JinFolderWidgetService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        int widgetId = intent == null
                ? AppWidgetManager.INVALID_APPWIDGET_ID
                : intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        return new Factory(getApplicationContext(), widgetId);
    }

    private static final class Entry {
        String key;
        String pkg;
        int userId;
        String label;
        ApplicationInfo info;
        /** 每个用户（主用户/分身）自己的真实状态，onDataSetChanged 时一次算好，getViewAt 不再查系统。 */
        boolean disabled;
        boolean paused;
        boolean sysOff;
    }

    /** 分身状态真值缓存：按用户缓存停用包集合 + 已查询的暂停包结果。 */
    private static final class CloneTruth {
        long at;
        Set<String> disabled;
        Set<String> suspended = new HashSet<>();
        Set<String> queried = new HashSet<>();
    }

    private static final long CLONE_TRUTH_TTL_MS = 30_000L;
    private static final Map<Integer, CloneTruth> CLONE_TRUTH = new HashMap<>();

    /** 冻结/解冻或离开列表后清掉分身状态缓存，下一次刷新按系统真值重查。 */
    public static void invalidateCloneStateCache() {
        synchronized (CLONE_TRUTH) {
            CLONE_TRUTH.clear();
        }
    }

    private static Map<Integer, CloneTruth> cloneTruthFor(Map<Integer, Set<String>> need) {
        Map<Integer, CloneTruth> out = new HashMap<>();
        if (need == null || need.isEmpty()) {
            return out;
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<Integer, Set<String>> req : need.entrySet()) {
            int userId = req.getKey();
            Set<String> pkgs = req.getValue();
            if (pkgs == null || pkgs.isEmpty()) {
                continue;
            }
            CloneTruth truth;
            synchronized (CLONE_TRUTH) {
                truth = CLONE_TRUTH.get(userId);
            }
            // 过期的、或上次停用真值没读到的缓存不再复用
            boolean usable = truth != null
                    && now - truth.at < CLONE_TRUTH_TTL_MS
                    && truth.disabled != null;
            if (!usable) {
                truth = null;
            }
            List<String> missing = new ArrayList<>();
            if (truth == null) {
                missing.addAll(pkgs);
            } else {
                for (String p : pkgs) {
                    if (!truth.queried.contains(p)) {
                        missing.add(p);
                    }
                }
            }
            if (truth == null || !missing.isEmpty()) {
                // 合并而不是整表覆盖：多个小组件配置了不同的分身集合时互相不打断
                CloneTruth next = new CloneTruth();
                next.at = now;
                if (truth != null) {
                    next.disabled = truth.disabled;
                    next.suspended = new HashSet<>(truth.suspended);
                    next.queried = new HashSet<>(truth.queried);
                } else {
                    next.disabled = disabledPackagesFor(userId);
                    next.suspended = new HashSet<>();
                    next.queried = new HashSet<>();
                }
                if (!missing.isEmpty()) {
                    Set<String> susp = SuspendSupport.suspendedTruth(missing, userId);
                    if (susp != null) {
                        next.queried.addAll(missing);
                        next.suspended.addAll(susp);
                    }
                    // 读失败时这些包不标 queried，下次刷新重试
                }
                truth = next;
                synchronized (CLONE_TRUTH) {
                    CLONE_TRUTH.put(userId, truth);
                }
            }
            out.put(userId, truth);
        }
        return out;
    }

    /** 读指定用户下的停用包；分身必须按自己的用户查，不能共用主用户的结果。 */
    private static Set<String> disabledPackagesFor(int userId) {
        PrivShell.Result r = PrivShell.exec("pm list packages -d --user " + userId, 30);
        if (r == null || r.timeout) {
            return null;
        }
        Set<String> set = new HashSet<>();
        boolean any = false;
        if (r.out != null) {
            for (String line : r.out.split("\n")) {
                String t = line.trim();
                if (t.startsWith("package:")) {
                    set.add(t.substring("package:".length()).trim());
                    any = true;
                }
            }
        }
        // 一行 package: 都没有：退出码 0 表示确实没有冻结应用，非 0 才算读失败
        if (!any && r.code != 0) {
            return null;
        }
        return set;
    }

    /** 图标位图内存缓存：按 包名|用户|图标大小|是否冻结 缓存，避免滚动时反复画。 */
    private static final LruCache<String, Bitmap> ICON_CACHE =
            new LruCache<String, Bitmap>(12 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return Math.max(1, value.getByteCount() / 1024);
                }
            };

    private static final class Factory implements RemoteViewsService.RemoteViewsFactory {
        private final Context context;
        private final int widgetId;
        private final List<Entry> entries = new ArrayList<>();
        private int iconSize = JinFolderWidgetStore.DEFAULT_ICON_SIZE;
        private boolean showNames = true;

        Factory(Context context, int widgetId) {
            this.context = context;
            this.widgetId = widgetId;
        }

        @Override
        public void onCreate() {
        }

        @Override
        public void onDataSetChanged() {
            entries.clear();
            if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
                return;
            }
            try {
                JinFolderWidgetStore.Config cfg = JinFolderWidgetStore.load(context, widgetId);
                iconSize = JinFolderWidgetStore.clamp(cfg.iconSize,
                        JinFolderWidgetStore.MIN_ICON_SIZE, JinFolderWidgetStore.MAX_ICON_SIZE);
                showNames = cfg.showNames;
                Set<String> suspended = SuspendSupport.cached(context);
                boolean keepIcon = context.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, Context.MODE_PRIVATE)
                        .getBoolean(com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON, false);
                Map<Integer, Set<String>> clonePkgs = new HashMap<>();
                for (String key : cfg.apps) {
                    String pkg = JinFolderWidgetStore.packagePart(key);
                    if (pkg == null || pkg.isEmpty()) {
                        continue;
                    }
                    ApplicationInfo ai = JinFolderWidgetStore.appInfo(context, pkg);
                    if (ai == null) {
                        // 已卸载：跳过，不让小组件留空白格子
                        continue;
                    }
                    Entry e = new Entry();
                    e.key = key;
                    e.pkg = pkg;
                    e.userId = JinFolderWidgetStore.userIdPart(key);
                    e.info = ai;
                    e.label = JinFolderWidgetStore.appLabel(context, key, ai);
                    entries.add(e);
                    if (e.userId != 0) {
                        Set<String> pool = clonePkgs.get(e.userId);
                        if (pool == null) {
                            pool = new HashSet<>();
                            clonePkgs.put(e.userId, pool);
                        }
                        pool.add(pkg);
                    }
                }
                Map<Integer, CloneTruth> cloneTruth = cloneTruthFor(clonePkgs);
                for (Entry e : entries) {
                    if (e.userId == 0) {
                        boolean disabled = !LaunchTarget.enabled(context, e.pkg);
                        boolean paused = suspended.contains(e.pkg);
                        e.sysOff = disabled && isSystemDisabled(context, e);
                        // 冻结态且该应用偏好暂停时，即便本机暂停缓存没记，也按暂停态显示
                        if ((disabled || paused) && !paused
                                && FreezeStyle.usePause(context, e.key, e.pkg, keepIcon)) {
                            paused = true;
                        }
                        e.disabled = disabled;
                        e.paused = paused;
                    } else {
                        CloneTruth truth = cloneTruth.get(e.userId);
                        // 读失败按“未知=未停用”处理，不拿主用户的启用状态顶分身
                        e.disabled = truth != null && truth.disabled != null
                                && truth.disabled.contains(e.pkg);
                        e.paused = truth != null && truth.suspended.contains(e.pkg);
                        e.sysOff = false;
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void onDestroy() {
            entries.clear();
        }

        @Override
        public int getCount() {
            return entries.size();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            if (position < 0 || position >= entries.size()) {
                return null;
            }
            Entry e = entries.get(position);
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.item_widget_app);
            rv.setTextViewText(R.id.widget_app_name, e.label);
            // 名称行整体控制显隐：状态标与名称同属一行，关闭名称时一起隐藏
            rv.setViewVisibility(R.id.widget_app_name_row, showNames ? View.VISIBLE : View.GONE);
            rv.setContentDescription(R.id.widget_app_root, e.label);

            int state = stateOf(e);
            boolean frozen = state != STATE_NONE;
            Bitmap icon = iconBitmap(context, e, iconSize);
            if (icon != null) {
                rv.setImageViewBitmap(R.id.widget_app_icon, icon);
            }
            if (state == STATE_NONE) {
                rv.setViewVisibility(R.id.widget_app_badge, View.GONE);
            } else {
                rv.setViewVisibility(R.id.widget_app_badge, View.VISIBLE);
                rv.setImageViewResource(R.id.widget_app_badge,
                        state == STATE_SYS_OFF ? R.drawable.ic_no_disable_badge
                                : state == STATE_PAUSE ? R.drawable.ic_state_pause
                                : R.drawable.ic_state_freeze);
            }

            Intent fill = new Intent(ShortcutPin.ACTION_LAUNCH)
                    .putExtra(ShortcutPin.KEY_PACKAGE, e.key)
                    .putExtra(JinFolderWidgetProvider.EXTRA_FROM_WIDGET, true)
                    .setPackage(context.getPackageName());
            rv.setOnClickFillInIntent(R.id.widget_app_root, fill);
            return rv;
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public long getItemId(int position) {
            if (position < 0 || position >= entries.size()) {
                return 0;
            }
            return entries.get(position).key.hashCode();
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }
    }

    private static final int STATE_NONE = 0;
    private static final int STATE_FREEZE = 1;
    private static final int STATE_PAUSE = 2;
    private static final int STATE_SYS_OFF = 3;

    /**
     * 与凚列表同口径判断应用状态：
     * 系统预置停用（设置里显示 DISABLED 的系统应用）→ 红圈斜杠；
     * 凚暂停（suspended，含偏好暂停的兜底）→ 双竖杠；凚冻结（disabled-user）→ 雪花。
     * 主用户与分身各自按本用户真值判断，不再拿主包状态顶替分身。
     */
    private static int stateOf(Entry e) {
        try {
            boolean frozen = e.disabled || e.paused;
            if (!frozen) {
                return STATE_NONE;
            }
            if (e.sysOff) {
                return STATE_SYS_OFF;
            }
            if (e.paused) {
                return STATE_PAUSE;
            }
            return STATE_FREEZE;
        } catch (Throwable t) {
            return STATE_NONE;
        }
    }

    private static boolean isSystemDisabled(Context c, Entry e) {
        boolean system = e.info != null
                && (e.info.flags & (ApplicationInfo.FLAG_SYSTEM
                | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        if (!system) {
            return false;
        }
        try {
            return c.getPackageManager().getApplicationEnabledSetting(e.pkg)
                    == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable t) {
            return false;
        }
    }

    // 红线（2026-12-27 用户确认）：小组件图标必须始终全彩绘制，不随冻结/暂停状态置灰；灰色不是 bug，不要改。
    private static Bitmap iconBitmap(Context c, Entry e, int iconSizeDp) {
        String cacheKey = e.pkg + "|" + e.userId + "|" + iconSizeDp;
        Bitmap hit = ICON_CACHE.get(cacheKey);
        if (hit != null) {
            return hit;
        }
        try {
            Drawable d = AppIconCache.load(c, e.pkg, e.info);
            if (d == null) {
                d = c.getPackageManager().getDefaultActivityIcon();
            }
            if (d == null) {
                return null;
            }
            float density = c.getResources().getDisplayMetrics().density;
            int canvasPx = Math.max(1, Math.round(
                    c.getResources().getDimension(R.dimen.widget_app_icon_canvas_size)));
            int iconPx = Math.max(1, Math.round(iconSizeDp * density));
            Bitmap out = Bitmap.createBitmap(canvasPx, canvasPx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            float left = (canvasPx - iconPx) / 2f;
            float right = left + iconPx;
            d.setBounds(Math.round(left), Math.round(left), Math.round(right), Math.round(right));
            d.draw(canvas);
            ICON_CACHE.put(cacheKey, out);
            return out;
        } catch (Throwable t) {
            return null;
        }
    }
}