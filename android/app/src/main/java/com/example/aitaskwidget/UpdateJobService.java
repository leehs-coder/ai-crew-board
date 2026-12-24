package com.example.aitaskwidget;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.Handler;
import android.os.Looper;

/** Periodic update checks may download and notify, but never launch UI in background. */
public final class UpdateJobService extends JobService {
    private JobParameters active;
    @Override public boolean onStartJob(JobParameters params) {
        active = params;
        UpdateManager.EXECUTOR.execute(() -> {
            try {
                UpdateManager.checkBackground(this);
            } finally {
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (active == params) {
                        active = null;
                        jobFinished(params, false);
                    }
                });
            }
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        active = null;
        return true;
    }
}
