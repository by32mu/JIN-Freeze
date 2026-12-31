package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.core.sync.FreezeSync;

import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.jin.freeze.core.lsp.SwipeFreeze;

/** LSPosed / RootFlash / Shizuku 特权区块共用的延时与回冻滑块行构建。 */
final class PrivilegeSliderRow {
    private PrivilegeSliderRow() {
    }

    /** 回冻延时滑块分组：-1 不回冻 / 0 立即 / 1-300 秒（复用 lockDelayLabel 的秒数文案）。 */
    static String refreezeDelayLabel(int seconds) {
        return SettingsController.refreezeDelayLabel(seconds);
    }

    /**
     * 回冻延时滑块行（立即 — 300秒 — 不回冻，共 302 档；最右 = 不回冻）。
     * getter/setter 由调用方传入，-1 存不回冻；只在松手时落盘并同步。
     */
    static LinearLayout refreezeSliderRow(FreezeListActivity host, int current,
                                           java.util.function.IntConsumer setter) {
        return refreezeSliderRow(host, "回冻延时", current, setter);
    }

    /** 同上，标题可改（快捷方式那条用「快捷方式回冻」）。 */
    static LinearLayout refreezeSliderRow(FreezeListActivity host, final String title, int current,
                                           java.util.function.IntConsumer setter) {
        // 回冻多一档「不回冻」（最右，-1）；缩进 42dp（LSPosed 分组子项口径）
        return delaySliderRow(host, title, current, true, 42, setter);
    }

    /**
     * 通用「└ 延时滑块」行（2026-12-11 用户要求）：└ 标题 —— 滑块 ——（当前值）一行排开，
     * 与「USB 调试打开时免密」那种 └ 层级一致，明确它是上面开关的从属项。
     *
     * @param title      行标题（回冻延时 / 锁屏后延时 / 回后台延时 / 退到后台后延时 …）
     * @param current    当前值（秒；allowNever 时 -1 = 不回冻，落在最右一档）
     * @param allowNever true=多一档「不回冻」（0..300 + 不回冻）；false=只有 0..300 秒
     * @param leftPadDp  左侧缩进（dp）；放进已带 42dp padding 的 child 时传 0
     * @param setter     松手落盘（秒；allowNever 的不回冻传 -1）
     */
    static LinearLayout delaySliderRow(FreezeListActivity host, final String title, int current, boolean allowNever,
                                        int leftPadDp,
                                        java.util.function.IntConsumer setter) {
        // 完全按 2.10.56：横向一行「└ 标题 ── 滑块 ──（数值）」，标题与数值都是 10sp 灰字，
        // 42dp 缩进、底部 4dp，段间不留 margin
        LinearLayout row = host.createHorizontalBox();
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setTag("ok_raw");
        row.setPadding(Ui.dp(host, leftPadDp), 0, 0, Ui.dp(host, 4));

        TextView label = host.createSecondaryLabel();
        label.setText("└ " + title);

        final SeekBar bar = new SeekBar(host);
        // 档位：0=立即, 1..300=秒；allowNever 时 301=不回冻(存 -1)
        bar.setMax(LspFreezePrefs.LOCK_DELAY_MAX + (allowNever ? 1 : 0));
        bar.setProgress(allowNever && current < 0 ? bar.getMax() : current);

        TextView value = host.createSecondaryLabel();
        value.setGravity(android.view.Gravity.END);

        final java.util.function.IntFunction<String> labelOf = v ->
                allowNever ? refreezeDelayLabel(v) : FreezeListActivity.lockDelayLabel(v);
        value.setText("（" + labelOf.apply(allowNever && current < 0 ? -1 : current) + "）");

        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int v = allowNever && p >= sb.getMax() ? -1 : p;
                value.setText("（" + labelOf.apply(v) + "）");
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                int v = allowNever && sb.getProgress() >= sb.getMax() ? -1 : sb.getProgress();
                setter.accept(v);
                FreezeSync.syncAsync(host);
            }
        });
        row.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(bar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }
}
