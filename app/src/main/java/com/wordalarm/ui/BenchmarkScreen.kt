package com.wordalarm.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.system.Os
import android.system.OsConstants
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.ContextCompat
import com.wordalarm.PlaceholderWord
import com.wordalarm.WordAlarmApp
import com.wordalarm.speech.AudioRecorder
import com.wordalarm.speech.ModelKind
import com.wordalarm.speech.ModelStore
import com.wordalarm.speech.SpeechEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** Benchmark state lives in the app scope so a long run survives leaving the screen. */
object Benchmark {
    const val LONG_SECONDS = 60
    const val SHORT_MAX_SECONDS = 15

    enum class Clip(val fileName: String, val label: String) {
        LONG("bench_60s.wav", "60 s clip"),
        SHORT("bench_sentence.wav", "Short sentence"),
    }

    data class ClipResult(val clip: Clip, val audioSec: Double, val transcribeMs: Long, val text: String) {
        val rtf get() = transcribeMs / 1000.0 / audioSec
    }

    data class ModelResult(
        val kind: ModelKind,
        val loadMs: Long,
        val clips: List<ClipResult>,
        val baselineRssBytes: Long,
        val peakRssBytes: Long,
        val error: String? = null,
    )

    val recording = MutableStateFlow<Clip?>(null)
    val recordSeconds = MutableStateFlow(0f)
    val status = MutableStateFlow<String?>(null)
    val running = MutableStateFlow(false)
    val results = MutableStateFlow<List<ModelResult>>(emptyList())
    val clipsVersion = MutableStateFlow(0)

    private var recorder: AudioRecorder? = null

    fun clipFile(context: Context, clip: Clip) = File(File(context.filesDir, "bench"), clip.fileName)

    fun record(context: Context, clip: Clip) {
        if (recording.value != null || running.value) return
        val app = context.applicationContext as WordAlarmApp
        val rec = AudioRecorder().also { recorder = it }
        recording.value = clip
        recordSeconds.value = 0f
        app.appScope.launch(Dispatchers.IO) {
            try {
                val max = if (clip == Clip.LONG) LONG_SECONDS else SHORT_MAX_SECONDS
                val samples = rec.record(max) { sec, _ -> recordSeconds.value = sec }
                AudioRecorder.writeWav(clipFile(app, clip), samples)
                status.value = "Saved ${clip.label}: %.1f s".format(samples.size / SpeechEngine.SAMPLE_RATE.toDouble())
            } catch (t: Throwable) {
                status.value = "Recording failed: ${t.message}"
            } finally {
                recording.value = null
                recorder = null
                clipsVersion.value++
            }
        }
    }

    fun stopRecording() = recorder?.stop()

    fun run(context: Context) {
        if (running.value || recording.value != null) return
        val app = context.applicationContext as WordAlarmApp
        val store = ModelStore(app)
        running.value = true
        results.value = emptyList()
        app.appScope.launch(Dispatchers.Default) {
            try {
                val clips = Clip.entries.mapNotNull { clip ->
                    clipFile(app, clip).takeIf { it.exists() }?.let { clip to AudioRecorder.readWav(it) }
                }
                for (kind in store.completeModels()) {
                    results.value = results.value + runOne(store, kind, clips)
                }
                status.value = "Done"
            } finally {
                running.value = false
            }
        }
    }

    private suspend fun runOne(store: ModelStore, kind: ModelKind, clips: List<Pair<Clip, FloatArray>>): ModelResult {
        System.gc()
        delay(300)
        val baseline = currentRss()
        var peak = baseline
        val app = store
        val sampler = (kotlinx.coroutines.CoroutineScope(Dispatchers.IO)).launch {
            while (isActive) {
                peak = maxOf(peak, currentRss())
                delay(20)
            }
        }
        var loadMs = 0L
        val clipResults = mutableListOf<ClipResult>()
        var error: String? = null
        try {
            status.value = "Loading ${kind.label}…"
            val t0 = System.nanoTime()
            val engine = SpeechEngine.load(app, kind)
            loadMs = (System.nanoTime() - t0) / 1_000_000
            try {
                // Short sentence first: that matches the alarm (load, then one sentence).
                for ((clip, samples) in clips.sortedByDescending { it.first == Clip.SHORT }) {
                    status.value = "${kind.label}: transcribing ${clip.label}…"
                    val t1 = System.nanoTime()
                    val text = engine.transcribe(samples)
                    val ms = (System.nanoTime() - t1) / 1_000_000
                    clipResults += ClipResult(clip, samples.size / SpeechEngine.SAMPLE_RATE.toDouble(), ms, text)
                }
            } finally {
                engine.close()
            }
        } catch (t: Throwable) {
            error = t.message ?: t.toString()
        } finally {
            sampler.cancel()
            peak = maxOf(peak, currentRss())
        }
        return ModelResult(kind, loadMs, clipResults, baseline, peak, error)
    }

    /** Resident set size of this process, from /proc/self/statm (includes native/ONNX memory). */
    private fun currentRss(): Long = try {
        val pages = File("/proc/self/statm").readText().trim().split(" ")[1].toLong()
        pages * Os.sysconf(OsConstants._SC_PAGESIZE)
    } catch (_: Exception) {
        0L
    }

    fun report(results: List<ModelResult>): String = buildString {
        for (r in results) {
            appendLine("== ${r.kind.label}")
            if (r.error != null) appendLine("ERROR: ${r.error}")
            appendLine("Load: ${r.loadMs} ms")
            appendLine("Peak RSS: ${formatBytes(r.peakRssBytes)} (baseline ${formatBytes(r.baselineRssBytes)}, +${formatBytes(r.peakRssBytes - r.baselineRssBytes)})")
            for (c in r.clips) {
                appendLine("${c.clip.label}: audio %.1f s, transcribe %d ms, RTF %.3f".format(c.audioSec, c.transcribeMs, c.rtf))
                appendLine("  \"${c.text}\"")
            }
            appendLine()
        }
    }
}

@Composable
fun BenchmarkScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { ModelStore(context) }
    val recording by Benchmark.recording.collectAsState()
    val seconds by Benchmark.recordSeconds.collectAsState()
    val status by Benchmark.status.collectAsState()
    val running by Benchmark.running.collectAsState()
    val results by Benchmark.results.collectAsState()
    val clipsVersion by Benchmark.clipsVersion.collectAsState()
    val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val models = store.completeModels()

    ScreenScaffold(title = "Benchmark (debug)", onBack = onBack) {
        Text(
            "Record a 60-second clip (talk naturally) and one short alarm-style sentence. " +
                "Then run: each imported model is loaded and transcribes both clips.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text("Models: " + if (models.isEmpty()) "none imported" else models.joinToString { it.label })
        if (!micOk) Text("Microphone permission missing (see Setup).", color = MaterialTheme.colorScheme.error)

        for (clip in Benchmark.Clip.entries) {
            val f = Benchmark.clipFile(context, clip)
            val info = if (clipsVersion >= 0 && f.exists()) {
                "%.1f s saved".format((f.length() - 44) / 2.0 / SpeechEngine.SAMPLE_RATE)
            } else "not recorded"
            Text("${clip.label}: $info")
        }

        val rec = recording
        if (rec != null) {
            val max = if (rec == Benchmark.Clip.LONG) Benchmark.LONG_SECONDS else Benchmark.SHORT_MAX_SECONDS
            Text("Recording ${rec.label}: %.0f / %d s".format(seconds, max))
            LinearProgressIndicator(progress = { seconds / max }, Modifier.fillMaxWidth())
            Button(onClick = { Benchmark.stopRecording() }, Modifier.fillMaxWidth()) { Text("Stop") }
        } else {
            OutlinedButton(
                enabled = micOk && !running,
                onClick = { Benchmark.record(context, Benchmark.Clip.LONG) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Record 60 s clip") }
            OutlinedButton(
                enabled = micOk && !running,
                onClick = { Benchmark.record(context, Benchmark.Clip.SHORT) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Record short sentence (e.g. use \"${PlaceholderWord.WORD}\")") }
        }

        Button(
            enabled = !running && rec == null && models.isNotEmpty() &&
                Benchmark.Clip.entries.any { Benchmark.clipFile(context, it).exists() },
            onClick = { Benchmark.run(context) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (running) "Running…" else "Run benchmark") }
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        status?.let { Text(it) }

        if (results.isNotEmpty()) {
            HorizontalDivider()
            Text("Results (long-press to copy)", style = MaterialTheme.typography.titleMedium)
            SelectionContainer {
                Text(Benchmark.report(results), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "RTF = transcription time ÷ audio length (below 1 is faster than real time). " +
                    "Peak RSS is sampled every 20 ms during load and transcription.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
