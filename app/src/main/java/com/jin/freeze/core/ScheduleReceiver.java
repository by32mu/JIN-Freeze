package com.jin.freeze.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 计划任务闹钟到点：拉起后台线程执行到点的计划并排下一次。 */
public final class ScheduleReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                ScheduleEngine.runDue(app);
            } catch (Throwable ignored) {
            } finally {
                try {
                    pending.finish();
                } catch (Throwable ignored) {
                }
            }
        }, "jin-plan-alarm");
        t.setDaemon(true);
        t.start();
    }
}