package com.wordalarm.audio

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Daily check (network required) that keeps audio ready for the upcoming words. It only calls
 * Gemini when audio is running low, so in practice that is about once a week. Platform
 * JobScheduler instead of WorkManager: same constraints, no extra dependency.
 */
class WordAudioJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val force = params.extras.getBoolean(EXTRA_FORCE, false)
        running = scope.launch {
            val result = runCatching { WordAudio.sync(applicationContext, force) }
                .getOrElse { WordAudio.SyncResult.Failed(listOf(it.toString()), retryLater = true) }
            Log.i(TAG, "Word audio: $result")
            jobFinished(params, result is WordAudio.SyncResult.Failed && result.retryLater)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true // constraints lost (e.g. network dropped): retry
    }

    companion object {
        private const val TAG = "WordAudioJob"
        private const val DAILY_ID = 1001
        private const val NOW_ID = 1002
        private const val EXTRA_FORCE = "force"

        private fun builder(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, WordAudioJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(TimeUnit.MINUTES.toMillis(30), JobInfo.BACKOFF_POLICY_EXPONENTIAL)

        /** Schedules the daily check once; safe to call on every app start. */
        fun ensureScheduled(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(DAILY_ID) != null) return
            js.schedule(builder(context, DAILY_ID).setPeriodic(TimeUnit.DAYS.toMillis(1)).setPersisted(true).build())
        }

        /** Makes audio for every upcoming word that lacks it, as soon as there is a network. */
        fun runNow(context: Context) {
            val extras = PersistableBundle().apply { putBoolean(EXTRA_FORCE, true) }
            context.getSystemService(JobScheduler::class.java).schedule(builder(context, NOW_ID).setExtras(extras).build())
        }
    }
}
