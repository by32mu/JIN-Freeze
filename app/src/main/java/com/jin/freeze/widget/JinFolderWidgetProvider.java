package com.jin.freeze.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.RemoteViews;

import com.jin.freeze.R;
import com.jin.freeze.ui.ShortcutPin;

import java.util.List;

/**
 * 桌面「大文件夹」小组件：展示冻结名单里勾选的应用，点图标走
 * {@link QuickLaunchActivity} 的 LAUNCH 链路（先解冻再启动）。
 *
 * <p>保存刷新按最初的版本：单个 GridView + setNumColumns，保存后
 * {@code updateAppWidget} 一次并 {@code notifyAppWidgetViewDataChanged} 一次。
 */
public class JinFolderWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_REFRESH = "com.jin.freeze.action.REFRESH_FOLDER_WIDGET";
    /** 小组件 item 点击时带的标记，QuickLaunchActivity 收尾时据此刷新所有小组件。 */
    public static final String EXTRA_FROM_WIDGET = "jin_from_widget";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null) {
            return;
        }
        JinFolderWidgetService.invalidateCloneStateCache();
        updateWidgets(context, appWidgetManager, appWidgetIds, false);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        super.onDeleted(context, appWidgetIds);
        JinFolderWidgetStore.delete(context, appWidgetIds);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (context == null || intent == null) {
            return;
        }
        if (ACTION_REFRESH.equals(intent.getAction())) {
            refreshAll(context);
        }
    }

    /** 刷新凚的所有大文件夹小组件。没有小组件时直接返回，不产生开销。 */
    public static void refreshAll(Context context) {
        if (context == null) {
            return;
        }
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            if (mgr == null) {
                return;
            }
            int[] ids = mgr.getAppWidgetIds(
                    new ComponentName(context, JinFolderWidgetProvider.class));
            if (ids == null || ids.length == 0) {
                return;
            }
            updateWidgets(context, mgr, ids, true);
        } catch (Throwable ignored) {
        }
    }

    private static final java.util.concurrent.atomic.AtomicLong REFRESH_SEQ =
            new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
    /** 内边距 0/1px 交替计数，用来触发桌面重排重绘，与适配器 URI 解耦。 */
    private static final java.util.concurrent.atomic.AtomicLong PADDING_SEQ =
            new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());

    private static void updateWidgets(Context context, AppWidgetManager mgr, int[] ids,
                                      boolean scheduleRetries) {
        final Context app = context.getApplicationContext();
        // 一次保存只换一次数据 URI；延迟补发沿用同一个 URI，避免反复重建适配器和重复加载图标位图
        final long dataSeq = REFRESH_SEQ.incrementAndGet();
        for (int id : ids) {
            try {
                JinFolderWidgetStore.Config cfg = JinFolderWidgetStore.load(app, id);
                RemoteViews rv = buildRemoteViews(app, id, cfg, dataSeq,
                        PADDING_SEQ.incrementAndGet());
                mgr.updateAppWidget(id, rv);
                mgr.notifyAppWidgetViewDataChanged(id, R.id.widget_app_grid);
                // 桌面切回前台需要一点时间，部分新桌面在后台收到更新时只更新了视图内部数据，
                // 没重绘画面。桌面恢复后再补发两次，只重发 RemoteViews 触发重排，不重建数据。
                if (scheduleRetries) {
                    final AppWidgetManager dm = mgr;
                    final int[] dids = new int[]{id};
                    android.os.Handler h =
                            new android.os.Handler(android.os.Looper.getMainLooper());
                    h.postDelayed(() -> repaintWidgets(app, dm, dids, dataSeq), 650);
                    h.postDelayed(() -> repaintWidgets(app, dm, dids, dataSeq), 1600);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void repaintWidgets(Context app, AppWidgetManager mgr, int[] ids,
                                       long dataSeq) {
        for (int id : ids) {
            try {
                JinFolderWidgetStore.Config cfg = JinFolderWidgetStore.load(app, id);
                RemoteViews rv = buildRemoteViews(app, id, cfg, dataSeq,
                        PADDING_SEQ.incrementAndGet());
                mgr.updateAppWidget(id, rv);
            } catch (Throwable ignored) {
            }
        }
    }

    private static RemoteViews buildRemoteViews(Context context, int widgetId,
                                                 JinFolderWidgetStore.Config cfg,
                                                 long dataSeq, long paddingSeq) {
        int cols = JinFolderWidgetStore.clamp(cfg.columns,
                JinFolderWidgetStore.MIN_COLUMNS, JinFolderWidgetStore.MAX_COLUMNS);
        RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_jin_folder);
        rv.setInt(R.id.widget_app_grid, "setNumColumns", cols);
        // 小米新版桌面（HyperOS Flutter 桌面）只在小组件发生布局变化时才重绘缓存：
        // 仅改透明度或适配器数据时画面会停留在旧帧。每次刷新让根布局内边距在 0/1px 间
        // 交替，触发一次轻量的 requestLayout，强制桌面重绘，视觉上不可察觉。
        rv.setViewPadding(R.id.widget_root, (paddingSeq & 1L) == 0L ? 1 : 0, 0, 0, 0);

        String title = cfg.title == null ? "" : cfg.title.trim();
        rv.setTextViewText(R.id.widget_title, title);
        rv.setViewVisibility(R.id.widget_title,
                title.isEmpty() ? View.GONE : View.VISIBLE);
        // 用 View.setAlpha：小米桌面不生效 ImageView.setImageAlpha
        rv.setFloat(R.id.widget_background, "setAlpha",
                JinFolderWidgetStore.clamp(cfg.backgroundAlpha, 0, 255) / 255f);

        Intent serviceIntent = new Intent(context, JinFolderWidgetService.class);
        serviceIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        // 与最初版本一致：URI 带图标大小/列数，变化时桌面重新向 Factory 取数
        serviceIntent.setData(Uri.parse("jin://folder-widget/" + widgetId + "/"
                + cfg.iconSize + "/" + cols + "?r=" + dataSeq));
        rv.setRemoteAdapter(R.id.widget_app_grid, serviceIntent);
        rv.setEmptyView(R.id.widget_app_grid, R.id.widget_empty);

        // 模板必须 MUTABLE（Android 12+），item 的 fill-in intent 才能把 package extra 填进来
        Intent template = new Intent(ShortcutPin.ACTION_LAUNCH)
                .setPackage(context.getPackageName());
        PendingIntent templatePi = PendingIntent.getActivity(
                context, widgetId, template,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        rv.setPendingIntentTemplate(R.id.widget_app_grid, templatePi);

        // 点标题/空白区域打开配置页
        Intent config = new Intent(context, JinFolderWidgetConfigureActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        PendingIntent configPi = PendingIntent.getActivity(
                context, widgetId + 100000, config,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        rv.setOnClickPendingIntent(R.id.widget_title, configPi);
        rv.setOnClickPendingIntent(R.id.widget_root, configPi);

        // 底部中间按钮：点击后由透明壳 JinWidgetActionActivity 弹「压制 / 解禁」
        List<String> apps = cfg.apps;
        if (apps == null || apps.isEmpty()) {
            rv.setViewVisibility(R.id.widget_press_hit, View.GONE);
        } else {
            String desc = context.getString(R.string.widget_action_title);
            rv.setViewVisibility(R.id.widget_press_hit, View.VISIBLE);
            rv.setImageViewResource(R.id.widget_press, R.drawable.ic_widget_jin_logo);
            // 只给内层图标设置透明度：外层壳保持不透明，否则内外两层 alpha 会相乘，
            // 滑块调出来的透明度和实际显示不一致
            float alpha = JinFolderWidgetStore.clamp(cfg.buttonAlpha, 0, 255) / 255f;
            rv.setFloat(R.id.widget_press_hit, "setAlpha", 1f);
            rv.setFloat(R.id.widget_press, "setAlpha", alpha);
            rv.setContentDescription(R.id.widget_press_hit, desc);
            Intent press = new Intent(context, JinWidgetActionActivity.class)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
            PendingIntent pressPi = PendingIntent.getActivity(
                    context, widgetId + 200000, press,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            rv.setOnClickPendingIntent(R.id.widget_press_hit, pressPi);
        }

        return rv;
    }
}