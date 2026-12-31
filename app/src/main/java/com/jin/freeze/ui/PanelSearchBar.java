package com.jin.freeze.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.jin.freeze.R;

/**
 * 面板标题栏右上角的搜索入口：一把放大镜（排在关闭按钮左边），点开就地换成输入框，
 * 两者占同一个位置、不额外占一行。
 *
 * <p>外观与交互照搬「创建快捷方式」页（ShortcutCreateActivity#addSearchButton）：
 * 40dp 方框、11dp 内边距、18dp 图形、text_secondary 着色，输入框 129×25dp。
 * 耗电审计 / 正在运行这类列表页直接 install 一个即可。
 */
final class PanelSearchBar {

    interface OnQuery {
        void onQuery(String q);
    }

    private final JinPanelActivity host;
    private final OnQuery callback;
    private EditText input;
    private ImageView button;
    private boolean searching;
    private boolean imeWasOpen;
    private long imeCollapseAt;

    private PanelSearchBar(JinPanelActivity host, OnQuery callback) {
        this.host = host;
        this.callback = callback;
    }

    /** 挂到标题栏上；找不到标题栏（老布局）返回 null，调用方按「没有搜索」处理。 */
    static PanelSearchBar install(JinPanelActivity host, OnQuery callback) {
        return install(host, "搜索", callback);
    }

    /** 同上，但可以指定输入框的提示语（如「搜索组件…」）。 */
    static PanelSearchBar install(JinPanelActivity host, String hint, OnQuery callback) {
        PanelSearchBar bar = new PanelSearchBar(host, callback);
        bar.hint = hint;
        return bar.attach() ? bar : null;
    }

    private String hint = "搜索";

    private boolean attach() {
        View title = host.findViewById(R.id.panel_title);
        if (title == null || !(title.getParent() instanceof ViewGroup)) {
            return false;
        }
        final ViewGroup bar = (ViewGroup) title.getParent();
        // 放大镜按钮 40dp、输入框 25dp：按钮隐藏换成输入框时如果不锁最小高度，
        // 标题栏整行会从 40dp 缩到 25dp，标题和搜索框一起往上跳。
        int barMinH = Ui.dp(host, 40) + bar.getPaddingTop() + bar.getPaddingBottom();
        if (bar.getMinimumHeight() < barMinH) {
            bar.setMinimumHeight(barMinH);
        }

        input = new EditText(host);
        input.setSingleLine(true);
        input.setHint(hint);
        input.setTextSize(11);
        input.setMaxLines(1);
        input.setTextColor(Ui.resolve(host, Ui.TEXT_PRIMARY));
        input.setHintTextColor(Ui.color(host, R.color.text_secondary));
        // 与设置页搜索框完全一致：专用描边、80% 透明、11sp 字号、框内放大镜 13.5dp
        input.setBackgroundResource(R.drawable.bg_settings_search);
        input.setBackgroundTintList(null);
        applyFieldAlpha();
        input.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_sc_search, 0, 0, 0);
        Drawable scIcon = input.getCompoundDrawablesRelative()[0];
        if (scIcon != null) {
            scIcon = scIcon.mutate();
            int scSize = Ui.dp(host, 13.5f);
            scIcon.setBounds(0, 0, scSize, scSize);
            input.setCompoundDrawablesRelative(scIcon, null, null, null);
        }
        input.setCompoundDrawablePadding(Ui.dp(host, 6));
        input.setCompoundDrawableTintList(
                ColorStateList.valueOf(Ui.color(host, R.color.text_secondary)));
        input.setPadding(Ui.dp(host, 12), Ui.dp(host, 3), Ui.dp(host, 12), Ui.dp(host, 3));
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.setVisibility(View.GONE);
        // 光标只在输入法拉起后显示并闪烁，与设置页搜索框一致
        host.bindCursorToIme(input);
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (callback != null) {
                    callback.onQuery(s == null ? "" : s.toString().trim());
                }
            }
        });

        button = new ImageView(host);
        button.setImageResource(R.drawable.ic_search);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setImageTintList(ColorStateList.valueOf(Ui.resolve(host, Ui.TEXT_SECONDARY)));
        android.util.TypedValue tv = new android.util.TypedValue();
        if (host.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            button.setBackgroundResource(tv.resourceId);
        }
        // 有关闭 X 的页面（创建快捷方式、组件）与设置页标题栏完全同款：
        // 48×34dp 槽位、33.25/10.25/1.25/10.25dp 内边距（放大镜约 13.5dp）、右移 6dp，
        // 与设置页的搜索标识、X 大小和间距一致。没有 X 的页面保持原 40dp 方框避免贴边裁切。
        final View close = host.findViewById(R.id.panel_close);
        final boolean hasClose = close != null && close.getVisibility() == View.VISIBLE;
        int boxW;
        int boxH;
        if (hasClose) {
            boxW = Ui.dp(host, 48);
            boxH = Ui.dp(host, 34);
            button.setPadding(Ui.dp(host, 33.25f), Ui.dp(host, 10.25f),
                    Ui.dp(host, 1.25f), Ui.dp(host, 10.25f));
            button.setTranslationX(Ui.dp(host, 6));
        } else {
            boxW = Ui.dp(host, 40);
            boxH = Ui.dp(host, 40);
            int pad = Ui.dp(host, 11);
            button.setPadding(pad, pad, pad, pad);
        }
        button.setOnClickListener(v -> toggle());

        // 关闭按钮是这一行的最后一个，放大镜与输入框都插在它前面
        final int index = Math.max(0, bar.getChildCount() - 1);
        bar.addView(button, index, new LinearLayout.LayoutParams(boxW, boxH));

        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                Ui.dp(host, 129), Ui.dp(host, 25));
        inputLp.gravity = Gravity.CENTER_VERTICAL;
        // 没有关闭按钮的页面右侧留出 14dp，避免搜索框顶到卡片圆角；
        // 有 X 的页面保持紧邻 X 的原有间距。
        inputLp.setMarginEnd(Ui.dp(host, hasClose ? 6 : 14));
        bar.addView(input, index + 1, inputLp);

        if (hasClose) {
            // 放大镜右移 6dp 后最右约 4.75dp 落在 X 槽位左缘；与设置页一样，
            // X 左侧 16dp 的空白点击转发给搜索，避免点到放大镜边缘误把页面关掉。
            final int hitLeft = Ui.dp(host, 16);
            close.setOnTouchListener((v, e) -> {
                if (e.getAction() == android.view.MotionEvent.ACTION_DOWN
                        && e.getX() < hitLeft && button.getVisibility() == View.VISIBLE) {
                    button.performClick();
                    return true;
                }
                return false;
            });
        }

        // 搜索时按返回：系统先把键盘收掉、这一次不会走到 onBackPressed。
        // 监听窗口高度变化：键盘一收起就把搜索框一起收回去，用户按一次就回到列表。
        final View root = host.getWindow() == null ? null : host.getWindow().getDecorView();
        if (root != null) {
            root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                if (!searching) {
                    return;
                }
                android.graphics.Rect r = new android.graphics.Rect();
                root.getWindowVisibleDisplayFrame(r);
                int hidden = root.getRootView().getHeight() - r.bottom;
                boolean imeOpen = hidden > root.getRootView().getHeight() * 0.15f;
                if (imeOpen) {
                    imeWasOpen = true;
                } else if (imeWasOpen) {
                    imeWasOpen = false;
                    imeCollapseAt = android.os.SystemClock.elapsedRealtime();
                    collapse();
                }
            });
        }
        input.setOnFocusChangeListener((v, hasFocus) -> {
            input.setCursorVisible(hasFocus && host.isImeVisible());
            applyFieldAlpha();
            if (!hasFocus && searching && (input.getText() == null
                    || input.getText().toString().trim().isEmpty())) {
                collapse();
            }
        });
        input.setOnClickListener(v -> {
            input.requestFocus();
            InputMethodManager imm = (InputMethodManager)
                    host.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        });
        return true;
    }

    /** 搜索框底板按 80% 透明（alpha 20%），与设置页搜索框同口径。 */
    private void applyFieldAlpha() {
        if (input == null) {
            return;
        }
        Drawable bg = input.getBackground();
        if (bg == null) {
            return;
        }
        bg = bg.mutate();
        bg.setAlpha(51);
        input.setBackground(bg);
    }

    /** 把标题栏右上角搜索标识（含输入框）整体向左挪指定 dp。 */
    void shiftLeft(int dp) {
        int px = Ui.dp(host, dp);
        if (button != null) {
            button.setTranslationX(button.getTranslationX() - px);
        }
        if (input != null && input.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) input.getLayoutParams();
            lp.setMarginEnd(lp.getMarginEnd() + px);
            input.setLayoutParams(lp);
        }
    }

    /** 放大镜 ↔ 输入框就地切换。 */
    private void toggle() {
        if (input == null || button == null) {
            return;
        }
        if (input.getVisibility() == View.VISIBLE) {
            collapse();
            return;
        }
        searching = true;
        imeWasOpen = false;
        button.setVisibility(View.GONE);
        input.setVisibility(View.VISIBLE);
        applyFieldAlpha();
        // 等这一帧布局完成再抢焦点，否则刚变 VISIBLE 的子 View 拿不到焦点
        input.postDelayed(() -> {
            input.requestFocus();
            InputMethodManager imm = (InputMethodManager)
                    host.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 80);
    }

    private void collapse() {
        if (input == null || button == null) {
            return;
        }
        searching = false;
        input.setVisibility(View.GONE);
        button.setVisibility(View.VISIBLE);
        InputMethodManager imm = (InputMethodManager)
                host.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        if (input.getText() != null && input.getText().length() > 0) {
            input.setText("");
            if (callback != null) {
                callback.onQuery("");
            }
        }
    }

    /**
     * 返回键：搜索框开着就只收搜索、不关页面；返回 true 表示这次返回已被消费。
     * 同一次返回里键盘刚收起时也一并拦掉，避免一次按返回关两层。
     */
    boolean onBack() {
        if (android.os.SystemClock.elapsedRealtime() - imeCollapseAt < 500) {
            return true;
        }
        if (input != null && input.getVisibility() == View.VISIBLE) {
            collapse();
            return true;
        }
        return false;
    }
}
