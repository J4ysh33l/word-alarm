package com.wordalarm.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wordalarm.speech.OnDeviceRecognizer

data class PermissionStatus(
    val mic: Boolean,
    val notifications: Boolean,
    val fullScreenIntent: Boolean,
    val exactAlarm: Boolean,
    val batteryExempt: Boolean,
) {
    val allOk get() = mic && notifications && fullScreenIntent && exactAlarm && batteryExempt
}

fun readPermissionStatus(context: Context): PermissionStatus {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val nm = context.getSystemService(NotificationManager::class.java)
    val fsi = if (Build.VERSION.SDK_INT >= 34) nm.canUseFullScreenIntent() else true
    val notif = granted(Manifest.permission.POST_NOTIFICATIONS)
    return PermissionStatus(
        mic = granted(Manifest.permission.RECORD_AUDIO),
        notifications = notif,
        fullScreenIntent = fsi,
        exactAlarm = context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
        batteryExempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
    )
}

/** Permission status that refreshes every time the screen resumes (e.g. back from Settings). */
@Composable
fun rememberPermissionStatus(): PermissionStatus {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    return remember(tick) { readPermissionStatus(context) }
}

@SuppressLint("BatteryLife")
@Composable
fun OnboardingScreen(onBack: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val onResume = rememberPermissionStatus()
    val status = remember(onResume, refresh) { readPermissionStatus(context) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh++
    }
    val pkgUri = Uri.parse("package:${context.packageName}")
    var speechStatus by remember { mutableStateOf<String?>(null) }

    ScreenScaffold(title = "Setup & permissions", onBack = onBack) {
        Text(
            "Grant everything below so the alarm can ring on the lock screen and hear you.",
            Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Group(spacing = 0.dp, padding = 8.dp) {

        Row(
            "Microphone and notifications",
            status.mic && status.notifications,
            "Needed to hear your sentence and show the alarm.",
        ) {
            launcher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
        }

        Row(
            "Full-screen alarm",
            status.fullScreenIntent,
            "Lets the alarm take over the lock screen. Android 14+ may need you to switch this on.",
        ) {
            val intent = if (Build.VERSION.SDK_INT >= 34) {
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkgUri)
            } else {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            context.startActivity(intent)
        }

        Row(
            "Exact alarms",
            status.exactAlarm,
            "Granted automatically through USE_EXACT_ALARM.",
            action = null,
        )

        Row(
            "Ignore battery optimisation",
            status.batteryExempt,
            "Stops Motorola's battery saver from delaying or killing the alarm.",
        ) {
            context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri))
        }

        val hasKey by remember { com.wordalarm.data.Prefs(context).hasGeminiKey }.collectAsState(initial = false)
        Row(
            "Gemini API key",
            hasKey,
            "Needed for evening scoring and word audio (not for the alarm). It's entered inside this app, in Settings.",
            action = onOpenSettings,
        )
        }

        SectionTitle("Offline speech")
        Group {
            Text(
                speechStatus ?: "The alarm uses Android's on-device recognizer. Check that your language is downloaded.",
                style = MaterialTheme.typography.bodyMedium,
            )
            FilledTonalButton(
                onClick = { OnDeviceRecognizer.checkLanguage(context) { speechStatus = it } },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Check / download offline speech") }
        }

        OutlinedButton(
            onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Open Android app info") }

        Text(
            "Motorola tip: also check Settings → Battery → App battery usage → Word Alarm → Unrestricted.",
            Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Row(title: String, ok: Boolean, detail: String, action: (() -> Unit)?) {
    val c = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = if (ok) "Done" else "Needs attention",
            tint = if (ok) c.primary else c.error,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        if (action != null && !ok) FilledTonalButton(onClick = action) { Text("Fix") }
    }
}
