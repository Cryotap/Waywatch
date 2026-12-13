package app.waywatch

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

class CheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!Checker.inWindow(Store(this))) return false
        thread {
            try {
                Checker.check(applicationContext)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        private const val ID = 1

        /** (Re)schedules only when something changed, so the timer isn't reset on every launch. */
        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            val store = Store(context)
            if (store.watches().none { it.enabled }) {
                jobs.cancel(ID)
                return
            }
            val period = Checker.minutes(store) * 60_000L
            if (jobs.getPendingJob(ID)?.intervalMillis == period) return
            jobs.schedule(JobInfo.Builder(ID, ComponentName(context, CheckJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(period)
                .setPersisted(true)
                .build())
        }
    }
}
