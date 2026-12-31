package com.jin.freeze.ui;

import com.jin.freeze.core.sync.FreezeSync;


import com.jin.freeze.core.lsp.tomb.TombConfig;
import android.app.AlertDialog;
import android.graphics.Color;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.lsp.SwipeFreeze;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 即停 Lite 名单管理页：不执行即停 / 执行即停的系统应用。 */
final class TombManagerController {
    private final FreezeListActivity __jinHost;
    private String managerQuery = "";
    private DialogSearchBar managerSearchBar;

    TombManagerController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void showTombExemptManager() {
        showTombSetManager(false);
    }



    void showTombSystemDialog() {
        showTombSetManager(true);
    }



    AlertDialog showTombExemptDialog(LinearLayout root, boolean systemMode, Runnable[] renderList, AlertDialog[] dlgHolder) {
        Object[] __autoOut_autoOpt715_3 = new Object[1];
        autoOpt715_3(dlgHolder, renderList, root, systemMode, __autoOut_autoOpt715_3);
        AlertDialog dialog = (AlertDialog) __autoOut_autoOpt715_3[0];
        dialog.setOnDismissListener(d -> {
            __jinHost.onSheetClosed("tomb");
            if (__jinHost.tombLiteController.exemptManagerDialog == dialog) {
                __jinHost.tombLiteController.exemptManagerDialog = null;
                __jinHost.tombLiteController.exemptManagerRefresh = null;
                __jinHost.tombLiteController.managerScroll = null;
            }
        });
        renderList[0].run();
        __jinHost.disableDialogWindowAnimation(dialog);
        dialog.show();
        if (managerSearchBar != null) {
            managerSearchBar.bindDialog(dialog);
        }
        if (__jinHost.tombLiteController.exemptFromQuickPanel) {
            Ui.skipAutoHide(dialog);
        }
        Ui.roundAlertDialog(dialog);
        __jinHost.applySettingsAlignment(dialog);
        return dialog;
    }



    void restoreTombCheckedBatch(boolean systemMode, Set<String> checked, Runnable render) {
        if (checked.isEmpty()) {
            __jinHost.toast("先勾选要恢复的应用");
            return;
        }
        int n = checked.size();
        Set<String> cur = __jinHost.tombLiteController.tombSetKeys(systemMode);
        cur.removeAll(checked);
        __jinHost.tombLiteController.setTombSetKeys(systemMode, cur);
        FreezeSync.syncAsync(__jinHost);
        __jinHost.rebindCells();
        __jinHost.tombLiteController.refreshTombSetSummary(systemMode);
        checked.clear();
        __jinHost.toast((systemMode ? "已移出执行即停 " : "已恢复执行即停 ") + n + " 个应用");
        render.run();
    }



    void showTombSetManager(final boolean systemMode) {
        final String managerTitle = systemMode ? "执行即停的系统应用" : "不执行即停的应用";
        final int modeNormal = 0;
        final int modeRemove = 1;
        final int modeMulti = 2;
        final int[] mode = {modeNormal};
        final Set<String> checked = new HashSet<>();
        Object[] __autoOut_autoOpt693_2 = new Object[3];
        autoOpt693_2(checked, mode, modeMulti, __autoOut_autoOpt693_2);
        final Runnable[] renderList = (Runnable[]) __autoOut_autoOpt693_2[0];
        final AlertDialog[] dlgHolder = (AlertDialog[]) __autoOut_autoOpt693_2[1];
        final java.util.function.IntConsumer syncNeutral = (java.util.function.IntConsumer) __autoOut_autoOpt693_2[2];

        LinearLayout root = __jinHost.createVerticalBox();
        final int side = Ui.dp(__jinHost, 16);
        root.setPadding(side, Ui.dp(__jinHost, 6), side, Ui.dp(__jinHost, 2));

        LinearLayout header = __jinHost.createHorizontalBox();
        header.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageButton[] headerBtns = __jinHost.buildManagerHeader(header, managerTitle, "移除");
        final android.widget.ImageButton minusBtn = headerBtns[0];
        final android.widget.ImageButton plusBtn = headerBtns[1];
        final android.widget.ImageButton backBtn = headerBtns[2];
        root.addView(header);
        managerQuery = "";
        managerSearchBar = DialogSearchBar.attach(__jinHost, header, minusBtn, q -> {
            managerQuery = q == null ? "" : q;
            if (renderList[0] != null) {
                renderList[0].run();
            }
        });

        LinearLayout listBox = __jinHost.createVerticalBox();
        FreezeListActivity.MaxHeightScrollView sv = new FreezeListActivity.MaxHeightScrollView(__jinHost,
                (int) (__jinHost.getResources().getDisplayMetrics().heightPixels * 0.58f));
        autoOpt669_2(backBtn, checked, dlgHolder, listBox, minusBtn, mode, modeMulti, modeNormal, modeRemove, plusBtn, renderList, root, sv, syncNeutral, systemMode);
        renderList[0].run();
    }




    void renderTombManagerList(LinearLayout listBox, android.widget.ImageButton plusBtn,
            android.widget.ImageButton minusBtn, android.widget.ImageButton backBtn, boolean systemMode,
            int[] mode, Set<String> checked, java.util.function.Consumer<String> removeOne,
            java.util.function.IntConsumer syncNeutral) {
        final int modeNormal = 0;
        final int modeRemove = 1;
        final int modeMulti = 2;
        listBox.removeAllViews();
    final boolean multi = mode[0] == modeMulti;
    final boolean remove = mode[0] == modeRemove;
    final boolean searching = managerSearchBar != null && managerSearchBar.isSearching();
    plusBtn.setVisibility(multi || searching ? View.GONE : View.VISIBLE);
    backBtn.setVisibility(multi ? View.VISIBLE : View.GONE);
    minusBtn.setVisibility(searching ? View.GONE : View.VISIBLE);
    minusBtn.setImageTintList(ColorStateList.valueOf(mode[0] == modeNormal
            ? Ui.color(__jinHost, R.color.text_primary) : __jinHost.getColor(R.color.danger)));

    List<String> allKeys = new ArrayList<>(__jinHost.tombLiteController.tombSetKeys(systemMode));
    Collections.sort(allKeys, (a, b) -> __jinHost.labelFor(a).compareToIgnoreCase(__jinHost.labelFor(b)));
    List<String> keys = __jinHost.filterAppKeys(allKeys, managerQuery);
    syncNeutral.accept(keys.size());
    if (keys.isEmpty()) {
        if (allKeys.isEmpty()) {
            __jinHost.listStateController.addTombEmptyView(listBox);
        } else {
            __jinHost.addManagerSearchEmptyView(listBox);
        }
        return;
    }
    __jinHost.fillManagerGrid(listBox, keys, mode, checked, multi, remove, removeOne, syncNeutral);
    }



    void refactorStep573(boolean systemMode, int modeNormal, int modeRemove, int modeMulti, int[] mode, final Set<String> checked, final Runnable[] renderList, AlertDialog[] dlgHolder, final android.widget.ImageButton minusBtn, final android.widget.ImageButton plusBtn) {
minusBtn.setOnClickListener(v -> {
    if (mode[0] == modeMulti) {
        restoreTombCheckedBatch(systemMode, checked, renderList[0]);
    } else {
        mode[0] = mode[0] == modeRemove ? modeNormal : modeRemove;
        renderList[0].run();
    }
});
plusBtn.setOnClickListener(v -> {
    // 只保留一个弹窗：点 ＋ 先收起即停名单，再弹选择页；保存/取消后都回名单
    if (dlgHolder[0] != null) {
        dlgHolder[0].dismiss();
    }
    __jinHost.tombSetPickController.showTombSetPickDialog(systemMode, () -> showTombSetManager(systemMode),
            () -> showTombSetManager(systemMode));
});
    }




    void autoOpt648_3(final android.widget.ImageButton backBtn, final Set<String> checked, final AlertDialog[] dlgHolder, final LinearLayout listBox, final android.widget.ImageButton minusBtn, final int[] mode, final int modeMulti, final int modeNormal, final int modeRemove, final android.widget.ImageButton plusBtn, final java.util.function.Consumer<String> removeOne, final Runnable[] renderList, final java.util.function.IntConsumer syncNeutral, final boolean systemMode) {
        renderList[0] = () -> renderTombManagerList(listBox, plusBtn, minusBtn, backBtn, systemMode, mode, checked, removeOne, syncNeutral);

        backBtn.setOnClickListener(v -> {
            mode[0] = modeNormal;
            checked.clear();
            renderList[0].run();
        });
        refactorStep573(systemMode, modeNormal, modeRemove, modeMulti, mode, checked, renderList, dlgHolder, minusBtn, plusBtn);
    }




    void autoOpt668_0(final android.widget.ImageButton backBtn, final Set<String> checked, final AlertDialog[] dlgHolder, final LinearLayout listBox, final android.widget.ImageButton minusBtn, final int[] mode, final int modeMulti, final int modeNormal, final int modeRemove, final android.widget.ImageButton plusBtn, final Runnable[] renderList, final LinearLayout root, final FreezeListActivity.MaxHeightScrollView sv, final java.util.function.IntConsumer syncNeutral, final boolean systemMode) {
        sv.addView(listBox, new android.widget.ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv);

        final java.util.function.Consumer<String> removeOne = key -> {
            Set<String> cur = __jinHost.tombLiteController.tombSetKeys(systemMode);
            if (!cur.remove(key)) {
                return;
            }
            __jinHost.tombLiteController.setTombSetKeys(systemMode, cur);
            FreezeSync.syncAsync(__jinHost);
            __jinHost.rebindCells();
            __jinHost.tombLiteController.refreshTombSetSummary(systemMode);
            checked.remove(key);
            __jinHost.toast((systemMode ? "已移出执行即停：" : "已恢复执行即停：") + __jinHost.labelFor(key));
            renderList[0].run();
        };

        autoOpt648_3(backBtn, checked, dlgHolder, listBox, minusBtn, mode, modeMulti, modeNormal, modeRemove, plusBtn, removeOne, renderList, syncNeutral, systemMode);
    }




    void autoOpt669_2(final android.widget.ImageButton backBtn, final Set<String> checked, final AlertDialog[] dlgHolder, final LinearLayout listBox, final android.widget.ImageButton minusBtn, final int[] mode, final int modeMulti, final int modeNormal, final int modeRemove, final android.widget.ImageButton plusBtn, final Runnable[] renderList, final LinearLayout root, final FreezeListActivity.MaxHeightScrollView sv, final java.util.function.IntConsumer syncNeutral, final boolean systemMode) {
        __jinHost.tombLiteController.managerScroll = sv;
        sv.setVerticalScrollBarEnabled(false);
        autoOpt668_0(backBtn, checked, dlgHolder, listBox, minusBtn, mode, modeMulti, modeNormal, modeRemove, plusBtn, renderList, root, sv, syncNeutral, systemMode);

        AlertDialog dialog = showTombExemptDialog(root, systemMode, renderList, dlgHolder);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (mode[0] != modeMulti) {
                mode[0] = modeMulti;
                checked.clear();
                renderList[0].run();
                return;
            }
            List<String> keys = __jinHost.filterAppKeys(
                    new ArrayList<>(__jinHost.tombLiteController.tombSetKeys(systemMode)), managerQuery);
            FreezeListActivity.toggleAllOrInvert(checked, keys);
            renderList[0].run();
        });
    }




    void autoOpt693_2(final Set<String> checked, final int[] mode, final int modeMulti, final Object[] __autoOut_autoOpt693_2) {
        final Runnable[] renderList = new Runnable[1];
        final AlertDialog[] dlgHolder = new AlertDialog[1];
        final TextView[] neutralRef = new TextView[1];
        final java.util.function.IntConsumer syncNeutral = total -> {
            TextView nb = neutralRef[0];
            if (nb == null) {
                return;
            }
            if (mode[0] != modeMulti) {
                nb.setText("多选");
            } else if (checked.isEmpty()) {
                nb.setText("全选");
            } else if (checked.size() >= total) {
                nb.setText("全不选");
            } else {
                nb.setText("反选");
            }
        };
        __autoOut_autoOpt693_2[0] = renderList;
        __autoOut_autoOpt693_2[1] = dlgHolder;
        __autoOut_autoOpt693_2[2] = syncNeutral;
    }




    void autoOpt715_3(final AlertDialog[] dlgHolder, final Runnable[] renderList, final LinearLayout root, final boolean systemMode, final Object[] __autoOut_autoOpt715_3) {
        AlertDialog dialog = new AlertDialog.Builder(__jinHost)
                .setView(root)
                .setNeutralButton("多选", null)
                .setNegativeButton("返回", (d, w) -> __jinHost.tombLiteController.exemptFromQuickPanel = false)
                .create();
        dlgHolder[0] = dialog;
        if (!systemMode) {
            __jinHost.tombLiteController.exemptManagerDialog = dialog;
            __jinHost.tombLiteController.exemptManagerRefresh = renderList[0];
        }
        dialog.setOnCancelListener(d -> {
            if (systemMode || !__jinHost.tombLiteController.exemptFromQuickPanel) {
                return;
            }
            __jinHost.tombLiteController.exemptFromQuickPanel = false;
            __jinHost.main.post(__jinHost::showQuickPanel);
        });
        __jinHost.openSheetKey = "tomb";
        __autoOut_autoOpt715_3[0] = dialog;
    }



}
