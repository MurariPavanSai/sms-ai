package com.murari.smsai;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Works on one task from the list. Separate from AnswerJob, so that a question is answered at once while research is under way. */
public final class TaskJob extends JobService {
    private static final int IDS = 2_000_000;   // AnswerJob uses the numbers below
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();   // one task at a time

    /** Does nothing if this task is already waiting or running. */
    static void start(Context c, int task, Prefs p) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(IDS + task) != null) return;
        JobInfo.Builder job = new JobInfo.Builder(IDS + task, new ComponentName(c, TaskJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        if (Build.VERSION.SDK_INT >= 33) job.setPriority(JobInfo.PRIORITY_HIGH);
        if (js.schedule(job.build()) != JobScheduler.RESULT_SUCCESS) p.log("Android refused to start task #" + task);
    }

    @Override public boolean onStartJob(JobParameters params) {
        int task = params.getJobId() - IDS;
        WORKER.execute(() -> {
            Prefs p = new Prefs(this);
            try {
                // Checked again, because the switches may have changed while this was waiting. The task stays in the list.
                if (p.enabled() && !p.get(Prefs.PHONE).isEmpty() && new AndroidPhone(this, p).on(Phone.Part.TASKS)) {
                    Brain brain = p.brain(this);
                    String sms = brain.work(task);
                    // Sent even if Android has stopped this job meanwhile: the task is off the list by now, so nobody else would.
                    if (sms != null) SmsSender.send(this, p, p.get(Prefs.PHONE), sms, p.lastSim(), brain.forLog(sms));
                }
            } catch (RuntimeException e) {
                p.log("Task #" + task + " failed: " + e.getClass().getSimpleName());
            } finally {
                jobFinished(params, false);
            }
        });
        return true;
    }

    /** True: Android starts it again later. If the work was finished after all, there is nothing left to do then. */
    @Override public boolean onStopJob(JobParameters params) { return true; }
}
