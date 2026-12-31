package com.jin.freeze.widget;

import android.app.Activity;
import android.app.Dialog;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.ui.QuickLaunchActivity;
import com.jin.freeze.ui.Ui;

import java.util.List;

/**
 * 桌面大文件夹小组件底部按钮的二级选择框：点一下出「压制 / 解禁」两个选项。
 *
 * <p>AppWidget 的 RemoteViews 只能挂点击，不能直接弹 Dialog，也没有长按回调，
 * 所以用这个透明壳 Activity 承接点击，弹一个和凚其它弹窗同主题的小 dialog；
 * 选完再交给 {@link QuickLaunchActivity} 的整批链路，只处理小组件配置里的应用。
 */
public class JinWidgetActionActivity extends Activity {

    private Dialog dialog;
    private boolean actionChosen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int widgetId = getIntent() == null ? AppWidgetManager.INVALID_APPWIDGET_ID
                : getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }
        JinFolderWidgetStore.Config cfg = JinFolderWidgetStore.load(this, widgetId);
        List<String> apps = cfg.apps;
        if (apps == null || apps.isEmpty()) {
            finish();
            return;
        }
        final String[] keys = apps.toArray(new String[0]);
        showDialog(widgetId, keys);
    }

    private void showDialog(final int widgetId, final String[] keys) {
        final float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * d);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, Math.round(14 * d), pad, Math.round(6 * d));

        TextView title = new TextView(this);
        title.setText(R.string.widget_action_title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(Ui.color(this, R.color.text_primary));
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(6 * d)));

        // 与凚列表底部按钮 / 长按解冻图标同口径：保留桌面图标（暂停模式）用双竖杠，
        // 冻结模式用雪花；「解禁」用对应开锁标。每次弹框实时读，设置里切换后立即跟随。
        boolean pauseStyle = getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON, false);
        int pressIcon = pauseStyle ? R.drawable.ic_sc_fab_pause : R.drawable.ic_sc_fab_freeze;
        int unpressIcon = pauseStyle ? R.drawable.ic_sc_unlock_pause : R.drawable.ic_sc_unlock_snow;
        root.addView(optionRow(pressIcon, R.string.widget_press,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        runAction(widgetId, keys, true);
                    }
                }));
        root.addView(divider());
        root.addView(optionRow(unpressIcon, R.string.widget_unpress,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        runAction(widgetId, keys, false);
                    }
                }));
        root.addView(divider());

        TextView cancel = new TextView(this);
        cancel.setText(R.string.widget_config_cancel);
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        cancel.setTextColor(Ui.color(this, R.color.text_secondary));
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinHeight(Math.round(44 * d));
        cancel.setBackgroundResource(selectableBg());
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dialog != null) {
                    dialog.dismiss();
                }
            }
        });
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(44 * d));
        cancelLp.topMargin = Math.round(2 * d);
        root.addView(cancel, cancelLp);

        dialog = new Dialog(this, R.style.Theme_Jin_Alert);
        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(dialogInterface -> {
            if (!actionChosen) {
                finish();
            }
        });
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(Math.round(272 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private LinearLayout optionRow(int iconRes, int textRes, View.OnClickListener click) {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setBackgroundResource(selectableBg());
        row.setPadding(Math.round(4 * d), 0, Math.round(4 * d), 0);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        int iconSize = Math.round(26 * d);
        row.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));

        TextView label = new TextView(this);
        label.setText(textRes);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setTextColor(Ui.color(this, R.color.text_primary));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Math.round(12 * d);
        row.addView(label, lp);

        row.setMinimumHeight(Math.round(52 * d));
        row.setOnClickListener(click);
        return row;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(getColor(R.color.divider));
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1 * getResources().getDisplayMetrics().density))));
        return v;
    }

    private int selectableBg() {
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                && tv.resourceId != 0) {
            return tv.resourceId;
        }
        return 0;
    }

    private void runAction(int widgetId, String[] keys, boolean freeze) {
        actionChosen = true;
        Intent action = new Intent(this, QuickLaunchActivity.class)
                .setAction(freeze ? QuickLaunchActivity.ACTION_FREEZE_ALL
                        : QuickLaunchActivity.ACTION_UNFREEZE_ALL)
                .putExtra(QuickLaunchActivity.EXTRA_KEYS, keys)
                .putExtra(JinFolderWidgetProvider.EXTRA_FROM_WIDGET, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .setPackage(getPackageName());
        try {
            startActivity(action);
        } catch (Throwable ignored) {
        }
        if (dialog != null) {
            dialog.dismiss();
        }
        finish();
    }
}