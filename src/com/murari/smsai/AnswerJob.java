package com.murari.smsai;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Does the slow part (internet) outside the SMS receiver. Waits for a connection if there is none. */
public final class AnswerJob extends JobService {
    private static final long TOO_OLD_MS = 60 * 60 * 1000L;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();   // one at a time keeps the conversation in order
    private static final Map<Integer, JobParameters> ACTIVE = new ConcurrentHashMap<>();   // a job Android stopped is no longer here

    /** fromCall: the request was handed over in a voice call, not texted. */
    static void enqueue(Context c, String text, int sim, boolean fromCall) {
        Prefs p = new Prefs(c);
        PersistableBundle x = new PersistableBundle();
        x.putString("text", text);
        x.putInt("sim", sim);
        x.putLong("at", System.currentTimeMillis());
        x.putBoolean("call", fromCall);
        JobScheduler js = c.getSystemService(JobScheduler.class);
        int id = p.nextId();
        int result = JobScheduler.RESULT_FAILURE;
        if (Build.VERSION.SDK_INT >= 31) result = js.schedule(job(c, id, x).setExpedited(true).build());
        if (result != JobScheduler.RESULT_SUCCESS) result = js.schedule(job(c, id, x).build());
        if (result != JobScheduler.RESULT_SUCCESS) p.log("Android refused to start the answer job");
    }

    private static JobInfo.Builder job(Context c, int id, PersistableBundle x) {
        return new JobInfo.Builder(id, new ComponentName(c, AnswerJob.class))
                .setExtras(x).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
    }

    @Override public boolean onStartJob(JobParameters params) {
        final int id = params.getJobId();
        ACTIVE.put(id, params);
        WORKER.execute(() -> {
            Prefs p = new Prefs(this);
            try {
                PersistableBundle x = params.getExtras();
                if (ACTIVE.get(id) != params) return;
                if (!p.enabled()) {
                    p.log("Switched off, so not answered");
                } else if (System.currentTimeMillis() - x.getLong("at") > TOO_OLD_MS) {
                    p.log("Skipped a question that waited over an hour for internet");
                } else {
                    Brain brain = p.brain(this);
                    String answer = x.getBoolean("call") ? brain.replyToCall(x.getString("text")) : brain.reply(x.getString("text"));
                    if (ACTIVE.get(id) != params) return;   // Android will run it again
                    SmsSender.send(this, p, p.get(Prefs.PHONE), answer, x.getInt("sim", -1), brain.forLog(answer));
                }
            } catch (Exception e) {
                p.log("Could not answer: " + e.getClass().getSimpleName());
            } finally {
                if (ACTIVE.remove(id, params)) jobFinished(params, false);
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        ACTIVE.remove(params.getJobId());
        return true;
    }
}
