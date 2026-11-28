# Word Alarm — Spec (agreed 2026-11-27, revised 2026-11-27: Gemini-first)

Personal Android app that builds vocabulary and speaking skill, enforced by a wake alarm.
The **alarm works fully offline**. Evening scoring and word audio come from Gemini.

## Daily loop
### Evening session (the only scored event)
- Reminder at a per-weekday time set by the user; can be completed until a fixed **2 a.m.** deadline.
- Shows the word: meaning, origin, 3 synonyms, up to 2 antonyms (tap to hear, spoken by the device's text-to-speech), IPA, word forms (tense, plural/singular, spelling variants), and its pre-generated audio (see *Word audio*).
- User records a **1-minute spoken clip** (at least 10 s) using today's word plus **up to 2 extra review words** (3 keywords max).
- Extra words are past words picked by spaced repetition: a word enters review 2 days after its session; each time it is used its interval doubles (max 60 days), and if it is skipped it comes back the next day. The 2 most overdue words are picked.
- Recording before the deadline is what counts. If the phone is offline, the clip is saved and scored when the network is back; the streak is not affected by the wait.
- Missed deadline: the word carries over (no new word until it is completed) and the streak resets.

### Morning alarm (pass/fail gate, no points)
- Per-weekday times, days can be switched off, one-off overrides allowed. **No snooze.**
- Stops only when the user says one correct sentence containing **yesterday's main word**.
- Speech check is **fully offline**: Android's on-device speech recognizer (`SpeechRecognizer.createOnDeviceSpeechRecognizer`, Android 12+) → transcript → the existing local word check (`SentenceRule`: the word or one of its forms, minimum length).
- If the phone has no on-device recognizer, or after 3 failed spoken attempts, the user may type the sentence instead.
- An emergency dismiss is always available; it costs the streak and **50 points**.
- If yesterday was missed, the alarm uses the last learned word.
- The alarm sentence audio is kept and sent with that day's evening Gemini call for **feedback only, no points**.

## Scoring (evening clip, out of 100 before multipliers)
One Gemini call per evening receives the evening clip (and the morning alarm sentence for feedback). It returns a transcript, the part scores below, and written feedback.

| Part | Weight | Who | How |
|---|---|---|---|
| Usage + grammar | 40 | Gemini | Correct, natural use of each keyword; grammar of the whole clip |
| Keywords | 30 | Local | Each keyword (or a form of it) found in Gemini's transcript × its rarity tier. Computed in code so the same transcript always gives the same score |
| Fluency | 20 | Gemini | Pace, pauses, filler words, keyword pronunciation, intonation |
| Confidence | 10 | Gemini | Volume, steadiness, hesitation |

- **Written feedback** (no points) on every part above, plus **voice clarity, consistency and accent**, and better phrasings.
- **Pitch graph** (local, works offline, no points): the clip's pitch contour computed on the phone and drawn after recording, with monotone stretches highlighted.
- **Keywords (30):** today's word 20, each review word 5, counted in Gemini's transcript (word forms count).
- **Rarity:** 5 tiers set by word frequency, multiplier 1×–5×. Each day's tier is random, with no level gating.
- **Streak multiplier:** 1.0× on day 1, +0.1× per extra day, capped at 2.0× (day 11).
- **Day points** = base (0–100) × main word's tier × streak multiplier, plus 5 × tier for each review word used. The streak used is the one as of that day, so a clip scored late (offline) gets the same points.
- **Badges** (e.g. 30-day streak, 100 words learned).
- **Weekly stats chart** (score trend, words learned, average fluency).
- All clips kept as compressed Opus (~0.5 MB each), with a "first vs latest" playback.

## Gemini
- Requires your own Gemini API key, entered in Settings (and in onboarding), stored encrypted with Android Keystore. There is no `.env` or build-time key: anything compiled into the APK can be extracted from it.
- The key is free tier, so Google may use the clips and text sent.
- Every response is validated against a JSON schema (or, for audio, a split check) before anything is saved. A malformed response counts as a failure and the next model is tried.
- Model IDs live in one list per job in code, so a deprecation is a one-line change. All models below were listed as free tier on 2026-11-27.

### Evening scoring call
- One standard `generateContent` request per evening with the evening clip and the alarm sentence audio inline (well under the 20 MB request limit).
- Model order: `gemini-3.8-flash` → `gemini-3.6-flash` → `gemini-3.5-flash-lite` → `gemini-3.1-flash-lite` → `gemini-2.5-flash-lite`. Next model on a rate limit, 5xx or schema-invalid output.
- If all fail or the phone is offline, the day stays queued and a JobScheduler job (network required) retries. Nothing is lost.

### Word audio (TTS), weekly
- A daily JobScheduler check (network required) keeps a queue of the **next 7 main words**. When fewer than 2 of them have audio, it makes **one TTS call** for every queued word without audio — in practice about once a week. Review words reuse audio already saved. Settings has "Make word audio now", which also runs after the key is saved.
- Each word's audio is: the word, a short pause, then the dataset's example sentence. The prompt asks for a long pause between words.
- The returned audio is split at the **N-1 longest silences** into N clips. The split is rejected unless every clip lasts 1.5–12 s and every cut is in a silence of at least 0.5 s; that counts as a failure. Clips are saved as Ogg Opus (WAV if the phone can't encode Opus).
- Model order: `gemini-3.8-flash-tts` → `gemini-3.8-flash-lite-tts` → `gemini-3.1-flash-tts-preview` → `gemini-2.5-flash-preview-tts`.
- If all fail or the phone is offline, the job retries; a word that still has no audio on its day uses Android's built-in `TextToSpeech`.
- **Token budget (5K context):** input is about 300–400 tokens (instructions + 7 words + 7 sentences). Output is about 50 s of audio (7 × ~5 s speech + pauses); Gemini audio is about 32 tokens/s, so ~1,600 tokens. Total ≈ 2K, well under 5K. (21 words with sentences would be ≈ 5K and too tight.)
- Pre-picked words are stored in the progress database, so a carried-over word keeps its audio and the queue simply shifts.

## Tech stack
- Kotlin + Jetpack Compose, native Android only, installed as a personal APK.
- Target device: Moto Edge 70 Fusion (8 GB RAM, 128 GB storage). The Indian model uses a Snapdragon 7s Gen 4 and the global model a Snapdragon 7s Gen 3.
- Platform `SQLiteDatabase`: bundled read-only `words.db`, plus `progress.db` for days, pre-picked words, sessions, scores, streaks and the review schedule.
- Word data: dataset built once from Wiktionary, WordNet and a word-frequency list, then bundled. Each word also has 0–2 reviewed antonyms and a short word family (up to 4 related forms, each with a label, an example sentence and an optional tip); see `dataset/README.md`. `WordRepository` re-copies `words.db` after every app update, so a new dataset reaches phones that have the old copy; `progress.db` is separate and untouched.
- No bundled or imported ML models. (Parakeet, Whisper, Gemma and sherpa-onnx are removed.)
- Alarms: `AlarmManager.setAlarmClock`, a full-screen intent activity (`showWhenLocked` / `turnScreenOn`), and a foreground service for ringing and listening.
- Network jobs: platform JobScheduler with a network constraint (no WorkManager dependency).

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
| `INTERNET`, `ACCESS_NETWORK_STATE` | Evening scoring and weekly word audio (Gemini). The alarm never uses the network |

## Open risks to verify on the device
- Whether the Moto Edge 70 Fusion has an on-device speech recognizer (`SpeechRecognizer.isOnDeviceRecognitionAvailable`) and how accurate it is on a just-woken voice. If missing, the alarm is typed-only.
- Whether Motorola's battery management delays alarms or WorkManager jobs even with the battery-optimisation exemption.
- How consistent Gemini's part scores are for the same clip (run the same clip a few times before trusting trends).
- Real free-tier daily limits for the chosen models (expected use: 1 scoring call per day, 1 TTS call per week).
- Whether the TTS models honour long pauses well enough for the silence split.
