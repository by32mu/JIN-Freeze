package com.jin.freeze.ui;

import android.app.AlertDialog;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.JinApp;
import com.jin.freeze.R;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.UninstallManager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * 设置 → 特殊功能 → 卸载恢复。
 *
 * <p>只列出通过「临时卸载」为当前用户移除、且 APK 仍保留在系统分区的系统预装应用；
 * 恢复使用 {@code cmd package install-existing --user 0}，不会重新下载。
 * 永久卸载的用户应用不在本页出现。
 */
public class UninstallRestoreActivity extends JinPanelActivity {

    private static final ExecutorService IO = JinApp.IO;

    private TextView status;
    private TextView noteView;
    private LinearLayout rowsBox;
    private boolean shellOk;
    private boolean busy;
    private PanelSearchBar searchBar;
    private List<UninstallManager.RestorableApp> loadedApps = new ArrayList<>();
    private String query = "";
    private LinearLayout pickStrip;
    private TextView multiBtn;
    private TextView batchBtn;
    private TextView selectTip;
    private TextView actionHint;
    private boolean selectMode;
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();

    @Override
    public void onBackPressed() {
        if (selectMode) {
            exitSelectMode();
            return;
        }
        if (searchBar != null && searchBar.onBack()) {
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("临时卸载恢复");
        alignPanelTitleToContent();
        TextView titleView = findViewById(R.id.panel_title);
        if (titleView != null) {
            titleView.setPadding(Ui.dp(this, 23), titleView.getPaddingTop(),
                    titleView.getPaddingRight(), titleView.getPaddingBottom());
        }
        hidePanelClose();
        searchBar = PanelSearchBar.install(this, "搜索应用…", q -> {
            query = q == null ? "" : q.toLowerCase(java.util.Locale.US);
            render(shellOk, loadedApps);
        });
        if (searchBar != null) {
            searchBar.shiftLeft(10);
        }
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        selectTip = Ui.text(this, "点击应用多选", 11, Ui.TEXT_SECONDARY, false);
        selectTip.setVisibility(View.GONE);
        tools.addView(selectTip, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        batchBtn = Ui.text(this, "恢复已选", 12, Ui.color(this, R.color.blue), true);
        batchBtn.setBackgroundResource(R.drawable.bg_menu_item);
        batchBtn.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        batchBtn.setVisibility(View.GONE);
        batchBtn.setOnClickListener(v -> confirmBatchRestore());
        tools.addView(batchBtn);
        multiBtn = Ui.text(this, "多选", 12, Ui.color(this, R.color.blue), true);
        multiBtn.setBackgroundResource(R.drawable.bg_menu_item);
        multiBtn.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        multiBtn.setOnClickListener(v -> {
            if (busy) {
                return;
            }
            if (selectMode) {
                exitSelectMode();
            } else {
                selectMode = true;
                render(shellOk, loadedApps);
            }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = Ui.dp(this, 4);
        tools.addView(multiBtn, mlp);
        LinearLayout.LayoutParams toolsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toolsLp.topMargin = Ui.dp(this, 4);
        body.addView(tools, toolsLp);

        pickStrip = new LinearLayout(this);
        pickStrip.setOrientation(LinearLayout.VERTICAL);
        pickStrip.setVisibility(View.GONE);
        body.addView(pickStrip);

        actionHint = addNote(body, "点击应用可多选，长按可操作；");
        actionHint.setPadding(Ui.dp(this, 9), 0, 0, 0);
        status = makeNote("正在读取系统应用列表…");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 8);
        body.addView(status, slp);

        rowsBox = new LinearLayout(this);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(rowsBox);

        IO.execute(this::load);
    }

    private TextView makeNote(String text) {
        TextView t = Ui.text(this, text, 11, Ui.TEXT_SECONDARY, false);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        t.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    private TextView addNote(LinearLayout body, String text) {
        TextView t = makeNote(text);
        body.addView(t);
        return t;
    }

    private void load() {
        PrivShell.Result probe = PrivShell.exec("id", 6);
        final boolean ok = probe != null && probe.code == 0 && probe.out != null
                && probe.out.contains("uid=");
        final List<UninstallManager.RestorableApp> apps = ok
                ? UninstallManager.listRestorable(this) : new ArrayList<>();
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            shellOk = ok;
            status.setVisibility(View.GONE);
            render(ok, apps);
        });
    }

    private void render(boolean ok, List<UninstallManager.RestorableApp> apps) {
        rowsBox.removeAllViews();
        loadedApps = apps == null ? new ArrayList<>() : apps;
        if (!ok || loadedApps.isEmpty()) {
            selectMode = false;
            selected.clear();
        } else {
            LinkedHashSet<String> keep = new LinkedHashSet<>();
            for (UninstallManager.RestorableApp app : loadedApps) {
                if (selected.contains(app.pkg)) {
                    keep.add(app.pkg);
                }
            }
            selected.clear();
            selected.addAll(keep);
        }
        updateSelectControls();
        refreshPickStrip();
        boolean showNotes = ok && !loadedApps.isEmpty();
        if (noteView != null) {
            noteView.setVisibility(showNotes ? View.VISIBLE : View.GONE);
        }
        if (actionHint != null) {
            actionHint.setVisibility(showNotes ? View.VISIBLE : View.GONE);
        }
        if (!ok) {
            TextView tip = Ui.text(this,
                    "当前没有可用的 Root 或 Shizuku 通道，暂时无法恢复应用。Dhizuku 不支持此功能。",
                    12, Ui.TEXT_PRIMARY, false);
            tip.setLineSpacing(Ui.dp(this, 3), 1f);
            tip.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            rowsBox.addView(tip);
            return;
        }
        if (loadedApps.isEmpty()) {
            LinearLayout emptyBox = new LinearLayout(this);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
            emptyBox.setPadding(0, 0, 0, 0);
            View container = findViewById(R.id.panel_body_container);
            int avail = container == null ? 0 : container.getHeight() - Ui.dp(this, 26);
            emptyBox.setMinimumHeight(Math.max(Ui.dp(this, 180), avail));

            ImageView emptyIcon = new ImageView(this);
            emptyIcon.setImageResource(R.drawable.ic_uninstall_empty_box);
            emptyIcon.setColorFilter(Ui.color(this, R.color.text_secondary));
            emptyBox.addView(emptyIcon, new LinearLayout.LayoutParams(
                    Ui.dp(this, 56), Ui.dp(this, 56)));

            TextView empty = Ui.text(this, "卸载为空", 15, Ui.TEXT_PRIMARY, true);
            empty.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.topMargin = Ui.dp(this, 10);
            emptyBox.addView(empty, elp);
            rowsBox.addView(emptyBox);
            return;
        }
        int shown = 0;
        for (UninstallManager.RestorableApp app : loadedApps) {
            if (!query.isEmpty()) {
                if (!com.jin.freeze.core.SearchMatch.matchesApp(app.label, app.pkg, 0, query)) {
                    continue;
                }
            }
            View rowView = appRow(app);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(this, 6);
            rlp.bottomMargin = Ui.dp(this, 6);
            rlp.leftMargin = Ui.dp(this, 4);
            rlp.rightMargin = Ui.dp(this, 4);
            rowsBox.addView(rowView, rlp);
            shown++;
        }
        if (shown == 0) {
            TextView none = Ui.text(this, "没有匹配的应用", 12, Ui.TEXT_SECONDARY, false);
            none.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 4));
            rowsBox.addView(none);
        }
    }

    private View appRow(UninstallManager.RestorableApp app) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        boolean sel = selectMode && selected.contains(app.pkg);
        row.setBackground(PillStyle.glassBg(this, sel, Ui.dp(this, 16)));
        row.setOnClickListener(v -> {
            if (busy) {
                return;
            }
            if (!selectMode) {
                selectMode = true;
            }
            if (!selected.remove(app.pkg)) {
                selected.add(app.pkg);
            }
            if (selected.isEmpty()) {
                selectMode = false;
            }
            render(shellOk, loadedApps);
        });
        row.setOnLongClickListener(v -> {
            if (busy) {
                return true;
            }
            if (selected.isEmpty()) {
                JinToast.show(this, "请先点击选择应用");
                return true;
            }
            showBatchRestorePrompt();
            return true;
        });

        ImageView iv = new ImageView(this);
        if (app.icon != null) {
            iv.setImageDrawable(app.icon);
        } else {
            iv.setImageResource(R.drawable.ic_list_remove);
        }
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        ilp.rightMargin = Ui.dp(this, 10);
        row.addView(iv, ilp);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(mid, mlp);

        mid.addView(Ui.text(this, app.label, 14, Ui.TEXT_PRIMARY, false));
        TextView pkg = Ui.text(this, app.pkg, 10, Ui.TEXT_SECONDARY, false);
        pkg.setSingleLine(true);
        pkg.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(this, 2);
        mid.addView(pkg, plp);

        TextView restore = Ui.text(this, "恢复", 12, Ui.color(this, R.color.blue), true);
        restore.setBackgroundResource(R.drawable.bg_menu_item);
        restore.setPadding(Ui.dp(this, 13), Ui.dp(this, 7), Ui.dp(this, 13), Ui.dp(this, 7));
        restore.setClickable(true);
        restore.setOnClickListener(v -> confirmRestore(app));
        if (selectMode) {
            restore.setVisibility(View.GONE);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Ui.dp(this, 8);
        row.addView(restore, blp);
        return row;
    }

    private void exitSelectMode() {
        if (busy) {
            return;
        }
        selectMode = false;
        selected.clear();
        render(shellOk, loadedApps);
    }

    private void updateSelectControls() {
        boolean hasApps = shellOk && !loadedApps.isEmpty();
        if (multiBtn != null) {
            multiBtn.setVisibility(View.GONE);
        }
        if (selectTip != null) {
            selectTip.setVisibility(View.GONE);
        }
        if (batchBtn != null) {
            batchBtn.setVisibility(View.GONE);
        }
    }

    /** 多选后长按：按批量卸载同款卡片弹窗，提示是否恢复选中的 X 个应用。 */
    private void showBatchRestorePrompt() {
        final List<UninstallManager.RestorableApp> targets = new ArrayList<>();
        final List<Drawable> icons = new ArrayList<>();
        for (UninstallManager.RestorableApp app : loadedApps) {
            if (selected.contains(app.pkg)) {
                targets.add(app);
                icons.add(app.icon);
            }
        }
        if (targets.isEmpty()) {
            return;
        }
        final View pageCard = panelCardView();
        if (pageCard != null) {
            pageCard.setVisibility(View.INVISIBLE);
        }
        Runnable showPage = () -> {
            if (pageCard != null && !isFinishing() && !isDestroyed()) {
                pageCard.setVisibility(View.VISIBLE);
            }
        };
        UninstallDialog.confirmBatch(this, icons, "提示",
                "已选 " + targets.size() + " 个应用",
                "是否恢复选中的 " + targets.size() + " 个应用？",
                null, "恢复",
                () -> {
                    showPage.run();
                    doBatchRestore(targets);
                },
                showPage);
    }

    /** 选择应用页同款已选图标条：30dp 图标 + 6dp 间距，放不下自动折行。 */
    private void refreshPickStrip() {
        if (pickStrip == null) {
            return;
        }
        pickStrip.removeAllViews();
        if (!selectMode) {
            pickStrip.setVisibility(View.GONE);
            return;
        }
        List<UninstallManager.RestorableApp> picked = new ArrayList<>();
        for (UninstallManager.RestorableApp app : loadedApps) {
            if (selected.contains(app.pkg)) {
                picked.add(app);
            }
        }
        if (picked.isEmpty()) {
            pickStrip.setVisibility(View.GONE);
            return;
        }
        int padStart = Ui.dp(this, 9);
        int padEnd = Ui.dp(this, 4);
        int sz = Ui.dp(this, 30);
        int gap = Ui.dp(this, 6);
        int cardW = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42);
        int hostW = cardW - Ui.dp(this, 28);
        int avail = Math.max(1, hostW - padStart - padEnd);
        int perRow = Math.max(1, (avail + gap) / (sz + gap));
        int fullGap = perRow > 1 ? Math.max(gap, (avail - perRow * sz) / (perRow - 1)) : gap;
        for (int i = 0; i < picked.size(); i += perRow) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(padStart, 0, padEnd, 0);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = Ui.dp(this, 6);
            row.setLayoutParams(rlp);
            int end = Math.min(i + perRow, picked.size());
            boolean full = end - i == perRow;
            for (int k = i; k < end; k++) {
                UninstallManager.RestorableApp app = picked.get(k);
                if (k > i && full) {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                }
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(app.icon != null ? app.icon
                        : androidx.core.content.ContextCompat.getDrawable(this,
                        android.R.drawable.sym_def_app_icon));
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setContentDescription(app.label);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
                if (!full && k < end - 1) {
                    lp.rightMargin = fullGap;
                }
                row.addView(iv, lp);
            }
            pickStrip.addView(row);
        }
        pickStrip.setVisibility(View.VISIBLE);
    }

    private void confirmBatchRestore() {
        if (busy) {
            return;
        }
        final List<UninstallManager.RestorableApp> targets = new ArrayList<>();
        final List<Drawable> icons = new ArrayList<>();
        for (UninstallManager.RestorableApp app : loadedApps) {
            if (selected.contains(app.pkg)) {
                targets.add(app);
                icons.add(app.icon);
            }
        }
        if (targets.isEmpty()) {
            return;
        }
        final View pageCard = panelCardView();
        if (pageCard != null) {
            pageCard.setVisibility(View.INVISIBLE);
        }
        Runnable showPage = () -> {
            if (pageCard != null && !isFinishing() && !isDestroyed()) {
                pageCard.setVisibility(View.VISIBLE);
            }
        };
        UninstallDialog.confirmBatch(this, icons, "恢复应用",
                "已选 " + targets.size() + " 个应用",
                "无需下载，直接恢复APK与数据；",
                null, "恢复",
                () -> {
                    showPage.run();
                    doBatchRestore(targets);
                },
                showPage);
    }

    private void doBatchRestore(final List<UninstallManager.RestorableApp> targets) {
        if (busy) {
            return;
        }
        busy = true;
        status.setVisibility(View.VISIBLE);
        status.setText("正在恢复 " + targets.size() + " 个应用…");
        IO.execute(() -> {
            int okCount = 0;
            final List<String> fails = new ArrayList<>();
            for (UninstallManager.RestorableApp app : targets) {
                UninstallManager.Result r = UninstallManager.restoreForCurrentUser(this, app.pkg);
                if (r != null && r.ok) {
                    okCount++;
                } else {
                    fails.add(app.label + "：" + (r == null ? "未知错误" : r.message));
                }
            }
            final List<UninstallManager.RestorableApp> apps = shellOk
                    ? UninstallManager.listRestorable(this) : new ArrayList<>();
            final int success = okCount;
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                status.setVisibility(View.GONE);
                selectMode = false;
                selected.clear();
                render(shellOk, apps);
                if (fails.isEmpty()) {
                    JinToast.show(this, "已恢复 " + success + " 个应用");
                } else {
                    UninstallDialog.message(this, null, "批量恢复",
                            "部分应用恢复失败",
                            "成功 " + success + " 个，失败 " + fails.size() + " 个：\n"
                                    + TextUtils.join("\n", fails), null);
                }
            });
        });
    }

    private void confirmRestore(UninstallManager.RestorableApp app) {
        if (busy) {
            return;
        }
        // 确认弹窗出现时只保留弹窗本身：先隐藏临时卸载恢复卡片，
        // 取消或点恢复后，再把恢复页面拉回来（恢复时页面上显示“正在恢复”并刷新）。
        final View pageCard = panelCardView();
        if (pageCard != null) {
            pageCard.setVisibility(View.INVISIBLE);
        }
        Runnable showPage = () -> {
            if (pageCard != null && !isFinishing() && !isDestroyed()) {
                pageCard.setVisibility(View.VISIBLE);
            }
        };
        UninstallDialog.confirm(this, app.pkg, app.label, "恢复应用",
                "无需下载，直接恢复APK与数据；",
                null, "恢复",
                () -> {
                    showPage.run();
                    doRestore(app);
                },
                showPage);
    }

    private void doRestore(final UninstallManager.RestorableApp app) {
        if (busy) {
            return;
        }
        busy = true;
        status.setVisibility(View.VISIBLE);
        status.setText("正在恢复「" + app.label + "」…");
        IO.execute(() -> {
            final UninstallManager.Result r = UninstallManager.restoreForCurrentUser(this, app.pkg);
            final List<UninstallManager.RestorableApp> apps = shellOk
                    ? UninstallManager.listRestorable(this) : new ArrayList<>();
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                status.setVisibility(View.GONE);
                if (r.ok) {
                    JinToast.show(this, "已恢复「" + app.label + "」");
                    render(shellOk, apps);
                } else {
                    render(shellOk, apps);
                    UninstallDialog.message(this, app.pkg, app.label, "恢复失败", r.message, null);
                }
            });
        });
    }
}
