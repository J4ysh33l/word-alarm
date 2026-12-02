package com.wordalarm

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.wordalarm.alarm.AlarmActivity
import com.wordalarm.alarm.AlarmService
import com.wordalarm.evening.EveningScreen
import com.wordalarm.ui.AppTheme
import com.wordalarm.ui.GlossaryScreen
import com.wordalarm.ui.HistoryScreen
import com.wordalarm.ui.LocalOpenGlossary
import com.wordalarm.ui.HomeScreen
import com.wordalarm.ui.OnboardingScreen
import com.wordalarm.ui.ResultScreen
import com.wordalarm.ui.SettingsScreen
import com.wordalarm.ui.TokensScreen
import java.time.LocalDate

enum class Screen { HOME, ONBOARDING, SETTINGS, EVENING, RESULT, HISTORY, GLOSSARY, TOKENS }

class MainActivity : ComponentActivity() {
    // Set by the evening reminder notification.
    private var openEvening by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openEvening = intent.getBooleanExtra(EXTRA_OPEN_EVENING, false)
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
                    // The keyboard outlives a focused field that leaves the screen, so hide it on every move.
                    val keyboard = LocalSoftwareKeyboardController.current
                    val focus = LocalFocusManager.current
                    LaunchedEffect(screen) { focus.clearFocus(); keyboard?.hide() }
                    var resultDay by rememberSaveable { mutableStateOf("") }
                    var resultBack by rememberSaveable { mutableStateOf(Screen.HOME) }
                    if (openEvening) {
                        screen = Screen.EVENING
                        openEvening = false
                    }
                    val home = { screen = Screen.HOME }
                    val openResult = { day: LocalDate, from: Screen -> resultDay = day.toString(); resultBack = from; screen = Screen.RESULT }
                    var glossaryBack by rememberSaveable { mutableStateOf(Screen.HOME) }
                    var glossaryFocus by rememberSaveable { mutableStateOf<String?>(null) }
                    val openGlossary = { term: String? -> glossaryFocus = term; glossaryBack = screen; screen = Screen.GLOSSARY }
                    BackHandler(enabled = screen != Screen.HOME) {
                        screen = when (screen) {
                            Screen.RESULT -> resultBack
                            Screen.GLOSSARY -> glossaryBack
                            Screen.TOKENS -> Screen.SETTINGS
                            else -> Screen.HOME
                        }
                    }
                    CompositionLocalProvider(LocalOpenGlossary provides openGlossary) {
                        // Home and Progress are one swipeable pair; every other screen fades and slides in.
                        AnimatedContent(
                            targetState = screen,
                            contentKey = { if (it == Screen.HOME || it == Screen.HISTORY) Screen.HOME else it },
                            transitionSpec = {
                                (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 10 }) togetherWith fadeOut(tween(150))
                            },
                            label = "screens",
                        ) { target ->
                        when (target) {
                            Screen.HOME, Screen.HISTORY -> {
                                // Instagram-style: the page follows the finger, and the icons/back animate the same slide.
                                val pager = rememberPagerState(initialPage = if (screen == Screen.HISTORY) 1 else 0) { 2 }
                                LaunchedEffect(screen) {
                                    val page = if (screen == Screen.HISTORY) 1 else 0
                                    if (screen == Screen.HOME || screen == Screen.HISTORY) pager.animateScrollToPage(page)
                                }
                                LaunchedEffect(pager.settledPage) {
                                    if (screen == Screen.HOME || screen == Screen.HISTORY) screen = if (pager.settledPage == 1) Screen.HISTORY else Screen.HOME
                                }
                                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                                    if (page == 0) HomeScreen(onNavigate = { screen = it }, onOpenResult = { openResult(it, Screen.HOME) })
                                    else HistoryScreen(onBack = home, onOpen = { openResult(it, Screen.HISTORY) })
                                }
                            }
                            Screen.ONBOARDING -> OnboardingScreen(onBack = home, onOpenSettings = { screen = Screen.SETTINGS })
                            Screen.SETTINGS -> SettingsScreen(onBack = home, onOpenSetup = { screen = Screen.ONBOARDING }, onOpenTokens = { screen = Screen.TOKENS })
                            Screen.EVENING -> EveningScreen(onBack = home, onResult = { openResult(it, Screen.HOME) })
                            Screen.RESULT -> ResultScreen(LocalDate.parse(resultDay), onBack = { screen = resultBack }, onPractice = { screen = Screen.EVENING })
                            Screen.TOKENS -> TokensScreen(onBack = { screen = Screen.SETTINGS })
                            Screen.GLOSSARY -> GlossaryScreen(onBack = { screen = glossaryBack }, focus = glossaryFocus)
                        }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_EVENING, false)) openEvening = true
    }

    override fun onResume() {
        super.onResume()
        // If the alarm is ringing, opening the app leads straight back to the alarm.
        if (AlarmService.ringing.value) startActivity(AlarmActivity.intent(this))
    }

    companion object {
        const val EXTRA_OPEN_EVENING = "open_evening"
    }
}
