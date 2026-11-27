# Word Alarm — Spec (agreed 2026-11-27)

Personal, fully offline Android app that builds vocabulary and speaking skill, enforced by a wake alarm.

## Daily loop
### Evening session (the only scored event)
- Reminder at a per-weekday time set by the user; can be completed until a fixed **2 a.m.** deadline.
- Shows the word: meaning, origin, 3 synonyms, pronunciation (IPA + audio via TTS), word forms (tense, plural/singular, spelling variants).
- User records a **1-minute spoken clip** using today's word plus **up to 2 extra review words** (3 keywords max).
- Extra words are past words picked by spaced repetition.
- Missed deadline: the word carries over (no new word until it is completed) and the streak resets.

### Morning alarm (pass/fail gate, no points)
- Per-weekday times, days can be switched off, one-off overrides allowed. **No snooze.**
- Stops only when the user says one correct sentence containing **yesterday's main word**.
- After 3 failed spoken attempts the user may type the sentence instead.
- An emergency dismiss is always available; it costs the streak and a points penalty.
- If yesterday was missed, the alarm uses the last learned word.
- The alarm sentence gets the same local review as the evening clip (feedback only, no points). It also goes into the nightly Gemini batch when the add-on is on.

## Scoring (evening clip, out of 100 before multipliers)
| Part | Weight | How |
|---|---|---|
| Usage + grammar | 40 | On-device LLM judges correct usage and grammar; rule checks as fallback |
| Keywords | 30 | Each keyword present × its rarity tier |
| Fluency | 20 | Pace, filler words, pauses (whisper word timestamps) + keyword pronunciation match |
| Confidence | 10 | Volume level and steadiness |

- Intonation: pitch graph and monotone flags shown as feedback only, **not scored**.
- **Rarity:** 5 tiers set by word frequency, multiplier 1×–5×. Each day's tier is random, with no level gating. Extra words add their own tier-weighted points.
- **Streak multiplier** up to 2×.
- **Badges** (e.g. 30-day streak, 100 words learned).
- **Weekly stats chart** (score trend, words learned, average fluency).
- All clips kept as compressed Opus (~0.5 MB each), with a "first vs latest" playback.

## Tech stack
- Kotlin + Jetpack Compose, native Android only, installed as a personal APK.
- Target device: Moto Edge 70 Fusion (8 GB RAM, 128 GB storage). The Indian model uses a Snapdragon 7s Gen 4 and the global model a Snapdragon 7s Gen 3.
- Room (SQLite) for words, sessions, scores, streaks and the review schedule.
- Speech-to-text runs on **sherpa-onnx**, which has an official Kotlin/Android API and runs Parakeet, Moonshine and Whisper models, so changing the model is a config change.
  - Main model: **NVIDIA Parakeet TDT 0.6B v2, English, int8** (roughly 0.5–0.7 GB). It has the best English accuracy of the candidates and gives timestamps.
  - Fallback: Whisper `base.en` through the same engine, if Parakeet is too slow on the device.
  - The first build benchmarks both on a 60 s clip and on a single alarm sentence.
  - Caution: these models tend to drop "um/uh" from transcripts, so filler detection should also use pause gaps and voice activity detection (VAD), not only the text.
- Grammar/usage judge: Gemma 3 1B int4 (~550 MB) via MediaPipe LLM Inference / LiteRT. Never loaded at the same time as whisper.
- Word data: dataset built once from Wiktionary, WordNet and a word-frequency list, then bundled.
- Model files are imported once through the system file picker, so the core app never downloads anything.
- Alarms: `AlarmManager.setAlarmClock`, a full-screen intent activity (`showWhenLocked` / `turnScreenOn`), and a foreground service for ringing and listening.

## Gemini add-on (optional, adds to the core but is never required)
- **Rule:** every feature works fully with Gemini off, with no key, or offline. The local score is computed first and is final. No screen, alarm or score ever waits on Gemini.
- Off by default; switched on in Settings by entering your own Gemini API key, which is stored encrypted with Android Keystore. The key is free tier, so Google may use the clips sent.
- **Nightly batch:** a WorkManager job, which needs a network connection, sends one standard request (not the Batch API) per day. It contains that day's alarm-sentence audio and evening-clip audio, each with its transcript. Audio is sent inline, well under the 20 MB request limit.
- If the phone is offline or the request fails, the day stays queued and is retried on the next night's run. Days pile up but nothing is lost.
- **Returns:**
  - A written review for each recording, covering intonation, pronunciation, usage nuance and better phrasings.
  - An intonation bonus of **0 to +10 points** on that evening's score.
  - Results are added to stored history when they arrive. The alarm sentence gets feedback only, no points.
- Gemini's output is validated against a JSON schema before anything is saved. Malformed output is dropped and the local results stay unchanged.

## Permissions
| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Evening clip and alarm sentence |
| `USE_EXACT_ALARM` | Exact alarm firing |
| `USE_FULL_SCREEN_INTENT` | Lock-screen takeover (Android 14+ may need a one-time grant in Settings) |
| `POST_NOTIFICATIONS` | Evening reminder and alarm notification |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Ring and listen while locked |
| `RECEIVE_BOOT_COMPLETED` | Re-arm alarms after a reboot |
| `WAKE_LOCK`, `VIBRATE` | Wake the device and vibrate |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Stop Motorola's battery saver from killing alarms |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Used only by the Gemini add-on's nightly job; nothing else uses the network |

## Open risks to verify on the device
- How fast Parakeet and Whisper `base.en` (via sherpa-onnx) and Gemma process a 1-minute clip on the Moto Edge 70 Fusion.
- The exact Parakeet v2 int8 download size (published figures are approximate).
- Whether Motorola's battery management delays alarms even with the battery-optimisation exemption.
