package com.wordalarm.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wordalarm.data.ApiCall
import com.wordalarm.data.ApiLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Every model API call of the last 7 or 30 days: totals, per purpose and model, each call, and CSV export. */
@Composable
fun TokensScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var days by rememberSaveable { mutableIntStateOf(7) }
    var note by remember { mutableStateOf<String?>(null) }
    val calls by produceState<List<ApiCall>?>(null, days) {
        value = withContext(Dispatchers.IO) { ApiLog.since(context, System.currentTimeMillis() - days * 86_400_000L) }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val list = calls
        if (uri == null || list == null) return@rememberLauncherForActivityResult
        scope.launch {
            note = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)!!.use { it.write(ApiLog.csv(list).toByteArray()) }
                    "Exported ${list.size} calls."
                }.getOrElse { "Export failed: ${it.message}" }
            }
        }
    }

    ScreenScaffold(title = "Token usage", onBack = onBack) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(7, 30).forEachIndexed { i, d ->
                SegmentedButton(
                    selected = days == d,
                    onClick = { days = d },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                ) { Text("Past $d days") }
            }
        }
        val list = calls ?: run { Text("Loading…", color = c.onSurfaceVariant); return@ScreenScaffold }
        if (list.isEmpty()) {
            Group { Text("No model API calls in the past $days days. Calls are logged from this version on.", color = c.onSurfaceVariant) }
            return@ScreenScaffold
        }

        val ok = list.filter { it.error == null }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("%,d".format(list.sumOf { it.totalTokens }), "tokens", c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f))
            Tile("${list.size}", plural(list.size, "call").substringAfter(' ') + " · ${list.size - ok.size} failed", c.secondaryContainer, c.onSecondaryContainer, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile(avg(ok), "average time (successful)", c.surfaceContainerHigh, c.onSurface, Modifier.weight(1f))
            Tile(secs(list.maxOf { it.ms }), "slowest call", c.surfaceContainerHigh, c.onSurface, Modifier.weight(1f))
        }

        Breakdown("By purpose", list) { it.purpose }
        Breakdown("By model", list) { it.model }

        FilledTonalButton(
            onClick = { export.launch("word-alarm-tokens-${days}d-${LocalDate.now()}.csv") },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Icon(AppIcons.Copy, null, Modifier.size(18.dp))
            Text("Export past $days days as CSV", Modifier.padding(start = 8.dp))
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }

        SectionTitle("Calls")
        val fmt = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm:ss")
        Group(spacing = 0.dp, padding = 0.dp) {
            list.forEachIndexed { i, call ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = c.outlineVariant)
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(call.purpose.replaceFirstChar(Char::uppercase), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text(secs(call.ms), style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        Instant.ofEpochMilli(call.at).atZone(ZoneId.systemDefault()).format(fmt) + " · " + call.model,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                    )
                    Text(
                        "%,d tokens · in %,d · out %,d · thinking %,d".format(call.totalTokens, call.promptTokens, call.outputTokens, call.thoughtTokens),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    call.error?.let { Text("HTTP ${call.http}: $it", style = MaterialTheme.typography.bodySmall, color = c.error) }
                }
            }
        }
    }
}

@Composable
private fun Breakdown(title: String, list: List<ApiCall>, key: (ApiCall) -> String) {
    SectionTitle(title)
    Group(spacing = 12.dp) {
        list.groupBy(key).entries.sortedByDescending { e -> e.value.sumOf { it.totalTokens } }.forEach { (name, calls) ->
            val ok = calls.filter { it.error == null }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (name.startsWith("gemini")) name else name.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleSmall)
                    Text(
                        plural(calls.size, "call") + (if (ok.size < calls.size) ", ${calls.size - ok.size} failed" else "") +
                            " · avg " + avg(ok),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("%,d".format(calls.sumOf { it.totalTokens }), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun Tile(value: String, label: String, container: Color, content: Color, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = container, contentColor = content) {
        Column(Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

/** Average time of successful calls, or a dash when none succeeded. */
private fun avg(ok: List<ApiCall>) = if (ok.isEmpty()) "—" else secs(ok.map { it.ms }.average().toLong())

private fun secs(ms: Long) = if (ms < 1000) "$ms ms" else "%.1f s".format(ms / 1000.0)
