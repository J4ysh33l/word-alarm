# Word Alarm

Personal, offline Android app for vocabulary and speaking practice, enforced by a morning alarm. The full design is in [`SPEC.md`](SPEC.md).

## Status: slice 1 (alarm + offline speech check)

This first slice proves the riskiest parts on the real phone:

- A daily alarm set with `AlarmManager.setAlarmClock`, re-armed after reboot, app update and clock changes.
- When it rings, a full-screen activity takes over the lock screen and a foreground service (types `mediaPlayback` + `microphone`) plays the alarm sound at full alarm volume. There is no snooze, and Back does nothing.
- The alarm stops only when you **say** a sentence that contains the word (a placeholder, `ephemeral`, for now) and has at least 6 words. Inflections count (`-s`, `-es`, `-ed`, `-ing`, `y→ies/ied`, silent-e drop, doubled consonant, possessive).
- After 3 failed spoken attempts a text box appears, and the typed sentence is checked with the same rule.
- **Emergency dismiss** is always visible. After a confirmation it stops the alarm and sets a `streak_broken` flag (DataStore).
- Speech-to-text runs on-device with **sherpa-onnx**: Parakeet TDT 0.6B v2 int8 (main) or Whisper base.en int8 (fallback). If no model is imported, the alarm goes straight to the typed sentence, so it always works.
- **Import model** screen copies model files from the system file picker into private app storage.
- **Benchmark** screen records a 60 s clip and a short sentence, then reports load time, transcription time, real-time factor and peak memory for each imported model.

Not in this slice: word database, scoring, Gemini, gamification, per-weekday schedules.

## Build

Requirements: JDK 17+ and the Android SDK (platform `android-37.2`, build-tools 37). The first build downloads the sherpa-onnx AAR from GitHub and checks its SHA-256.

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. It contains only `arm64-v8a` native libraries, so it runs on the phone but not on an x86 emulator.

| Component | Version |
|---|---|
| sherpa-onnx (Android AAR) | **2.0.3** (`sherpa-onnx-2.0.3.aar` from the GitHub release `v2.0.3`) |
| Android Gradle Plugin / Gradle | 9.5.3 / 9.9.3 |
| Kotlin / Compose BOM | 2.4.21 / 2026.11.01 |
| minSdk / targetSdk / compileSdk | 31 / 37 / 37.2 |

## Speech models to import

Download these on the phone (Hugging Face "resolve" links download the file directly), then open **Import model** and pick each file into the slot with the same name. The picked file name does not need to match; it is saved under the slot name.

### Parakeet TDT 0.6B v2, English, int8 (main), about 661 MB total

| Slot | Size | Download |
|---|---|---|
| `encoder.int8.onnx` | 652 MB | https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/main/encoder.int8.onnx |
| `decoder.int8.onnx` | 7.3 MB | https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/main/decoder.int8.onnx |
| `joiner.int8.onnx` | 1.7 MB | https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/main/joiner.int8.onnx |
| `tokens.txt` | 9 KB | https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/main/tokens.txt |

### Whisper base.en, int8 (fallback), about 161 MB total

| Slot | Size | Download |
|---|---|---|
| `base.en-encoder.int8.onnx` | 29 MB | https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base.en/resolve/main/base.en-encoder.int8.onnx |
| `base.en-decoder.int8.onnx` | 131 MB | https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base.en/resolve/main/base.en-decoder.int8.onnx |
| `base.en-tokens.txt` | 0.8 MB | https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base.en/resolve/main/base.en-tokens.txt |

The same files are also in the sherpa-onnx `asr-models` GitHub release as `sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8.tar.bz2` and `sherpa-onnx-whisper-base.en.tar.bz2`. Those are archives, so you would need to extract them first; the single-file links above are easier on a phone.

The alarm uses Parakeet when it is fully imported, otherwise Whisper. **Alarm settings** has a switch to prefer Whisper.

## Install on the phone

1. On the phone: **Settings → About phone →** tap **Build number** 7 times to enable Developer options. Then **Settings → System → Developer options → USB debugging** on.
2. Connect the phone by USB, accept the "Allow USB debugging" prompt, then run:

   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

   Without a computer: copy `app-debug.apk` to the phone, open it from the Files app, and allow "Install unknown apps" for that app when asked.
3. Open Word Alarm → **Setup & permissions** and fix every red item: microphone + notifications, full-screen alarm, battery optimisation. On Motorola, also set **Settings → Battery → App battery usage → Word Alarm → Unrestricted** (wording varies by build).
4. **Import model** → import the Parakeet files (and Whisper if you want to compare).
5. **Alarm settings** → pick a time, switch the alarm on, Save. Use **Ring a test alarm in 30 seconds** and lock the phone to try the lock-screen takeover.
6. **Benchmark** → record the 60 s clip and a short sentence → Run. Long-press the results to copy them.

## Code map

| Path | What |
|---|---|
| `rule/SentenceRule.kt` | Pass/fail rule (pure Kotlin, unit-tested in `src/test`) |
| `alarm/AlarmScheduler.kt` | `setAlarmClock` arming and next-trigger maths |
| `alarm/AlarmReceiver.kt`, `alarm/BootReceiver.kt` | Fire → start service and re-arm; re-arm after boot |
| `alarm/AlarmService.kt` | Foreground service: sound, vibration, wake lock, mic type upgrade |
| `alarm/AlarmActivity.kt`, `alarm/AlarmViewModel.kt` | Lock-screen UI, recording, transcription, escape paths |
| `speech/SpeechEngine.kt` | sherpa-onnx `OfflineRecognizer` for both models |
| `speech/ModelStore.kt` | Model file slots and SAF import into `filesDir/models` |
| `speech/AudioRecorder.kt` | 16 kHz mono capture, WAV read/write |
| `ui/*` | Home, onboarding, settings, import, benchmark screens |
| `data/Prefs.kt` | DataStore: alarm time, `streak_broken`, model preference |
