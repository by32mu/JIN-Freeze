package com.jin.freeze.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import java.io.File;

/**
 * 提取安装包成功后的收尾弹窗：<b>分享</b>走系统分享面板，<b>路径</b>走目录关联点击路径那一套。
 *
 * <p>以前只弹一个 toast，用户还得自己去文件管理器翻 Download/凚；这里给两个直接可用的动作，
 * 行为与「目录关联」页里的路径行完全同源（{@link DirOpen#open}），避免两处漂移。
 *
 * <p>版式是自绘的小卡片：系统 AlertDialog 的标题/正文/按钮字号（20sp/18sp）在这套面板里
 * 明显偏大，一屏一个路径显得笨重，所以标题 13sp、路径 11sp、动作 12sp，宽度也只占八成。
 */
final class ApkExportDone {

    private ApkExportDone() {
    }

    static void show(final Activity act, final String path, final String name) {
        if (act == null || act.isFinishing() || TextUtils.isEmpty(path)) {
            return;
        }
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(act, 18);
        box.setPadding(pad, Ui.dp(act, 16), pad, Ui.dp(act, 8));
        // roundAlertDialog 会把窗口底清成全透明（液态皮肤才铺色光），自绘内容得自带底板，
        // 否则弹窗只剩几个字浮在图标上
        // page_bg 底会跟列表底一个色、看着像没底板，这里用卡片白（夜间随主题变）
        box.setBackgroundResource(com.jin.freeze.R.drawable.bg_card);

        TextView title = Ui.text(act, "已提取「" + (TextUtils.isEmpty(name) ? "安装包" : name) + "」",
                13, Ui.TEXT_PRIMARY, true);
        box.addView(title);

        TextView file = Ui.text(act, path, 11, Ui.TEXT_SECONDARY, false);
        file.setTextIsSelectable(true);
        file.setLineSpacing(Ui.dp(act, 1), 1f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(act, 5);
        box.addView(file, flp);

        // 动作行：右对齐的两个文字按钮，和面板里其它菜单的字号一致
        LinearLayout actions = new LinearLayout(act);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(act, 6);
        box.addView(actions, alp);

        final AlertDialog[] holder = new AlertDialog[1];
        TextView dir = action(act, "路径");
        dir.setOnClickListener(v -> {
            if (holder[0] != null) {
                holder[0].dismiss();
            }
            DirOpen.open(act, path);
        });
        TextView share = action(act, "分享");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(act, 2);
        share.setOnClickListener(v -> {
            if (holder[0] != null) {
                holder[0].dismiss();
            }
            share(act, path);
        });
        actions.addView(dir);
        actions.addView(share, slp);

        AlertDialog d = new AlertDialog.Builder(act)
                .setView(box)
                .create();
        holder[0] = d;
        d.show();
        Ui.roundAlertDialog(d);
        // 默认窗口是整屏宽，路径一行就顶到边；收成八成宽，字少、留白也够
        android.view.Window w = d.getWindow();
        if (w != null) {
            int sw = act.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.round(sw * 0.8f), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /** 12sp 蓝色文字按钮，点击区给足 8dp 内边距。 */
    private static TextView action(Activity act, String label) {
        TextView t = Ui.text(act, label, 12, Ui.BLUE, true);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(act, 10), Ui.dp(act, 6), Ui.dp(act, 10), Ui.dp(act, 6));
        t.setBackgroundResource(com.jin.freeze.R.drawable.bg_menu_item);
        return t;
    }

    /** 系统分享：FileProvider 把 file:// 换成 content:// 并临时授权读取。 */
    private static void share(Activity act, String path) {
        try {
            File f = new File(path);
            if (!f.exists()) {
                JinToast.show(act, "安装包已被移走，分享不了");
                return;
            }
            Uri uri = FileProvider.getUriForFile(
                    act, act.getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/vnd.android.package-archive");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.startActivity(Intent.createChooser(i, "分享安装包"));
        } catch (Throwable t) {
            JinToast.show(act, "分享失败：" + t.getMessage());
        }
    }
}
