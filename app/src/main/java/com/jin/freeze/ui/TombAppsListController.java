package com.jin.freeze.ui;

import android.app.AlertDialog;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.core.lsp.tomb.TombApps;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 即停 Lite 运行列表弹窗：只读展示当前仍被即停住的应用与方式。 */
final class TombAppsListController {
    private final FreezeListActivity __jinHost;

    TombAppsListController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void showTombAppsDialog() {
        List<TombApps.Entry> list = TombApps.last();
        LinearLayout col = __jinHost.createVerticalBox();
        int side = Ui.dp(__jinHost, 16);
        col.setPadding(side, Ui.dp(__jinHost, 6), side, Ui.dp(__jinHost, 2));

        LinearLayout header = __jinHost.createHorizontalBox();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(__jinHost, "即停(LSPosed)运行列表", 15, Ui.TEXT_PRIMARY, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(header);

        final LinearLayout listBox = __jinHost.createVerticalBox();
        final String[] query = {""};
        DialogSearchBar searchBar = DialogSearchBar.attach(__jinHost, header, null, q -> {
            query[0] = q == null ? "" : q;
            renderTombAppsList(listBox, list, query[0]);
        });

        android.widget.ScrollView sv = new android.widget.ScrollView(__jinHost);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(listBox, new android.widget.ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sv);

        AlertDialog dialog = new AlertDialog.Builder(__jinHost)
                .setView(col)
                .setNeutralButton("添加不执行即停应用", (d, w) -> __jinHost.tombSetPickController.showTombExemptDialog())
                .setNegativeButton("关闭", null)
                .create();
        renderTombAppsList(listBox, list, "");
        dialog.show();
        searchBar.bindDialog(dialog);
        Ui.roundAlertDialog(dialog);
        __jinHost.applySettingsAlignment(dialog);
    }

    private void renderTombAppsList(LinearLayout listBox, List<TombApps.Entry> all, String query) {
        listBox.removeAllViews();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        List<TombApps.Entry> shown = new ArrayList<>();
        if (q.isEmpty()) {
            shown.addAll(all);
        } else {
            for (TombApps.Entry entry : all) {
                String label = __jinHost.labelFor(entry.pkg);
                String pkg = entry.pkg == null ? "" : entry.pkg;
                if (com.jin.freeze.core.SearchMatch.matchesApp(label, pkg, 0, q)) {
                    shown.add(entry);
                }
            }
        }
        if (shown.isEmpty()) {
            String msg = all.isEmpty() ? "暂无正在即停的应用" : "未找到匹配的应用";
            TextView empty = Ui.text(__jinHost, msg, 12, Ui.TEXT_SECONDARY, false);
            empty.setPadding(0, Ui.dp(__jinHost, 8), 0, Ui.dp(__jinHost, 8));
            listBox.addView(empty);
            return;
        }
        for (TombApps.Entry entry : shown) {
            LinearLayout row = __jinHost.createHorizontalBox();
            row.setGravity(Gravity.CENTER_VERTICAL);
            autoOpt703_0(entry, row);
            row.addView(Ui.text(__jinHost, entry.mode, 11, Ui.TEXT_SECONDARY, false));
            listBox.addView(row);
        }
    }

    void autoOpt703_0(final TombApps.Entry entry, final LinearLayout row) {
                row.setPadding(0, Ui.dp(__jinHost, 4), 0, Ui.dp(__jinHost, 4));
                ImageView icon = new ImageView(__jinHost);
                Drawable d = __jinHost.quickPanelIconFor(entry.pkg);
                icon.setImageDrawable(Ui.iconOrFallback(__jinHost, d));
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        Ui.dp(__jinHost, 24), Ui.dp(__jinHost, 24));
                ilp.rightMargin = Ui.dp(__jinHost, 10);
                row.addView(icon, ilp);
                TextView name = Ui.text(__jinHost, __jinHost.labelFor(entry.pkg), 13, Ui.TEXT_PRIMARY, false);
        name.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(name, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }
}
