package com.aminio.iranposttracker;

import android.app.job.*;
import android.content.ComponentName;
import android.content.Context;
import java.util.Calendar;

/** Wall-clock hourly checks; manual tracking never changes this schedule. */
public class HourlyJob extends JobService {
    private static final int JOB_ID=1;
    static void schedule(Context context,boolean replace) {
        JobScheduler scheduler=(JobScheduler)context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if(!replace) for(JobInfo job:scheduler.getAllPendingJobs()) if(job.getId()==JOB_ID)return;
        Calendar next=Calendar.getInstance(); next.set(Calendar.MINUTE,0); next.set(Calendar.SECOND,0); next.set(Calendar.MILLISECOND,0); next.add(Calendar.HOUR_OF_DAY,1);
        long wait=Math.max(1000L,next.getTimeInMillis()-System.currentTimeMillis());
        JobInfo.Builder b=new JobInfo.Builder(JOB_ID,new ComponentName(context,HourlyJob.class))
                .setMinimumLatency(wait).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true);
        if(android.os.Build.VERSION.SDK_INT>=24)b.setOverrideDeadline(wait+5*60*1000L);
        scheduler.schedule(b.build());
    }
    /** Stop the hourly chain entirely (used when no parcel still needs tracking). */
    static void cancel(Context context) {
        JobScheduler scheduler=(JobScheduler)context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if(scheduler!=null) scheduler.cancel(JOB_ID);
    }
    @Override public boolean onStartJob(JobParameters params) {
        new Thread(()->{
            try { Tracker.checkAll(getApplicationContext(),true); }
            finally {
                jobFinished(params,false);
                // Resume only if some parcel is still trackable; otherwise the chain stops until a
                // new (non-terminal) parcel is added.
                if (new Store(this).hasTrackable()) schedule(this,true); else cancel(this);
            }
        },"iran-post-hourly").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) { return true; }
}
