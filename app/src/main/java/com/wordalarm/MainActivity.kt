package com.wordalarm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import com.wordalarm.alarm.AlarmActivity
import com.wordalarm.alarm.AlarmService
import com.wordalarm.ui.AppTheme
import com.wordalarm.ui.BenchmarkScreen
import com.wordalarm.ui.HomeScreen
import com.wordalarm.ui.ImportScreen
import com.wordalarm.ui.OnboardingScreen
import com.wordalarm.ui.SettingsScreen

enum class Screen { HOME, ONBOARDING, SETTINGS, IMPORT, BENCHMARK }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
                    val back = { screen = Screen.HOME }
                    BackHandler(enabled = screen != Screen.HOME) { back() }
                    when (screen) {
                        Screen.HOME -> HomeScreen(onNavigate = { screen = it })
                        Screen.ONBOARDING -> OnboardingScreen(onBack = back)
                        Screen.SETTINGS -> SettingsScreen(onBack = back)
                        Screen.IMPORT -> ImportScreen(onBack = back)
                        Screen.BENCHMARK -> BenchmarkScreen(onBack = back)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // If the alarm is ringing, opening the app leads straight back to the alarm.
        if (AlarmService.ringing.value) startActivity(AlarmActivity.intent(this))
    }
}
