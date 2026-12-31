package com.jin.freeze.core;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 后台周期巡检：发现快照里的应用升级过且被系统放开时，自动补压一次。 */
public class RefreezeJobService extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                android.content.Context app = getApplicationContext();
                if (PackageUpdateReceiver.isEnabled(app)) {
                    PackageUpdateReceiver.refreezeAllUpdated(app);
                    PackageUpdateReceiver.markChecked(app);
                }
            } catch (Throwable ignored) {
            } finally {
                jobFinished(params, false);
            }
        }, "jin-refreeze-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}