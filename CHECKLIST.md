# Word Alarm — Build checklist (2026-11-27, Gemini-first spec)

Matches [`SPEC.md`](SPEC.md). Tick items as they land.

## Built (PRs #1–#3)
- [x] Alarm: `setAlarmClock`, full-screen lock-screen takeover, foreground service (sound + mic), re-arm after reboot/update/clock change
- [x] One alarm time for every day, on/off switch, test alarm in 30 s
- [x] Sentence check `SentenceRule`: the word or one of its forms, minimum length (unit-tested)
- [x] Typed fallback after 3 failed spoken attempts
- [x] Emergency dismiss (sets a `streak_broken` flag only)
- [x] Bundled `words.db` (2,703 reviewed words, 5 tiers) + `progress.db`; new word each day, never repeats, random tier; alarm uses the latest word before today
- [x] Home screen: word, part of speech, IPA, meaning, synonyms, origin
- [x] Onboarding for permissions and battery exemption
- [x] 35 unit tests; `testDebugUnitTest assembleDebug` passes

## 1. Swap the alarm to Android's recognizer (done 2026-11-27, not yet tried on the phone)
- [x] Use `SpeechRecognizer.createOnDeviceSpeechRecognizer`, fed our own recorded audio (`EXTRA_AUDIO_SOURCE`); transcript goes to `SentenceRule`
- [x] If the recognizer is missing or errors, go straight to the typed sentence
- [x] Keep the alarm sentence audio (`files/recordings/alarm-<date>.wav`; Opus comes with the evening step)
- [x] Onboarding: check / download offline speech for the phone's language
- [x] Delete sherpa-onnx AAR + checksum step, `SpeechEngine`, `ModelStore`, import + benchmark screens, `preferWhisper` pref; minSdk 31 → 33
- [x] Update README (build, install steps, code map)

## 2. Gemini plumbing (done 2026-11-27, not yet tried with a real key)
- [x] `INTERNET`, `ACCESS_NETWORK_STATE` permissions
- [x] API key field in Settings (save / remove / test), shown in onboarding, stored encrypted with Android Keystore (`SecretBox`)
- [x] `GeminiClient` with per-job model lists; next model on rate limit / 5xx / invalid output, stop on bad key or no network (unit-tested)
- [x] Scoring `responseSchema` + strict validation of the reply (unit-tested)

## 3. Weekly word audio (done 2026-11-27, not yet tried with a real key)
- [x] Progress DB `queue` of pre-picked main words; `wordForDay` takes the queue head, so a carry-over just shifts it
- [x] Daily JobScheduler check (network required); one TTS call for every upcoming word without audio once fewer than 2 have it (about weekly). "Make word audio now" in Settings, and automatically after saving the key
- [x] TTS request (word, short pause, example sentence; 3 s silence between lines)
- [x] Split at the N-1 longest silences; reject unless every clip is 1.5–12 s and every cut is in a ≥ 0.5 s silence (unit-tested)
- [x] Save as Ogg Opus via `MediaCodec` (WAV if the phone can't encode Opus)
- [x] Model order: `gemini-3.8-flash-tts` → `gemini-3.8-flash-lite-tts` → `gemini-3.1-flash-tts-preview` → `gemini-2.5-flash-preview-tts`
- [x] Play button on the home screen; Android `TextToSpeech` reads "word. sentence" when there's no saved audio

## 4. Evening session (done 2026-11-27)
- [x] Per-weekday reminder notification (inexact, skipped if today's clip is done), 2 a.m. deadline via session days
- [x] Word card with forms, IPA, synonyms, origin and audio
- [x] 1-minute recording (min 10 s), saved as Ogg Opus (WAV fallback)
- [x] Up to 2 review words by spaced repetition (doubling intervals)
- [x] Missed deadline: word carries over; streak resets (computed from session days)
- [x] Offline: clip saved, scored later by the background job

## 5. Scoring (done 2026-11-27, not yet tried with a real key)
- [x] One Gemini call per unscored evening (clip + that morning's alarm sentence), oldest first; "Score now" button too
- [x] Keywords (30) local from the transcript; points = base × tier × streak multiplier + review bonus (unit-tested)
- [x] Streak counter, multiplier up to 2× (day 11), emergency dismiss = streak break + 50 points
- [x] Local pitch graph with monotone stretches shaded (pitch tracker unit-tested)
- [x] Results screen: points breakdown, all feedback incl. clarity/consistency/accent, alarm feedback, transcript

## 6. Schedule (done 2026-11-27)
- [x] Alarm times per weekday, days switchable off, one-off date overrides (unit-tested)
- [x] Evening reminder times per weekday; everything re-armed on save, boot, app start and after each alarm

## 7. History and progress (done 2026-11-27)
- [x] Sessions, scores, streaks, review schedule and dismisses in `progress.db`
- [x] Badges, weekly score chart (8 weeks) with words per week and average fluency, "first vs latest" playback, session list

## 8. Alarm review fixes (done 2026-11-27)
- [x] Failed attempts and the user's original alarm volume are saved, so a killed process doesn't reset them

## On the phone (you)
- [ ] Install; check lock-screen takeover, mic in the foreground service, Motorola battery behaviour
- [ ] Check the on-device recognizer exists and how well it hears a sleepy voice
- [ ] Run one clip through scoring a few times to see how consistent Gemini's scores are
