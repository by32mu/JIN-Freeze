package com.jin.freeze.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.jin.freeze.R;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * 选择应用弹窗右上角的搜索入口：外观与交互沿用 {@link PanelSearchBar} / 正在运行列表，
 * 一把放大镜点开就地换成输入框，不额外占一行。
 */
final class DialogSearchBar {

    interface OnQuery {
        void onQuery(String q);
    }

    private final FreezeListActivity host;
    private final OnQuery callback;
    private final EditText input;
    private final ImageView button;
    private boolean searching;
    private boolean imeWasOpen;

    private DialogSearchBar(FreezeListActivity host, OnQuery callback) {
        this.host = host;
        this.callback = callback;
        this.input = new EditText(host) {
            @Override
            public boolean onKeyPreIme(int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_BACK && searching) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        collapse();
                    }
                    return true;
                }
                return super.onKeyPreIme(keyCode, event);
            }
        };
        this.button = new ImageView(host);
    }

    /**
     * 挂到弹窗标题栏。before 为标题栏右侧原有按钮（如确认打勾），搜索入口插在它左边；
     * before 为 null 时直接放到标题栏最右。
     */
    static DialogSearchBar attach(FreezeListActivity host, LinearLayout header,
                                  View before, OnQuery callback) {
        DialogSearchBar bar = new DialogSearchBar(host, callback);
        bar.attachViews(header, before);
        return bar;
    }

    private void attachViews(LinearLayout header, View before) {
        input.setSingleLine(true);
        input.setHint("搜索");
        input.setTextSize(11);
        input.setMaxLines(1);
        input.setTextColor(Ui.resolve(host, Ui.TEXT_PRIMARY));
        input.setHintTextColor(Ui.color(host, R.color.text_secondary));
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
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setCursorVisible(false);
        input.setVisibility(View.GONE);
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
            showIme();
        });

        button.setImageResource(R.drawable.ic_search);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setImageTintList(ColorStateList.valueOf(Ui.resolve(host, Ui.TEXT_SECONDARY)));
        android.util.TypedValue tv = new android.util.TypedValue();
        if (host.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            button.setBackgroundResource(tv.resourceId);
        }
        // 与正在运行列表一致：无关闭 X 的页面用 40dp 方框、11dp 内边距（图形约 18dp）
        int box = Ui.dp(host, 40);
        int pad = Ui.dp(host, 11);
        button.setPadding(pad, pad, pad, pad);
        button.setContentDescription("搜索");
        button.setOnClickListener(v -> toggle());

        int index = before == null ? header.getChildCount() : header.indexOfChild(before);
        if (index < 0) {
            index = header.getChildCount();
        }
        header.addView(button, index, new LinearLayout.LayoutParams(box, box));

        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                Ui.dp(host, 129), Ui.dp(host, 25));
        inputLp.gravity = Gravity.CENTER_VERTICAL;
        inputLp.setMarginEnd(Ui.dp(host, 14));
        header.addView(input, index + 1, inputLp);
    }

    private void applyFieldAlpha() {
        Drawable bg = input.getBackground();
        if (bg == null) {
            return;
        }
        bg = bg.mutate();
        bg.setAlpha(51);
        input.setBackground(bg);
    }

    /** 绑定弹窗：返回键先收搜索；键盘收起时一并收回搜索框。 */
    void bindDialog(AlertDialog dialog) {
        if (dialog == null) {
            return;
        }
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK
                    && event.getAction() == KeyEvent.ACTION_DOWN && searching) {
                collapse();
                return true;
            }
            return false;
        });
        View decor = dialog.getWindow() == null ? null : dialog.getWindow().getDecorView();
        if (decor != null) {
            ViewCompat.setOnApplyWindowInsetsListener(decor, (v, insets) -> {
                handleImeState(insets.isVisible(WindowInsetsCompat.Type.ime()));
                return insets;
            });
        }
    }

    private void handleImeState(boolean imeOpen) {
        if (!searching) {
            return;
        }
        if (imeOpen) {
            imeWasOpen = true;
            if (input.hasFocus()) {
                input.setCursorVisible(true);
            }
        } else if (imeWasOpen) {
            imeWasOpen = false;
            collapse();
        }
    }

    boolean isSearching() {
        return searching;
    }

    private void toggle() {
        if (input.getVisibility() == View.VISIBLE) {
            collapse();
            return;
        }
        searching = true;
        imeWasOpen = false;
        button.setVisibility(View.GONE);
        input.setVisibility(View.VISIBLE);
        applyFieldAlpha();
        if (callback != null) {
            callback.onQuery("");
        }
        input.postDelayed(() -> {
            input.requestFocus();
            showIme();
        }, 80);
    }

    private void showIme() {
        InputMethodManager imm = (InputMethodManager)
                host.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    void collapse() {
        boolean wasSearching = searching;
        searching = false;
        input.setVisibility(View.GONE);
        button.setVisibility(View.VISIBLE);
        input.setCursorVisible(false);
        InputMethodManager imm = (InputMethodManager)
                host.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
        if (input.getText() != null && input.getText().length() > 0) {
            input.setText("");
        }
        if (callback != null && wasSearching) {
            callback.onQuery("");
        }
    }
}
