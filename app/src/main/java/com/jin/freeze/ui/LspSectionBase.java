package com.jin.freeze.ui;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** LSPosed 特权分组的基础容器与状态行引用。 */
final class LspSectionBase {
    final LinearLayout body;
    final View statusDot;
    final TextView status;

    LspSectionBase(LinearLayout body, View statusDot, TextView status) {
        this.body = body;
        this.statusDot = statusDot;
        this.status = status;
    }
}