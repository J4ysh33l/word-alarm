# Word Alarm

Personal Android app for vocabulary and speaking practice, enforced by a morning alarm. The full design is in [`SPEC.md`](SPEC.md) and the build plan in [`CHECKLIST.md`](CHECKLIST.md).

## Status: CHECKLIST steps 1–3 done (alarm, word list, Gemini plumbing, word audio)

This first slice proves the riskiest parts on the real phone:

- A daily alarm set with `AlarmManager.setAlarmClock`, re-armed after reboot, app update and clock changes.
- When it rings, a full-screen activity takes over the lock screen and a foreground service (types `mediaPlayback` + `microphone`) plays the alarm sound at full alarm volume. There is no snooze, and Back does nothing.
- The alarm stops only when you **say** a sentence that contains yesterday's word and has at least 6 words. Inflections count (`-s`, `-es`, `-ed`, `-ing`, `y→ies/ied`, silent-e drop, doubled consonant, possessive).
- After 3 failed spoken attempts a text box appears, and the typed sentence is checked with the same rule.
- **Emergency dismiss** is always visible. After a confirmation it stops the alarm and sets a `streak_broken` flag (DataStore).
- Speech-to-text uses **Android's on-device recognizer**, fed the audio the app recorded, so nothing leaves the phone and nothing has to be downloaded into the app. If the phone has no on-device recognizer or it fails, the alarm goes straight to the typed sentence, so it always works.
- The alarm sentence is saved as `files/recordings/alarm-<date>.wav` for the evening Gemini feedback.
- A bundled 2,703-word list gives a new word each day (see `dataset/`), with a ▶ button that plays Gemini-made audio of the word and its example sentence (Android text-to-speech until that audio exists).
- **Settings → Gemini**: save, test or remove your API key (encrypted with Android Keystore). Word audio for the next 7 words is made in one TTS call about once a week.

Not built yet: evening session, scoring, gamification, per-weekday schedules. See `CHECKLIST.md`.

## Build

Requirements: JDK 17+ and the Android SDK (platform `android-37.2`, build-tools 37).

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. It needs Android 13 or newer.

| Component | Version |
|---|---|
| Android Gradle Plugin / Gradle | 9.5.3 / 9.9.3 |
| Kotlin / Compose BOM | 2.4.21 / 2026.11.01 |
| minSdk / targetSdk / compileSdk | 33 / 37 / 37.2 |

## Install on the phone

1. On the phone: **Settings → About phone →** tap **Build number** 7 times to enable Developer options. Then **Settings → System → Developer options → USB debugging** on.
2. Connect the phone by USB, accept the "Allow USB debugging" prompt, then run:

   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

   Without a computer: copy `app-debug.apk` to the phone, open it from the Files app, and allow "Install unknown apps" for that app when asked.
3. Open Word Alarm → **Setup & permissions** and fix every red item: microphone + notifications, full-screen alarm, battery optimisation. On Motorola, also set **Settings → Battery → App battery usage → Word Alarm → Unrestricted** (wording varies by build).
   Then tap **Check / download offline speech** under *Offline speech* until it says ready.
4. **Settings** → pick a time, switch the alarm on, Save. Use **Ring a test alarm in 30 seconds** and lock the phone to try the lock-screen takeover.

## Code map

| Path | What |
|---|---|
| `rule/SentenceRule.kt` | Pass/fail rule (pure Kotlin, unit-tested in `src/test`) |
| `alarm/AlarmScheduler.kt` | `setAlarmClock` arming and next-trigger maths |
| `alarm/AlarmReceiver.kt`, `alarm/BootReceiver.kt` | Fire → start service and re-arm; re-arm after boot |
| `alarm/AlarmService.kt` | Foreground service: sound, vibration, wake lock, mic type upgrade |
| `alarm/AlarmActivity.kt`, `alarm/AlarmViewModel.kt` | Lock-screen UI, recording, transcription, escape paths |
| `speech/OnDeviceRecognizer.kt` | Android on-device `SpeechRecognizer` fed our recorded audio; language check/download |
| `speech/AudioRecorder.kt` | 16 kHz mono capture, WAV read/write |
| `ui/*` | Home, onboarding, settings screens |
| `data/Prefs.kt` | DataStore: alarm time, `streak_broken`, encrypted Gemini key |
| `data/SecretBox.kt` | AES-GCM with an Android Keystore key (for the Gemini key) |
| `gemini/GeminiClient.kt` | `generateContent` over HTTPS, model lists, fall-through |
| `gemini/Scoring.kt` | Evening scoring request, response schema and validation |
| `gemini/WordAudioTts.kt` | Weekly TTS request and audio decoding |
| `audio/SilenceSplitter.kt` | Splits one TTS recording into per-word clips (unit-tested) |
| `audio/OpusWriter.kt` | PCM → Ogg Opus with `MediaCodec` |
| `audio/WordAudio.kt`, `audio/WordAudioJob.kt` | Word audio files, the sync logic and its daily job |
| `ui/WordPlayer.kt` | Plays word audio, falls back to Android text-to-speech |
| `data/WordRepository.kt` | Bundled `words.db` + `progress.db` (word of the day) |
