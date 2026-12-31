package com.jin.freeze.ui.relay;

import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.jin.freeze.R;
import com.jin.freeze.ui.JinPanelActivity;
import com.jin.freeze.ui.Ui;
import com.jin.freeze.core.relay.RelayConfig;
import com.jin.freeze.core.relay.RelayEngine;

import java.util.List;

/**
 * 免解中继选择器（2.10.64-zhongji 隔离实验功能）。
 *
 * <p>系统打开方式/分享里选择「凚·免解中继」后，只列出可桥接的冻结/隐藏应用；
 * 单候选直接桥接，多候选点选后解冻并转发原 Intent。
 */
public class RelayActivity extends JinPanelActivity {

    private boolean launching;

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        recreate();
    }

    @Override
    protected void onResume() {
        super.onResume();
        launching = false;
    }

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("凚·分享免解冻结应用");
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));
        View card = panelCardView();
        View back = card instanceof ViewGroup
                ? ((ViewGroup) card).findViewWithTag("panel_back") : null;
        if (back != null) {
            back.setVisibility(View.GONE);
        }

        if (!RelayConfig.isEnabled(this)) {
            body.addView(hintText("分享免解冻结应用未开启，请到「设置 → 特权功能 → 分享免解冻结应用」打开开关。"));
            return;
        }
        final Intent incoming = getIntent();

        new Thread(() -> {
            final List<RelayEngine.Target> targets =
                    RelayEngine.findTargets(getApplicationContext(), incoming);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (targets.isEmpty()) {
                    body.addView(hintText("冻结/隐藏名单里没有能处理这份内容的应用。"));
                } else if (targets.size() == 1) {
                    launchTarget(targets.get(0));
                } else {
                    renderTargets(body, targets);
                }
            });
        }, "jin-relay-match").start();
    }

    private void renderTargets(LinearLayout body, List<RelayEngine.Target> targets) {
        int padH = Ui.dp(this, 4);
        int padV = Ui.dp(this, 8);
        for (RelayEngine.Target t : targets) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(padH, padV, padH, padV);
            row.setClickable(true);
            row.setOnClickListener(v -> launchTarget(t));

            ImageView icon = new ImageView(this);
            if (t.icon != null) {
                icon.setImageDrawable(t.icon);
            } else {
                icon.setImageResource(R.drawable.ic_launcher);
            }
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 36), Ui.dp(this, 36));
            ilp.rightMargin = Ui.dp(this, 12);
            row.addView(icon, ilp);

            TextView label = new TextView(this);
            label.setText(t.appLabel);
            label.setTextSize(15);
            label.setTextColor(Ui.color(this, R.color.text_primary));
            label.setSingleLine(true);
            row.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            body.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void launchTarget(RelayEngine.Target t) {
        if (launching) return;
        if (!RelayConfig.isEnabled(this)) {
            Toast.makeText(this, "分享免解冻结应用已关闭，请先到「设置 → 特权功能 → 分享免解冻结应用」打开。",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        launching = true;
        final Intent incoming = getIntent();
        new Thread(() -> {
            String err = null;
            try {
                if (RelayEngine.needsThaw(getApplicationContext(), t)) {
                    err = RelayEngine.thaw(getApplicationContext(), t);
                }
                if (err == null) {
                    // 目标已解冻后立刻回收支付宝桥接别名，避免之后系统多出选择项。
                    RelayConfig.sync(getApplicationContext());
                }
            } catch (Throwable e) {
                err = "解冻异常：" + e.getClass().getSimpleName();
            }
            final String ferr = err;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (ferr != null) {
                    launching = false;
                    Toast.makeText(RelayActivity.this, ferr, Toast.LENGTH_SHORT).show();
                    return;
                }
                try {
                    Intent out = RelayEngine.buildForwardIntent(incoming, t);
                    RelayEngine.grantUriPermissions(RelayActivity.this, out, t.pkg);
                    startActivity(out);
                    RelayConfig.notifyRelayThawed(RelayActivity.this, t.pkg);
                } catch (Throwable e) {
                    launching = false;
                    String msg = "打开失败：" + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " " + e.getMessage());
                    Toast.makeText(RelayActivity.this, msg, Toast.LENGTH_SHORT).show();
                }
            });
        }, "jin-relay-thaw").start();
    }

    private TextView hintText(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT_SECONDARY, false);
        t.setLineSpacing(Ui.dp(this, 2), 1f);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12));
        return t;
    }
}