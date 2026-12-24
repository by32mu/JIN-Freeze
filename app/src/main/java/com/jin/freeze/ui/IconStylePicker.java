package com.jin.freeze.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 冻结图标样式选择弹窗：主列表「冻结图标样式」与桌面小组件「小组件图标样式」共用同一套
 * 选项、示意图与单选圆点样式。
 */
public final class IconStylePicker {

    public static final String[] NAMES = {
            "全彩", "全灰", "左灰右彩", "右灰左彩", "上灰下彩", "下灰上彩",
            "左上灰", "右上灰", "左下灰", "右下灰"
    };
    /** 与 NAMES 一一对应：0=全彩，1..8 半灰方向，9=全灰。 */
    public static final int[] VALUES = {0, 9, 1, 2, 3, 4, 5, 6, 7, 8};
    public static final String[] SUBS = {
            "保持原始彩色图标", "图标整体变灰显示",
            "左半灰化，右半保留彩色", "右半灰化，左半保留彩色",
            "上半灰化，下半保留彩色", "下半灰化，上半保留彩色",
            "左上区域灰化，其余保留彩色", "右上区域灰化，其余保留彩色",
            "左下区域灰化，其余保留彩色", "右下区域灰化，其余保留彩色"
    };

    public interface OnPick {
        void onPick(int style);
    }

    private IconStylePicker() {
    }

    public static String nameOf(int style) {
        for (int i = 0; i < VALUES.length; i++) {
            if (VALUES[i] == style) {
                return NAMES[i];
            }
        }
        return NAMES[0];
    }

    /** 弹出与主列表同款的图标样式选择框。 */
    public static AlertDialog show(Activity activity, CharSequence title,
                                   int currentStyle, OnPick onPick) {
        int current = 0;
        for (int i = 0; i < VALUES.length; i++) {
            if (VALUES[i] == currentStyle) {
                current = i;
                break;
            }
        }
        final AlertDialog[] holder = new AlertDialog[1];
        final int checked = current;
        BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return NAMES.length;
            }

            @Override
            public Object getItem(int position) {
                return NAMES[position];
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(activity, 24), Ui.dp(activity, 9),
                        Ui.dp(activity, 24), Ui.dp(activity, 9));

                SelectDot dot = new SelectDot(activity, position == checked);
                row.addView(dot, new LinearLayout.LayoutParams(
                        Ui.dp(activity, 16), Ui.dp(activity, 16)));

                StylePreview preview = new StylePreview(activity, VALUES[position]);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                        Ui.dp(activity, 28), Ui.dp(activity, 28));
                plp.leftMargin = Ui.dp(activity, 12);
                row.addView(preview, plp);

                LinearLayout texts = new LinearLayout(activity);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView label = Ui.text(activity, NAMES[position], 14,
                        position == checked ? Ui.BLUE : Ui.TEXT_PRIMARY, position == checked);
                texts.addView(label);
                TextView sub = Ui.text(activity, SUBS[position], 10,
                        Ui.TEXT_SECONDARY, false);
                LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                subLp.topMargin = Ui.dp(activity, 2);
                texts.addView(sub, subLp);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tlp.leftMargin = Ui.dp(activity, 14);
                row.addView(texts, tlp);
                return row;
            }
        };
        AlertDialog d = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setAdapter(adapter, (dialog, which) -> {
                    if (onPick != null) {
                        onPick.onPick(VALUES[which]);
                    }
                    if (holder[0] != null) {
                        holder[0].dismiss();
                    }
                })
                .setNegativeButton("返回", null)
                .create();
        holder[0] = d;
        d.show();
        Ui.roundAlertDialog(d);
        return d;
    }

    /** 示意图：蓝色为彩色半边，灰色为灰化半边。 */
    private static class StylePreview extends View {
        private final int split;

        StylePreview(Context c, int split) {
            super(c);
            this.split = split;
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            float r = Math.min(w, h) * 0.22f;
            RectF all = new RectF(0, 0, w, h);
            Path outline = new Path();
            outline.addRoundRect(all, r, r, Path.Direction.CW);

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xFF3B82F6);
            cv.save();
            cv.clipPath(outline);
            cv.drawRect(all, p);
            cv.restore();

            Path gray = grayArea(w, h);
            if (gray != null) {
                p.setColor(0xFFAEB6C2);
                cv.save();
                cv.clipPath(outline);
                cv.clipPath(gray);
                cv.drawRect(all, p);
                cv.restore();
            }

            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1f, w * 0.03f));
            stroke.setColor(0x1F000000);
            cv.drawPath(outline, stroke);
        }

        private Path grayArea(float w, float h) {
            Path p = new Path();
            float mx = w / 2f;
            float my = h / 2f;
            switch (split) {
                case 0:
                    return null;
                case 1:
                    p.addRect(0, 0, mx, h, Path.Direction.CW);
                    break;
                case 2:
                    p.addRect(mx, 0, w, h, Path.Direction.CW);
                    break;
                case 3:
                    p.addRect(0, 0, w, my, Path.Direction.CW);
                    break;
                case 4:
                    p.addRect(0, my, w, h, Path.Direction.CW);
                    break;
                case 5:
                    p.moveTo(0, 0);
                    p.lineTo(w, 0);
                    p.lineTo(0, h);
                    p.close();
                    break;
                case 6:
                    p.moveTo(0, 0);
                    p.lineTo(w, 0);
                    p.lineTo(w, h);
                    p.close();
                    break;
                case 7:
                    p.moveTo(0, 0);
                    p.lineTo(0, h);
                    p.lineTo(w, h);
                    p.close();
                    break;
                case 8:
                    p.moveTo(w, 0);
                    p.lineTo(w, h);
                    p.lineTo(0, h);
                    p.close();
                    break;
                default:
                    p.addRect(0, 0, w, h, Path.Direction.CW);
                    break;
            }
            return p;
        }
    }

    /** 单选圆点：选中实心蓝 + 白色内点，未选灰色空心。 */
    private static class SelectDot extends View {
        private final boolean on;
        private final int colorOn;
        private final int colorOff;

        SelectDot(Context c, boolean on) {
            super(c);
            this.on = on;
            this.colorOn = Ui.resolve(c, Ui.BLUE);
            this.colorOff = Ui.resolve(c, Ui.TEXT_SECONDARY);
            setAlpha(on ? 1f : 0.5f);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            float sw = Math.max(1f, w * 0.1f);
            float cx = w / 2f;
            float cy = h / 2f;
            float r = Math.min(w, h) / 2f - sw / 2f;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            if (on) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(colorOn);
                cv.drawCircle(cx, cy, r, p);
                p.setColor(0xFFFFFFFF);
                cv.drawCircle(cx, cy, r * 0.38f, p);
            } else {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setColor(colorOff);
                cv.drawCircle(cx, cy, r, p);
            }
        }
    }
}