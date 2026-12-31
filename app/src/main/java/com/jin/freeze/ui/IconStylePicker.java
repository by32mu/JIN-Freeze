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

        private final RectF allRect = new RectF();
        private final Path outlinePath = new Path();
        private final Path grayPath = new Path();
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            float r = Math.min(w, h) * 0.22f;
            allRect.set(0, 0, w, h);
            outlinePath.rewind();
            outlinePath.addRoundRect(allRect, r, r, Path.Direction.CW);

            fillPaint.setColor(0xFF3B82F6);
            cv.save();
            cv.clipPath(outlinePath);
            cv.drawRect(allRect, fillPaint);
            cv.restore();

            if (buildGrayArea(w, h)) {
                fillPaint.setColor(0xFFAEB6C2);
                cv.save();
                cv.clipPath(outlinePath);
                cv.clipPath(grayPath);
                cv.drawRect(allRect, fillPaint);
                cv.restore();
            }

            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(1f, w * 0.03f));
            strokePaint.setColor(0x1F000000);
            cv.drawPath(outlinePath, strokePaint);
        }

        /** 灰化区域写入复用的 grayPath；返回 false 表示全彩。 */
        private boolean buildGrayArea(float w, float h) {
            if (split == 0) {
                return false;
            }
            grayPath.rewind();
            float mx = w / 2f;
            float my = h / 2f;
            switch (split) {
                case 1:
                    grayPath.addRect(0, 0, mx, h, Path.Direction.CW);
                    break;
                case 2:
                    grayPath.addRect(mx, 0, w, h, Path.Direction.CW);
                    break;
                case 3:
                    grayPath.addRect(0, 0, w, my, Path.Direction.CW);
                    break;
                case 4:
                    grayPath.addRect(0, my, w, h, Path.Direction.CW);
                    break;
                case 5:
                    grayPath.moveTo(0, 0);
                    grayPath.lineTo(w, 0);
                    grayPath.lineTo(0, h);
                    grayPath.close();
                    break;
                case 6:
                    grayPath.moveTo(0, 0);
                    grayPath.lineTo(w, 0);
                    grayPath.lineTo(w, h);
                    grayPath.close();
                    break;
                case 7:
                    grayPath.moveTo(0, 0);
                    grayPath.lineTo(0, h);
                    grayPath.lineTo(w, h);
                    grayPath.close();
                    break;
                case 8:
                    grayPath.moveTo(w, 0);
                    grayPath.lineTo(w, h);
                    grayPath.lineTo(0, h);
                    grayPath.close();
                    break;
                default:
                    grayPath.addRect(0, 0, w, h, Path.Direction.CW);
                    break;
            }
            return true;
        }
    }

    /** 单选圆点：选中实心蓝 + 白色内点，未选灰色空心。 */
    private static class SelectDot extends View {
        private final boolean on;
        private final int colorOn;
        private final int colorOff;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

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
            if (on) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(colorOn);
                cv.drawCircle(cx, cy, r, paint);
                paint.setColor(0xFFFFFFFF);
                cv.drawCircle(cx, cy, r * 0.38f, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(sw);
                paint.setColor(colorOff);
                cv.drawCircle(cx, cy, r, paint);
            }
        }
    }
}