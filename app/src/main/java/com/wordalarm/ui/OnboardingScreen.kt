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
import androidx.compose.foundation.layout.Column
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
    val notif = if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.POST_NOTIFICATIONS) else nm.areNotificationsEnabled()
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
fun OnboardingScreen(onBack: () -> Unit) {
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
        Text("Grant everything below so the alarm can ring on the lock screen and hear you.")

        Row(
            "Microphone and notifications",
            status.mic && status.notifications,
            "Needed to hear your sentence and show the alarm.",
        ) {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            launcher.launch(perms.toTypedArray())
        }

        Column {
            Text("Offline speech", style = MaterialTheme.typography.titleMedium)
            Text(
                speechStatus ?: "The alarm uses Android's on-device recognizer. Check that your language is downloaded.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = { OnDeviceRecognizer.checkLanguage(context) { speechStatus = it } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Check / download offline speech") }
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
            "Needed for evening scoring and word audio (not for the alarm). Add it under Settings → Gemini.",
            action = null,
        )

        Button(
            onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Open app settings") }

        Text(
            "Motorola tip: also check Settings → Battery → App battery usage → Word Alarm → Unrestricted.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Row(title: String, ok: Boolean, detail: String, action: (() -> Unit)?) {
    Column {
        Text(
            (if (ok) "✓ " else "✗ ") + title,
            style = MaterialTheme.typography.titleMedium,
            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Text(detail, style = MaterialTheme.typography.bodyMedium)
        if (action != null && !ok) {
            Button(onClick = action, modifier = Modifier.fillMaxWidth()) { Text("Fix") }
        }
    }
}
