package com.jin.freeze.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.IconPick;
import com.jin.freeze.core.TileStore;

/**
 * 「添加到桌面 / 添加到磁贴」的命名 + 图标卡片。
 *
 * <p>长按图标 → 创建快捷方式、设置页 → 快捷方式列表，两处都要能改名字、换图标，
 * 所以抽成一个可复用的弹窗：宿主 Activity 持一个实例，选中图片的结果回传给
 * {@link #onActivityResult}，确定后回调「名称 + 图标路径」。
 *
 * <p>「添加到磁贴」还要挑第几个槽位：卡片里带数字格（一…十，一行五个），已被别的页面
 * 占用的格子锁住，同一个页面换槽位会自动解掉旧的那一格。
 *
 * <p>面板 Activity 是透明主题，AlertDialog 自己带不出白底，卡片底色要手动补。
 */
public final class ShortcutPrompt {

    /** 选图片的请求码：宿主在 onActivityResult 里原样转给 {@link #onActivityResult}。 */
    public static final int REQ_PICK_ICON = 4101;

    private static final String[] SLOT_NAMES =
            {"一", "二", "三", "四", "五", "六", "七", "八", "九", "十"};

    /** 槽位选择一行放几个（10 个槽位 = 两行）。 */
    private static final int SLOT_PER_ROW = 5;

    /** 确定之后的回调：名称一定非空，图标路径为空表示用默认图标。 */
    public interface OnPicked {
        void onPicked(String name, String iconPath);
    }

    /** 磁贴版回调：多带一个用户挑的槽位号。 */
    public interface OnTilePicked {
        void onTilePicked(String name, String iconPath, int slot);
    }

    private final Activity host;
    private String iconPath = "";
    private ImageView preview;

    public ShortcutPrompt(Activity host) {
        this.host = host;
    }

    /**
     * 弹出卡片（只要名字和图标）。
     *
     * @param title       标题（添加到桌面）
     * @param defaultName 名称输入框的初值；用户清空则回落到它
     * @param presetIcon  已经开始用的自定义图标路径（列表里再改时带上，空表示没有）
     * @param fallback    没有自定义图标时显示的预览图（页面图标 / 应用图标）
     */
    public void show(String title, String defaultName, String presetIcon,
                     Drawable fallback, final OnPicked done) {
        show(title, defaultName, presetIcon, fallback, done, null, null);
    }

    /**
     * 同名重载：给「添加凚自身快捷方式」那种「弹窗盖住上一页」的场景用。
     *
     * @param cancelLabel 左侧按钮文案，传 null / 空串仍是「取消」
     * @param onDismiss   弹窗收起时回调（宿主拿它把藏起来的面板显示回来）
     */
    public void show(String title, String defaultName, String presetIcon,
                     Drawable fallback, final OnPicked done,
                     String cancelLabel, Runnable onDismiss) {
        showInternal(title, defaultName, presetIcon, fallback, null, null, 0,
                (name, icon, slot) -> {
                    if (done != null) {
                        done.onPicked(name, icon);
                    }
                }, false, cancelLabel, onDismiss);
    }

    /**
     * 弹出卡片（名字 + 图标 + 磁贴槽位）。
     *
     * @param presetSlot 这个页面当前占着的槽位（没绑传 0，会自动选中第一个空位）
     */
    public void showTile(String title, String defaultName, String presetIcon,
                         Drawable fallback, String pkg, String cls, int presetSlot,
                         final OnTilePicked done) {
        showTile(title, defaultName, presetIcon, fallback, pkg, cls, presetSlot,
                done, "取消", null);
    }

    /** 磁贴版重载：左侧按钮文案与弹窗收起回调，口径同 {@link #show(String, String, String, Drawable, OnPicked, String, Runnable)}。 */
    public void showTile(String title, String defaultName, String presetIcon,
                         Drawable fallback, String pkg, String cls, int presetSlot,
                         final OnTilePicked done, String cancelLabel, Runnable onDismiss) {
        showInternal(title, defaultName, presetIcon, fallback, pkg, cls, presetSlot,
                (name, icon, slot) -> {
                    if (done != null) {
                        done.onTilePicked(name, icon, slot);
                    }
                }, true, cancelLabel, onDismiss);
    }

    /** 内部统一入口：{@code withSlots} 为真时多画一行磁贴位置。 */
    private void showInternal(String title, final String defaultName, String presetIcon,
                              Drawable fallback, String pkg, String cls, int presetSlot,
                              final OnTilePicked done, boolean withSlots,
                              String cancelLabel, final Runnable onDismiss) {
        iconPath = presetIcon == null ? "" : presetIcon;

        // 半屏面板是透明主题，宿主窗口如果没声明软键盘模式，弹窗里的输入法会被吞掉
        if (host.getWindow() != null) {
            host.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }

        int padH = Ui.dp(host, 18);
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(padH, Ui.dp(host, 16), padH, Ui.dp(host, 6));
        Ui.applyDialogBg(card);

        card.addView(Ui.text(host, title, 15, Ui.TEXT_PRIMARY, true),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout iconRow = new LinearLayout(host);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconRow.setGravity(Gravity.CENTER_VERTICAL);
        iconRow.setPadding(0, Ui.dp(host, 12), 0, Ui.dp(host, 4));

        preview = new ImageView(host);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        android.graphics.Bitmap preset = IconPick.load(iconPath);
        if (preset != null) {
            preview.setImageBitmap(preset);
        } else if (fallback != null) {
            preview.setImageDrawable(fallback);
        }
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                Ui.dp(host, 48), Ui.dp(host, 48));
        plp.rightMargin = Ui.dp(host, 14);
        iconRow.addView(preview, plp);

        TextView pick = Ui.text(host, "选择图片", 13, Ui.BLUE, false);
        pick.setPadding(0, Ui.dp(host, 8), 0, Ui.dp(host, 8));
        android.util.TypedValue tvp = new android.util.TypedValue();
        host.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tvp, true);
        pick.setBackgroundResource(tvp.resourceId);
        pick.setOnClickListener(v -> {
            try {
                host.startActivityForResult(
                        new Intent(Intent.ACTION_PICK).setType("image/*"), REQ_PICK_ICON);
            } catch (Throwable t) {
                JinToast.show(host, "没有可用的图片选择器");
            }
        });
        iconRow.addView(pick, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(iconRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText input = new EditText(host);
        input.setSingleLine(true);
        input.setTextSize(13);
        input.setHint("名称");
        input.setTextColor(Ui.color(host, R.color.text_primary));
        input.setHintTextColor(Ui.color(host, R.color.text_secondary));
        // 与设置页搜索框同款圆角描边底板；不设背景会退回系统默认下划线（只有 1dp 细线）
        input.setBackgroundResource(R.drawable.bg_settings_search);
        input.setBackgroundTintList(null);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setPadding(Ui.dp(host, 12), 0, Ui.dp(host, 12), 0);
        input.setMinimumHeight(Ui.dp(host, 36));
        input.setText(defaultName);
        input.setSelection(input.getText().length());
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.topMargin = Ui.dp(host, 6);
        card.addView(input, inputLp);

        final int[] chosen = {presetSlot};
        if (withSlots) {
            card.addView(slotPicker(pkg, cls, chosen),
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        LinearLayout btnRow = new LinearLayout(host);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        final TextView[] buttons = new TextView[2];
        String[] labels = {cancelLabel == null || cancelLabel.isEmpty() ? "取消" : cancelLabel, "确定"};
        for (int i = 0; i < labels.length; i++) {
            TextView b = Ui.text(host, labels[i], 13, Ui.BLUE, i == 1);
            b.setGravity(Gravity.CENTER);
            b.setMinHeight(Ui.dp(host, 44));
            b.setPadding(Ui.dp(host, 16), 0, Ui.dp(host, 16), 0);
            android.util.TypedValue tv = new android.util.TypedValue();
            host.getTheme().resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless, tv, true);
            b.setBackgroundResource(tv.resourceId);
            buttons[i] = b;
            btnRow.addView(b, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        card.addView(btnRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final android.app.AlertDialog d = new android.app.AlertDialog.Builder(host)
                .setView(card)
                .create();
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        // 弹窗一出来就直接支起输入法：名字一般都要改，先让用户能打字
        d.setOnShowListener(x -> showIme(input));
        if (onDismiss != null) {
            // 宿主页面在弹窗期间被隐藏时，用这个回调把它显示回来（「返回」也算 dismiss）
            d.setOnDismissListener(x -> onDismiss.run());
        }
        d.show();
        showIme(input);
        // 比面板窄一圈的紧凑卡片（约 300dp），按皮肤补 1dp 高光边
        int widthPx = Math.min(Math.round(
                host.getResources().getDisplayMetrics().widthPixels * 0.72f),
                Ui.dp(host, 300));
        Ui.roundDialogWidth(d, card, widthPx, ViewGroup.LayoutParams.WRAP_CONTENT);
        Ui.applyPanelEdge(card);
        buttons[0].setOnClickListener(v -> {
            hideIme(input);
            d.dismiss();
        });
        buttons[1].setOnClickListener(v -> {
            hideIme(input);
            d.dismiss();
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                name = defaultName;
            }
            if (done != null) {
                done.onTilePicked(name, iconPath, chosen[0]);
            }
        });
    }

    /**
     * 磁贴位置：一…十，一行五个。
     *
     * <p>每个格子上排是汉字数字、下排是这一格的状态：空格写「空」、自己占的写「当前」、
     * 别人占的写占用者的名字（并且可以点——点中就是替换掉原来那个页面）。
     */
    private LinearLayout slotPicker(final String pkg, final String cls, final int[] chosen) {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(host, 10), 0, 0);

        TextView title = Ui.text(host, "磁贴位置", 12, Ui.TEXT_SECONDARY, false);
        box.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (chosen[0] <= 0) {
            chosen[0] = TileStore.firstFree(host);
        }
        final LinearLayout[] cells = new LinearLayout[TileStore.SLOTS];
        final TextView[] digits = new TextView[TileStore.SLOTS];
        final TextView[] hints = new TextView[TileStore.SLOTS];
        final boolean[] taken = new boolean[TileStore.SLOTS];
        LinearLayout row = null;
        for (int i = 1; i <= TileStore.SLOTS; i++) {
            final int slot = i;
            if ((slot - 1) % SLOT_PER_ROW == 0) {
                row = new LinearLayout(host);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, Ui.dp(host, 6), 0, Ui.dp(host, 2));
                box.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            TileStore.Slot occ = TileStore.slot(host, slot);
            boolean mine = occ != null && pkg != null && cls != null
                    && pkg.equals(occ.pkg) && cls.equals(occ.cls);
            taken[i - 1] = occ != null && !mine;

            LinearLayout cell = new LinearLayout(host);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(Ui.dp(host, 2), Ui.dp(host, 3), Ui.dp(host, 2), Ui.dp(host, 3));
            TextView digit = Ui.text(host, SLOT_NAMES[i - 1], 13, Ui.TEXT_SECONDARY, false);
            digit.setGravity(Gravity.CENTER);
            cell.addView(digit, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView hint = Ui.text(host, mine ? "当前" : (taken[i - 1]
                            ? shortName(occ.name) : "空"),
                    8, Ui.TEXT_SECONDARY, false);
            hint.setGravity(Gravity.CENTER);
            hint.setSingleLine(true);
            hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(hint, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(host, 44), 1f);
            int gap = Ui.dp(host, 3);
            lp.setMargins(gap, 0, gap, 0);
            row.addView(cell, lp);
            cells[i - 1] = cell;
            digits[i - 1] = digit;
            hints[i - 1] = hint;
            // 被别占的也能点：点中即替换，弹窗底部会提示一句
            cell.setOnClickListener(v -> {
                chosen[0] = chosen[0] == slot ? 0 : slot;
                paintSlots(cells, digits, hints, taken, chosen[0]);
            });
        }

        boolean anyTaken = false;
        for (boolean t : taken) {
            anyTaken |= t;
        }
        if (anyTaken) {
            TextView tip = Ui.text(host,
                    "灰色名字的格子已被别的页面占用，点一下就会把它换成这个页面", 10,
                    Ui.TEXT_SECONDARY, false);
            tip.setPadding(0, Ui.dp(host, 2), 0, 0);
            box.addView(tip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        paintSlots(cells, digits, hints, taken, chosen[0]);
        return box;
    }

    /** 占用者名字太长会撑破格子，截到 4 个字。 */
    private static String shortName(String name) {
        if (name == null) {
            return "占用";
        }
        String n = name.trim();
        if (n.isEmpty()) {
            return "占用";
        }
        return n.length() > 4 ? n.substring(0, 4) : n;
    }

    /**
     * 选中格：蓝字 + 蓝色淡底 + 蓝边；被占用的格子里那一行小字用琥珀色，
     * 不选中也一眼能看出「这一格有人」。
     */
    private void paintSlots(LinearLayout[] cells, TextView[] digits, TextView[] hints,
                            boolean[] taken, int selected) {
        for (int i = 0; i < cells.length; i++) {
            LinearLayout cell = cells[i];
            boolean on = selected == i + 1;
            digits[i].setTextColor(Ui.resolve(host, on ? Ui.BLUE : Ui.TEXT_SECONDARY));
            hints[i].setTextColor(Ui.resolve(host,
                    on ? Ui.BLUE : (taken[i] ? 0xFFD69A2D : Ui.TEXT_SECONDARY)));
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(Ui.dp(host, 9));
            if (on) {
                bg.setColor((Ui.resolve(host, Ui.BLUE) & 0x00FFFFFF) | 0x26000000);
                bg.setStroke(Ui.dp(host, 1), Ui.resolve(host, Ui.BLUE));
            } else {
                bg.setColor(0x14FFFFFF);
            }
            cell.setBackground(bg);
        }
    }

    /** 选完图片：存到私有目录，顺手把预览换掉。返回 true 表示这次结果被消费。 */
    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_PICK_ICON || resultCode != Activity.RESULT_OK
                || data == null || data.getData() == null) {
            return false;
        }
        String path = IconPick.save(host, data.getData(),
                "pick_" + System.currentTimeMillis());
        if (path.isEmpty()) {
            JinToast.show(host, "这张图读不出来，换一张试试");
            return true;
        }
        iconPath = path;
        if (preview != null) {
            android.graphics.Bitmap bmp = IconPick.load(path);
            if (bmp != null) {
                preview.setImageBitmap(bmp);
            }
        }
        return true;
    }

    /**
     * 支起输入法：弹窗刚显示那一帧抢不到焦点，所以延迟一点再试；
     * 有些 ROM 第一次 showSoftInput 会被吞掉，再补一次。
     */
    private void showIme(final EditText input) {
        input.postDelayed(() -> tryShowIme(input, true), 150);
        input.postDelayed(() -> tryShowIme(input, false), 600);
    }

    private void tryShowIme(final EditText input, boolean requestFocus) {
        if (input == null || input.getWindowToken() == null) {
            return;
        }
        if (requestFocus && !input.hasFocus()) {
            input.requestFocus();
            input.setSelection(input.getText().length());
        }
        InputMethodManager imm =
                (InputMethodManager) host.getSystemService(Activity.INPUT_METHOD_SERVICE);
        // 不要用 imm.isActive() 挡着：视图已经是输入目标时它也返回 true，
        // 但输入法可能根本没弹出来（面板是透明主题时就这样），于是请求全被跳过
        if (imm != null) {
            imm.showSoftInput(input, 0);
        }
    }

    private static void hideIme(View v) {
        InputMethodManager imm =
                (InputMethodManager) v.getContext().getSystemService(
                        Activity.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        }
    }
}