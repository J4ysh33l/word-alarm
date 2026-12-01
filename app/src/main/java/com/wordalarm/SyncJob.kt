package com.wordalarm

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import android.util.Log
import com.wordalarm.audio.WordAudio
import com.wordalarm.evening.CoachReports
import com.wordalarm.evening.ScoringSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Network work, run when online: reviews alarm sentences and scores evening clips, and keeps audio ready for the
 * upcoming words (it only calls TTS when audio runs low, so about once a week). Runs daily, and
 * right away after a recording or a key change. Platform JobScheduler instead of WorkManager:
 * same constraints, no extra dependency.
 */
class SyncJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val force = params.extras.getBoolean(EXTRA_FORCE, false)
        running = scope.launch {
            val scoring = runCatching { ScoringSync.run(applicationContext) }
                .getOrElse { ScoringSync.Result.Done(0, listOf(it.toString()), retryLater = true) }
            val audio = runCatching { WordAudio.sync(applicationContext, force) }
                .getOrElse { WordAudio.SyncResult.Failed(listOf(it.toString()), retryLater = true) }
            val report = runCatching { CoachReports.run(applicationContext, force = false) }
                .getOrElse { CoachReports.Result.Failed(listOf(it.toString()), retryLater = true) }
            Log.i(TAG, "Scoring: $scoring; word audio: $audio; coach report: $report")
            val retry = (scoring is ScoringSync.Result.Done && scoring.retryLater) ||
                (audio is WordAudio.SyncResult.Failed && audio.retryLater) ||
                (report is CoachReports.Result.Failed && report.retryLater)
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true // constraints lost (e.g. network dropped): retry
    }

    companion object {
        private const val TAG = "SyncJob"
        private const val DAILY_ID = 1001
        private const val NOW_ID = 1002
        private const val EXTRA_FORCE = "force"

        private fun builder(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, SyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(TimeUnit.MINUTES.toMillis(30), JobInfo.BACKOFF_POLICY_EXPONENTIAL)

        /** Schedules the daily check once; safe to call on every app start. */
        fun ensureScheduled(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(DAILY_ID) != null) return
            js.schedule(builder(context, DAILY_ID).setPeriodic(TimeUnit.DAYS.toMillis(1)).setPersisted(true).build())
        }

        /** Runs as soon as there is a network. [forceAudio]: make audio for every upcoming word lacking it. */
        fun runNow(context: Context, forceAudio: Boolean = false) {
            val extras = PersistableBundle().apply { putBoolean(EXTRA_FORCE, forceAudio) }
            context.getSystemService(JobScheduler::class.java).schedule(builder(context, NOW_ID).setExtras(extras).build())
        }
    }
}
