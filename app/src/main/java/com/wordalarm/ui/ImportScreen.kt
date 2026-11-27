package com.wordalarm.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.wordalarm.WordAlarmApp
import com.wordalarm.speech.ModelKind
import com.wordalarm.speech.ModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** One import at a time, run in the app scope so leaving the screen does not cancel a 650 MB copy. */
object ModelImporter {
    data class Progress(val kind: ModelKind, val file: String, val copied: Long, val total: Long?)

    val progress = MutableStateFlow<Progress?>(null)
    val message = MutableStateFlow<String?>(null)
    /** Bumped after every import or delete so the screen re-reads file status. */
    val version = MutableStateFlow(0)

    fun start(context: Context, uri: Uri, kind: ModelKind, file: String) {
        if (progress.value != null) return
        val app = context.applicationContext as WordAlarmApp
        val store = ModelStore(app)
        progress.value = Progress(kind, file, 0, store.size(uri))
        app.appScope.launch(Dispatchers.IO) {
            try {
                val picked = store.displayName(uri)
                store.import(uri, kind, file) { copied, total -> progress.value = Progress(kind, file, copied, total) }
                message.value = "Imported $file" +
                    (if (picked != null && picked != file) " (picked file was named \"$picked\")" else "")
            } catch (t: Throwable) {
                message.value = "Import of $file failed: ${t.message}"
            } finally {
                progress.value = null
                version.value++
            }
        }
    }
}

@Composable
fun ImportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { ModelStore(context) }
    val progress by ModelImporter.progress.collectAsState()
    val message by ModelImporter.message.collectAsState()
    val version by ModelImporter.version.collectAsState()
    var pending by remember { mutableStateOf<Pair<ModelKind, String>?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pending
        pending = null
        if (uri != null && target != null) ModelImporter.start(context, uri, target.first, target.second)
    }

    ScreenScaffold(title = "Import model", onBack = onBack) {
        Text(
            "Download the files on the phone (see README for links), then pick each one here. " +
                "Files are copied into private app storage; you can delete the downloads afterwards.",
            style = MaterialTheme.typography.bodyMedium,
        )
        progress?.let { p ->
            Text("Copying ${p.file}: ${formatBytes(p.copied)}" + (p.total?.let { " of ${formatBytes(it)}" } ?: ""))
            if (p.total != null && p.total > 0) {
                LinearProgressIndicator(progress = { p.copied.toFloat() / p.total }, Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        message?.let { Text(it) }

        for (kind in ModelKind.entries) {
            HorizontalDivider()
            // `version` is read so this block recomposes after each import.
            val complete = version >= 0 && store.isComplete(kind)
            Text(
                kind.label + if (complete) " — ready" else " — incomplete",
                style = MaterialTheme.typography.titleMedium,
                color = if (complete) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            for (file in kind.files) {
                val f = store.file(kind, file)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(file)
                        Text(
                            if (store.has(kind, file)) "✓ ${formatBytes(f.length())}" else "missing",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        enabled = progress == null,
                        onClick = {
                            pending = kind to file
                            picker.launch(arrayOf("*/*"))
                        },
                    ) { Text(if (store.has(kind, file)) "Replace" else "Pick") }
                }
            }
            OutlinedButton(
                enabled = progress == null,
                onClick = { store.delete(kind); ModelImporter.version.value++ },
            ) { Text("Delete ${kind.name.lowercase()} files") }
        }
    }
}
