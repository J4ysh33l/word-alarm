# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
One person: the developer, using a personal APK on their own phone (Moto Edge 70 Fusion, Android 17). They want a richer spoken vocabulary and more confident speaking, and they want a habit that holds even on days they don't feel like it.

## Product Purpose
Word Alarm teaches one word a day and makes it stick by making you use it out loud. In the evening you record a one-minute clip using the word, and Gemini scores it. The next morning the alarm only stops when you say a correct sentence with that word. Success means you keep the streak, use the words in real speech, and hear yourself get better over weeks.

## Positioning
The alarm is the enforcement mechanism: the word from last night is the only way to silence the morning. No other vocabulary app gates waking up on producing the word in a spoken sentence.

## Operating Context
- Evening session: often late at night, any light; must be done by 2 a.m. Shows the word (meaning, IPA, forms, synonyms, origin, example, pronunciation audio), up to 2 review words, then a 10–60 s recording.
- Morning alarm: full-screen over the lock screen, just after waking. The user is groggy; one task only: speak (or, after 3 failures, type) a sentence with yesterday's word. Emergency dismiss costs the streak and 50 points.
- Results: score out of 100 split into usage + grammar, keywords, fluency and confidence, written feedback, transcript, pitch graph with monotone stretches.
- Progress: points, streak, best streak, weekly score chart, badges, first-vs-latest clip, session list.
- Settings and Setup: Gemini key, per-weekday alarm and reminder times, permissions.
- Theme follows the system setting; light and dark matter equally.

## Capabilities and Constraints
- Kotlin + Jetpack Compose, Material 3, minSdk 33. Single activity with screen enum navigation plus a separate AlarmActivity.
- Alarm path is fully offline. Scoring and word audio need Gemini and the network, and can be pending.
- Words have a rarity tier 1–5 that multiplies points.

## Brand Commitments
- Standing preference (2026-11-28): polished Material 3 Expressive, played straight. The craft bar is Google Clock, Google Recorder and Pixel Weather / Fit.
- Fixed app palette, not wallpaper dynamic colour.
- Google Sans Flex (OFL, bundled at `app/src/main/res/font/google_sans_flex.ttf`, licence in `licenses/`) for the headword and big numerals; Roboto for everything else.
- Single home hub, not a bottom navigation bar.
- Avoid: childish gamification, a cold or clinical look, busy screens, generic AI-template looks (gradients, glass, purple).

## Product Principles
- The word is the hero; numbers support it.
- One clear next action per moment (record tonight, speak now, see the score).
- Earned, adult motivation: streaks and points matter, but without mascots, confetti or cartoon rewards.
- Calm enough for 2 a.m. and 7 a.m.; never busy.

## Accessibility & Inclusion
Alarm screen must be usable half-awake: large targets, high contrast, one primary action. Text follows the system font scale.
