package com.nomore.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.util.concurrent.TimeUnit

/** Atualiza as listas toda semana no Wi-Fi e confere a VPN de tempos em tempos. */
class MaintenanceJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (params.jobId == WATCHDOG) {
            if (Settings.armed && !BlockerVpnService.start(this)) BlockerVpnService.notifyInactive(this)
            return false
        }
        Thread {
            val updated = Blocklist.update(applicationContext)
            jobFinished(params, !updated)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        private const val UPDATE = 1
        private const val WATCHDOG = 2

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val service = ComponentName(context, MaintenanceJob::class.java)
            if (scheduler.getPendingJob(UPDATE) == null) {
                scheduler.schedule(
                    JobInfo.Builder(UPDATE, service)
                        .setPeriodic(TimeUnit.DAYS.toMillis(7))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                        .setPersisted(true)
                        .build(),
                )
            }
            if (scheduler.getPendingJob(WATCHDOG) == null) {
                scheduler.schedule(
                    JobInfo.Builder(WATCHDOG, service)
                        .setPeriodic(TimeUnit.MINUTES.toMillis(15))
                        .setPersisted(true)
                        .build(),
                )
            }
        }
    }
}
