package com.jin.freeze.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;

/**
 * 卸载 / 卸载恢复确认弹窗。
 *
 * <p>版式与「安装包已提取」收尾弹窗（{@link ApkExportDone}）保持一致：
 * 自绘小卡片、应用图标 + 名称 + 包名头部、13sp 粗体小标题、11sp 说明文字、
 * 右下角 12sp 蓝色文字按钮，窗口宽度收成屏幕八成。
 */
final class UninstallDialog {

    private UninstallDialog() {
    }

    /**
     * 二次确认弹窗。取消 / 返回时执行 onCancel；点主按钮执行 onPositive。
     * body 为空时只显示 warn（如有）。
     */
    static void confirm(final Activity act, String pkg, String label, String title,
                        CharSequence body, CharSequence warn, String positiveLabel,
                        final Runnable onPositive, final Runnable onCancel) {
        if (act == null || act.isFinishing()) {
            if (onCancel != null) {
                onCancel.run();
            }
            return;
        }
        LinearLayout box = buildBox(act, pkg, label, title, body, warn);
        showConfirm(act, box, positiveLabel, onPositive, onCancel);
    }

    /** 多选批量卸载确认弹窗：顶部展示已选应用图标，标题下方小字显示已选数量。 */
    static void confirmBatch(final Activity act, java.util.List<Drawable> icons, String title,
                             CharSequence hint, CharSequence body, CharSequence warn,
                             String positiveLabel, final Runnable onPositive,
                             final Runnable onCancel) {
        if (act == null || act.isFinishing()) {
            if (onCancel != null) {
                onCancel.run();
            }
            return;
        }
        LinearLayout box = buildBatchBox(act, icons, title, hint, body, warn);
        showConfirm(act, box, positiveLabel, onPositive, onCancel);
    }

    /** 混合批量卸载：永久应用与临时应用分两行展示图标。 */
    static void confirmBatchGrouped(final Activity act,
                                    java.util.List<Drawable> permanentIcons,
                                    java.util.List<Drawable> tempIcons,
                                    String title, CharSequence hint,
                                    CharSequence body, CharSequence warn,
                                    String positiveLabel, final Runnable onPositive,
                                    final Runnable onCancel) {
        if (act == null || act.isFinishing()) {
            if (onCancel != null) {
                onCancel.run();
            }
            return;
        }
        LinearLayout box = buildBatchGroupedBox(act, permanentIcons, tempIcons,
                title, hint, body, warn);
        showConfirm(act, box, positiveLabel, onPositive, onCancel);
    }

    private static void showConfirm(final Activity act, LinearLayout box, String positiveLabel,
                                    final Runnable onPositive, final Runnable onCancel) {
        LinearLayout actions = new LinearLayout(act);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(act, 6);
        box.addView(actions, alp);

        final AlertDialog[] holder = new AlertDialog[1];
        TextView cancel = action(act, "取消");
        cancel.setOnClickListener(v -> {
            if (holder[0] != null) {
                holder[0].dismiss();
            }
            if (onCancel != null) {
                onCancel.run();
            }
        });
        TextView ok = action(act, positiveLabel);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.leftMargin = Ui.dp(act, 2);
        ok.setOnClickListener(v -> {
            if (holder[0] != null) {
                holder[0].dismiss();
            }
            if (onPositive != null) {
                onPositive.run();
            }
        });
        actions.addView(cancel);
        actions.addView(ok, olp);

        final AlertDialog d = new AlertDialog.Builder(act).setView(box).create();
        holder[0] = d;
        d.setOnCancelListener(x -> {
            if (onCancel != null) {
                onCancel.run();
            }
        });
        showSized(act, d);
    }

    /** 单按钮提示弹窗（失败摘要等），同样使用自绘小卡片版式。 */
    static void message(Activity act, String pkg, String label, String title,
                        CharSequence body, final Runnable onDismiss) {
        if (act == null || act.isFinishing()) {
            return;
        }
        LinearLayout box = buildBox(act, pkg, label, title, body, null);
        LinearLayout actions = new LinearLayout(act);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(act, 6);
        box.addView(actions, alp);

        final AlertDialog[] holder = new AlertDialog[1];
        TextView ok = action(act, "知道了");
        ok.setOnClickListener(v -> {
            if (holder[0] != null) {
                holder[0].dismiss();
            }
            if (onDismiss != null) {
                onDismiss.run();
            }
        });
        actions.addView(ok);

        final AlertDialog d = new AlertDialog.Builder(act).setView(box).create();
        holder[0] = d;
        d.setOnCancelListener(x -> {
            if (onDismiss != null) {
                onDismiss.run();
            }
        });
        showSized(act, d);
    }

    private static LinearLayout buildBox(Activity act, String pkg, String label, String title,
                                         CharSequence body, CharSequence warn) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(act, 18);
        box.setPadding(pad, Ui.dp(act, 12), pad, Ui.dp(act, 8));
        addAppHead(act, box, pkg, label);

        TextView tvTitle = Ui.text(act, title == null ? "" : title, 13, Ui.TEXT_PRIMARY, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(act, 10);
        box.addView(tvTitle, tlp);

        if (body != null && body.length() > 0) {
            TextView tvBody = Ui.text(act, body, 11, Ui.TEXT_SECONDARY, false);
            tvBody.setLineSpacing(Ui.dp(act, 1), 1f);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(act, 5);
            box.addView(tvBody, blp);
        }
        if (warn != null && warn.length() > 0) {
            TextView tvWarn = Ui.text(act, warn, 11, 0xFFD32F2F, false);
            tvWarn.setLineSpacing(Ui.dp(act, 1), 1f);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.topMargin = Ui.dp(act, 4);
            box.addView(tvWarn, wlp);
        }
        return box;
    }

    private static LinearLayout buildBatchBox(Activity act, java.util.List<Drawable> icons,
                                              String title, CharSequence hint,
                                              CharSequence body, CharSequence warn) {
        LinearLayout box = buildBatchRoot(act);
        addIconRow(act, box, icons, null);
        addBatchTexts(act, box, title, hint, body, warn);
        return box;
    }

    private static LinearLayout buildBatchGroupedBox(Activity act,
                                                     java.util.List<Drawable> permanentIcons,
                                                     java.util.List<Drawable> tempIcons,
                                                     String title, CharSequence hint,
                                                     CharSequence body, CharSequence warn) {
        LinearLayout box = buildBatchRoot(act);
        addBatchHead(act, box, title, hint);
        addIconRow(act, box, permanentIcons, "永久");
        addIconRow(act, box, tempIcons, "临时");
        addBatchBody(act, box, body, warn);
        return box;
    }

    /** 批量卸载顶部：标题在最上，已选数量紧随其后。 */
    private static void addBatchHead(Activity act, LinearLayout box, String title, CharSequence hint) {
        TextView tvTitle = Ui.text(act, title == null ? "" : title, 13, Ui.TEXT_PRIMARY, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        box.addView(tvTitle, tlp);
        if (hint != null && hint.length() > 0) {
            TextView tvHint = Ui.text(act, hint, 11, Ui.TEXT_SECONDARY, false);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = Ui.dp(act, 2);
            box.addView(tvHint, hlp);
        }
    }

    /** 批量卸载底部：灰色说明在上，红色警示在最下面。 */
    private static void addBatchBody(Activity act, LinearLayout box,
                                     CharSequence body, CharSequence warn) {
        if (body != null && body.length() > 0) {
            TextView tvBody = Ui.text(act, body, 11, Ui.TEXT_SECONDARY, false);
            tvBody.setLineSpacing(Ui.dp(act, 1), 1f);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(act, 8);
            box.addView(tvBody, blp);
        }
        if (warn != null && warn.length() > 0) {
            TextView tvWarn = Ui.text(act, warn, 11, 0xFFD32F2F, false);
            tvWarn.setLineSpacing(Ui.dp(act, 1), 1f);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.topMargin = Ui.dp(act, 5);
            box.addView(tvWarn, wlp);
        }
    }

    private static LinearLayout buildBatchRoot(Activity act) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(act, 18);
        box.setPadding(pad, Ui.dp(act, 12), pad, Ui.dp(act, 8));
        return box;
    }

    private static void addIconRow(Activity act, LinearLayout box,
                                   java.util.List<Drawable> icons, String label) {
        if (icons == null || icons.isEmpty()) {
            return;
        }
        LinearLayout line = new LinearLayout(act);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        if (label != null && !label.isEmpty()) {
            TextView tvLabel = Ui.text(act, label, 11, Ui.TEXT_SECONDARY, false);
            tvLabel.setGravity(Gravity.CENTER_VERTICAL);
            tvLabel.setMinWidth(Ui.dp(act, 34));
            line.addView(tvLabel, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        HorizontalScrollView hs = new HorizontalScrollView(act);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int size = Ui.dp(act, 32);
        int gap = Ui.dp(act, 6);
        for (int i = 0; i < icons.size(); i++) {
            ImageView iv = new ImageView(act);
            Drawable d = icons.get(i);
            if (d == null) {
                d = act.getDrawable(android.R.drawable.sym_def_app_icon);
            }
            iv.setImageDrawable(d);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            if (i > 0) {
                lp.leftMargin = gap;
            }
            row.addView(iv, lp);
        }
        hs.addView(row, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        line.addView(hs, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (box.getChildCount() > 0) {
            lineLp.topMargin = Ui.dp(act, 6);
        }
        box.addView(line, lineLp);
    }

    private static void addBatchTexts(Activity act, LinearLayout box, String title,
                                      CharSequence hint, CharSequence body, CharSequence warn) {
        TextView tvTitle = Ui.text(act, title == null ? "" : title, 13, Ui.TEXT_PRIMARY, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(act, 10);
        box.addView(tvTitle, tlp);

        if (hint != null && hint.length() > 0) {
            TextView tvHint = Ui.text(act, hint, 11, Ui.TEXT_SECONDARY, false);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = Ui.dp(act, 2);
            box.addView(tvHint, hlp);
        }
        if (body != null && body.length() > 0) {
            TextView tvBody = Ui.text(act, body, 11, Ui.TEXT_SECONDARY, false);
            tvBody.setLineSpacing(Ui.dp(act, 1), 1f);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(act, 5);
            box.addView(tvBody, blp);
        }
        if (warn != null && warn.length() > 0) {
            TextView tvWarn = Ui.text(act, warn, 11, 0xFFD32F2F, false);
            tvWarn.setLineSpacing(Ui.dp(act, 1), 1f);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.topMargin = Ui.dp(act, 4);
            box.addView(tvWarn, wlp);
        }
    }

    private static void showSized(Activity act, AlertDialog d) {
        d.show();
        Ui.roundAlertDialog(d);
        android.view.Window w = d.getWindow();
        if (w != null) {
            int sw = act.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.round(sw * 0.8f), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /** 应用头部：图标 + 名称 + 包名，与 ApkExportDone / JinPanelActivity#addAppHeader 同一套观感。 */
    private static void addAppHead(Activity act, LinearLayout box, String pkg, String name) {
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(act);
        Drawable appIcon = null;
        if (!TextUtils.isEmpty(pkg)) {
            try {
                PackageManager pm = act.getPackageManager();
                ApplicationInfo ai = pm.getApplicationInfo(
                        pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                appIcon = pm.getApplicationIcon(ai);
            } catch (Throwable ignored) {
                // 取不到图标就留空位，名称包名照常显示
            }
        }
        if (appIcon != null) {
            icon.setImageDrawable(appIcon);
        } else {
            icon.setBackgroundResource(R.drawable.bg_menu_item);
        }
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(act, 40), Ui.dp(act, 40)));

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = Ui.dp(act, 10);
        String label = TextUtils.isEmpty(name) ? (pkg == null ? "" : pkg) : name;
        TextView title = Ui.text(act, label, 14, Ui.TEXT_PRIMARY, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);
        TextView sub = Ui.text(act, pkg == null ? "" : pkg, 11, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(sub);
        head.addView(texts, tl);
        box.addView(head);
    }

    /** 12sp 蓝色文字按钮，点击区给足 8dp 内边距（同 ApkExportDone）。 */
    private static TextView action(Activity act, String label) {
        TextView t = Ui.text(act, label, 12, Ui.BLUE, true);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(act, 10), Ui.dp(act, 6), Ui.dp(act, 10), Ui.dp(act, 6));
        t.setBackgroundResource(R.drawable.bg_menu_item);
        return t;
    }
}
