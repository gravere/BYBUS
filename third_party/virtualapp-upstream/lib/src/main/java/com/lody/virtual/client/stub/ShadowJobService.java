package com.lody.virtual.client.stub;

import android.annotation.TargetApi;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;

import com.lody.virtual.server.job.VJobSchedulerService;
import com.xdja.zs.BoxProvider;

/**
 * @author Lody
 * <p>
 * This service running on the Server process.
 */
@TargetApi(Build.VERSION_CODES.LOLLIPOP)
public class ShadowJobService extends JobService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SparseArray<JobParameters> retry = new SparseArray<>();

    @Override
    public boolean onStartJob(JobParameters params) {
        final int id = params.getJobId();
        retry.remove(id);
        if (!BoxProvider.isCurrentSpace()) {
            // This callback already runs in the scheduler process. Starting a
            // second background service just to cancel can kill that process.
            VJobSchedulerService.get().cancelVirtual(id);
            return false;
        }
        try {
            ShadowJobWorkService.startJob(this, params);
        } catch (IllegalStateException restricted) {
            // Let JobScheduler apply platform backoff, never launch a foreground
            // service or immediately retry. onStopJob may arrive before this post.
            retry.put(id, params);
            main.post(() -> {
                if (retry.get(id) == params) {
                    retry.remove(id);
                    jobFinished(params, true);
                }
            });
        }
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (retry.get(params.getJobId()) != null) {
            retry.remove(params.getJobId());
            return true;
        }
        try {
            ShadowJobWorkService.stopJob(this, params);
        } catch (IllegalStateException restricted) {
            // The platform has already stopped this job.
        }
        return true;
    }

    @Override
    public void onDestroy() {
        retry.clear();
        super.onDestroy();
    }
}
