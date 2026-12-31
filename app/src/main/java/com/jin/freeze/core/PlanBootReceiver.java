package com.jin.freeze.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机后重新激活计划（闹钟重启会清空）；被强行停止后无效，需再次打开凚自动激活。 */
public final class PlanBootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        Thread t = new Thread(() -> {
            try {
                ScheduleEngine.arm(app);
            } catch (Throwable ignored) {
            } finally {
                try {
                    pending.finish();
                } catch (Throwable ignored) {
                }
            }
        }, "jin-plan-boot");
        t.setDaemon(true);
        t.start();
    }
}