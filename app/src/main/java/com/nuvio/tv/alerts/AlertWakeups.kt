package com.nuvio.tv.alerts

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import com.nuvio.tv.core.util.hasPendingJob
import com.nuvio.tv.core.util.scheduleSafely
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The alarm for the next notification due; also sets the alarms again after a restart or an update of the app. */
class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!AlertStore.now(context).on) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Android allows a receiver about a minute.
                withTimeoutOrNull(50_000) { PhoneAlerts.tick(context) }
            } catch (e: Exception) {
                Log.w("PhoneAlerts", "the alarm failed", e)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }

    companion object {
        const val ACTION_DUE = "com.nuvio.tv.alerts.DUE"
    }
}

/** Looks for new episodes, videos and games every few hours, when Android finds a good moment and there is a connection. */
class AlertCheckJob : JobService() {
    private var work: CoroutineScope? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work?.cancel()
        work = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope ->
            scope.launch {
                try {
                    PhoneAlerts.check(applicationContext)
                } catch (e: Exception) {
                    Log.w("PhoneAlerts", "the check failed", e)
                } finally {
                    jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val EVERY_FEW_HOURS = 10_120
        private const val SOON = 10_121
        private const val PERIOD_MS = 3 * 60 * 60_000L

        private fun jobs(context: Context) = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        private fun job(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, AlertCheckJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

        /** Kept through a restart of the phone. */
        fun keepChecking(context: Context) {
            if (!jobs(context).hasPendingJob(EVERY_FEW_HOURS)) jobs(context).scheduleSafely(job(context, EVERY_FEW_HOURS).setPeriodic(PERIOD_MS).setPersisted(true).build())
        }

        fun checkSoon(context: Context) {
            jobs(context).scheduleSafely(job(context, SOON).setMinimumLatency(2_000).setOverrideDeadline(60_000).build())
        }

        fun stop(context: Context) {
            jobs(context).cancel(EVERY_FEW_HOURS)
            jobs(context).cancel(SOON)
        }
    }
}
