package com.jin.freeze.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 「应用小卡」弹窗：版式照搬提取安装包成功后的收尾弹窗（{@link ApkExportDone}）——
 * 顶部应用图标 + 名称 + 包名，下面一行标题、一段灰色说明，右下角一排蓝色文字按钮，
 * 卡片宽度占屏 80%，居中显示。
 *
 * <p>用于「正在运行 / 耗电审计」详情页里的强制停止确认、移出列表确认，以及
 * 「加入冻结列表」的分组选择（只问分组，不问使用模式）。
 */
public final class JinCompactDialog {

    private JinCompactDialog() {
    }

    /**
     * @param pkg     应用包名（取图标、显示副标题）
     * @param label   应用名
     * @param title   卡片标题，例如「强制停止」「加入冻结列表」
     * @param desc    灰色说明，可为 null
     * @param extra   说明与按钮之间的自定义内容（分组单选行等），可为 null
     * @param labels  按钮文字，靠右横排
     * @param actions 与 labels 一一对应，点了先关弹窗再执行
     */
    public static AlertDialog show(Activity act, String pkg, String label, String title,
                                   CharSequence desc, View extra,
                                   String[] labels, Runnable[] actions) {
        return show(act, null, pkg, label, title, desc, extra, labels, actions);
    }

    /**
     * 从「应用详情卡」里弹出的确认卡：详情卡原样留在下面，只是暂时隐掉，
     * 确认 / 返回之后它自己回来——回到的仍是这张应用详情，而不是列表主页
     * （用户 2026-12-11 口径）。
     *
     * @param detail 弹出的详情卡，可为 null（普通场景）
     */
    public static AlertDialog show(Activity act, Dialog detail, String pkg, String label,
                                   String title, CharSequence desc, View extra,
                                   String[] labels, Runnable[] actions) {
        if (act == null || act.isFinishing()) {
            return null;
        }
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(act, 18);
        box.setPadding(pad, Ui.dp(act, 12), pad, Ui.dp(act, 8));
        addAppHead(act, box, pkg, label);

        TextView titleView = Ui.text(act, title, 13, Ui.TEXT_PRIMARY, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(act, 10);
        box.addView(titleView, tlp);

        if (desc != null && desc.length() > 0) {
            TextView descView = Ui.text(act, desc, 11, Ui.TEXT_SECONDARY, false);
            descView.setLineSpacing(Ui.dp(act, 1), 1f);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = Ui.dp(act, 5);
            box.addView(descView, dlp);
        }
        if (extra != null) {
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.topMargin = Ui.dp(act, 4);
            box.addView(extra, elp);
        }

        LinearLayout actionRow = new LinearLayout(act);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(act, 6);
        box.addView(actionRow, alp);

        final AlertDialog[] holder = new AlertDialog[1];
        if (labels != null) {
            for (int i = 0; i < labels.length; i++) {
                TextView b = actionButton(act, labels[i]);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) {
                    blp.leftMargin = Ui.dp(act, 2);
                }
                actionRow.addView(b, blp);
                final Runnable run = actions != null && i < actions.length ? actions[i] : null;
                b.setOnClickListener(v -> {
                    if (holder[0] != null) {
                        holder[0].dismiss();
                    }
                    if (run != null) {
                        run.run();
                    }
                });
            }
        }

        AlertDialog d = new AlertDialog.Builder(act).setView(box).create();
        holder[0] = d;
        // 宿主是「正在运行 / 耗电审计」这类面板页时，把面板卡片一起隐掉：
        // 弹窗期间屏上只留这一张卡，关掉后卡片原样回来（用户 2026-12-11 口径）
        final View hostCard = act instanceof JinPanelActivity
                ? ((JinPanelActivity) act).panelCardView() : null;
        // 详情卡还开着（从应用详情里点 x / + / −）：它暂时隐掉，关掉这张确认卡后原样回来，
        // 屏上始终只有一张卡，回来时也还是应用详情那一页
        final Dialog behind = detail != null && detail.isShowing() ? detail : null;
        if (hostCard != null) {
            hostCard.setAlpha(0f);
        }
        if (behind != null) {
            hideDialog(behind, true);
        }
        if (hostCard != null || behind != null) {
            d.setOnDismissListener(x -> {
                if (hostCard != null) {
                    hostCard.setAlpha(1f);
                }
                if (behind != null) {
                    hideDialog(behind, false);
                }
            });
        }
        d.show();
        Ui.roundAlertDialog(d);
        // 与提取安装包弹窗同宽：整屏宽会顶到边，收到八成宽
        Window w = d.getWindow();
        if (w != null) {
            int sw = act.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.round(sw * 0.8f), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        Ui.dimDialogSafe(d);
        return d;
    }

    /** 临时隐掉 / 恢复一张已弹出的卡：整窗透明度归零，布局与滚动位置都不动。 */
    private static void hideDialog(Dialog d, boolean hidden) {
        if (d == null || d.getWindow() == null) {
            return;
        }
        d.getWindow().getDecorView().setAlpha(hidden ? 0f : 1f);
    }

    /** 应用头部：图标 + 名称 + 包名，与提取安装包弹窗同一套观感。 */
    private static void addAppHead(Activity act, LinearLayout box, String pkg, String label) {
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(act);
        android.graphics.drawable.Drawable appIcon = null;
        if (!TextUtils.isEmpty(pkg)) {
            try {
                // 分身实例键形如 pkg@999：取图标要用纯包名，否则 getApplicationIcon 抛异常，
                // 双开应用创建快捷方式的确认卡会没有 Logo。
                String iconPkg = pkg;
                int at = iconPkg.lastIndexOf('@');
                if (at > 0) {
                    iconPkg = iconPkg.substring(0, at);
                }
                appIcon = act.getPackageManager().getApplicationIcon(iconPkg);
            } catch (Throwable ignored) {
                // 分身 / 已卸载取不到图标，留空位
            }
        }
        if (appIcon != null) {
            icon.setImageDrawable(appIcon);
        } else {
            icon.setBackgroundResource(com.jin.freeze.R.drawable.bg_menu_item);
        }
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(act, 40), Ui.dp(act, 40)));

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = Ui.dp(act, 10);
        String name = TextUtils.isEmpty(label) ? (pkg == null ? "" : pkg) : label;
        TextView nameView = Ui.text(act, name, 14, Ui.TEXT_PRIMARY, true);
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(nameView);
        TextView sub = Ui.text(act, pkg == null ? "" : pkg, 11, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(sub);
        head.addView(texts, tl);
        box.addView(head);
    }

    /** 12sp 蓝色文字按钮，点击区给足内边距。 */
    private static TextView actionButton(Activity act, String label) {
        TextView t = Ui.text(act, label, 12, Ui.BLUE, true);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(act, 10), Ui.dp(act, 6), Ui.dp(act, 10), Ui.dp(act, 6));
        t.setBackgroundResource(com.jin.freeze.R.drawable.bg_menu_item);
        return t;
    }
}
