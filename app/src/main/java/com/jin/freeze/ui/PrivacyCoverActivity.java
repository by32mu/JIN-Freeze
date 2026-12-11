package com.jin.freeze.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import com.jin.freeze.core.PrivacyGate;

/**
 * 隐私模式补验页：凚已经在后台、超时后从最近任务切回来时，由 {@link com.jin.freeze.JinApp}
 * 在「回到前台」那一刻拉起本页，盖在原页面上面弹一次系统验证。
 *
 * <p>入口分流不走这里（那是 {@link LaunchActivity} 的活），本页只负责「盖住 + 验证 + 收起」：
 * 通过就 finish 露出原页面，取消就把凚整个退到后台。
 *
 * <p>背景用 {@code Theme.Jin.Entry} 同款深黑 scrim：切回瞬间先看到的是黑屏而不是列表内容。
 */
public class PrivacyCoverActivity extends Activity {

    private static final int REQ_UNLOCK = 0x9A02;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 走到这里说明 Application 已经判定「超时」，但保险起见再判一次：
        // 极端情况下（两个页面同时恢复）可能已经被另一处验证过
        if (!PrivacyGate.needVerify(this)) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        if (!PrivacyGate.request(this, REQ_UNLOCK)) {
            // 给不出验证界面：不放行，也不留着这一页
            finish();
            overridePendingTransition(0, 0);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_UNLOCK) {
            return;
        }
        if (resultCode == RESULT_OK) {
            PrivacyGate.markVerified(this);
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        // 取消 / 验证失败：把凚整个退到后台，别让用户不验证也能看
        finishAffinity();
    }
}
