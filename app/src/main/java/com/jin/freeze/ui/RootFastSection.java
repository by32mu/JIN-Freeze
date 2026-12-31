package com.jin.freeze.ui;

import android.widget.LinearLayout;

/** RootFlash 特权分组的头与正文容器。 */
final class RootFastSection {
    final LinearLayout head;
    final LinearLayout body;

    RootFastSection(LinearLayout head, LinearLayout body) {
        this.head = head;
        this.body = body;
    }
}