---
version: 1
slug: "app-src-main-java-com-wordalarm-ui"
primary_target: "app/src/main/java/com/wordalarm/ui"
related_targets: ["app/src/main/java/com/wordalarm/alarm/AlarmActivity.kt","app/src/main/java/com/wordalarm/evening/EveningScreen.kt"]
---

Scope: every app screen (Home hub, Evening, Results, Progress, Settings, Setup, lock-screen Alarm). Mode: Operate.
Audience/job: the developer alone; learn today's word, record the evening clip, read the score, pass the morning alarm half-awake.
Constraints: Material 3 components and Android conventions; single home hub, no bottom bar; fixed palette; light and dark equal.

## Direction contract
THESIS: The word is the hero of every screen, set like Google Clock sets the time. Refuses the stacked-button settings-panel look the app shipped with.
OWN-WORLD: Polished Material 3 Expressive, played straight. Fixed "dawn" palette: ink-blue primary, apricot tertiary for streak and morning, navy-tinted neutrals in dark. Google Sans Flex (rounded axis) for headwords and numerals, Roboto elsewhere. Large shape scale (28-36 dp), tonal grouped surfaces, Material Symbols icons, no emoji.
STORY: Open, see the word large with pronunciation one tap away, know the single next action and how long is left, trust that tomorrow's alarm is set.
FIRST VIEWPORT: Home: top row with date and Progress/Settings icon buttons; primaryContainer hero block with tier, headword (display), IPA and a round play button; meaning beneath; one 64 dp primary button "Record tonight's clip" with time left; next-alarm row below.
FORM: canon (category standard), user-selected; seed:b72b31b526822a60. Craft bar: Google Clock, Google Recorder, Pixel Weather/Fit. Signature move: live level waveform and spring-pulsing record/mic button.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
