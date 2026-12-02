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
import com.wordalarm.evening.PerfectVoice
import com.wordalarm.evening.ScoringSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Network work, run when online: reviews alarm sentences, scores evening clips, makes requested perfect
 * versions, and keeps audio ready for the
 * upcoming words (it only calls TTS when audio runs low, so about once a week). Runs daily, and
 * right away after a recording or a key change. Platform JobScheduler instead of WorkManager:
 * same constraints, no extra dependency.
 */
class SyncJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        var force = params.extras.getBoolean(EXTRA_FORCE, false)
        busy = true
        running = scope.launch {
            var retry: Boolean
            do {
                again = false
                val scoring = runCatching { ScoringSync.run(applicationContext) }
                    .getOrElse { ScoringSync.Result.Done(0, listOf(it.toString()), retryLater = true) }
                runCatching { PerfectVoice.runPending(applicationContext) } // errors are kept per day for the Result screen
                val audio = runCatching { WordAudio.sync(applicationContext, force) }
                    .getOrElse { WordAudio.SyncResult.Failed(listOf(it.toString()), retryLater = true) }
                val report = runCatching { CoachReports.run(applicationContext, force = false) }
                    .getOrElse { CoachReports.Result.Failed(listOf(it.toString()), retryLater = true) }
                Log.i(TAG, "Scoring: $scoring; word audio: $audio; coach report: $report")
                retry = (scoring is ScoringSync.Result.Done && scoring.retryLater) ||
                    (audio is WordAudio.SyncResult.Failed && audio.retryLater) ||
                    (report is CoachReports.Result.Failed && report.retryLater)
                force = againForce.also { againForce = false }
            } while (again) // runNow came in while this was running: go round once more
            busy = false
            jobFinished(params, retry)
            if (again) runNow(applicationContext, againForce) // it came in just as the loop ended
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        busy = false
        running?.cancel()
        return true // constraints lost (e.g. network dropped): retry
    }

    companion object {
        private const val TAG = "SyncJob"
        private const val DAILY_ID = 1001
        private const val NOW_ID = 1002
        private const val EXTRA_FORCE = "force"
        // shortcut: in-process flags, so a NOW job from a previous process isn't seen as busy; harmless, it just reschedules.
        @Volatile private var busy = false
        @Volatile private var again = false
        @Volatile private var againForce = false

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
            // Rescheduling a running job cancels it (and backs off 30 min), so ask the running one to go again.
            if (busy) {
                againForce = againForce || forceAudio
                again = true
                return
            }
            val extras = PersistableBundle().apply { putBoolean(EXTRA_FORCE, forceAudio) }
            val js = context.getSystemService(JobScheduler::class.java)
            // Expedited: starts within seconds instead of whenever the scheduler gets round to it.
            // Falls back to a normal job when the app's expedited quota is used up.
            val urgent = runCatching { js.schedule(builder(context, NOW_ID).setExtras(extras).setExpedited(true).build()) }
                .getOrDefault(JobScheduler.RESULT_FAILURE)
            if (urgent != JobScheduler.RESULT_SUCCESS) js.schedule(builder(context, NOW_ID).setExtras(extras).build())
        }
    }
}
