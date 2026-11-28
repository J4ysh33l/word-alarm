---
name: Word Alarm
description: One word a day, spoken out loud, enforced by the morning alarm.
colors:
  ink-blue: "#3A5BA9"
  ink-blue-container: "#DAE2FF"
  on-ink-blue-container: "#1C3D88"
  slate: "#575E71"
  slate-container: "#DCE2F9"
  apricot: "#8A5100"
  apricot-container: "#FFDCBE"
  on-apricot-container: "#693C00"
  alert: "#BA1A1A"
  alert-container: "#FFDAD6"
  surface: "#FAF8FF"
  on-surface: "#1A1B21"
  on-surface-variant: "#44464F"
  surface-container-low: "#F4F3FA"
  surface-container: "#EEEDF4"
  surface-container-high: "#E8E7EF"
  outline-variant: "#C5C6D0"
  dark-ink-blue: "#B1C5FF"
  dark-ink-blue-container: "#21438F"
  dark-apricot: "#FFB870"
  dark-apricot-container: "#693C00"
  dark-surface: "#121318"
  dark-on-surface: "#E3E2E9"
  dark-surface-container-low: "#1A1B21"
  dark-surface-container: "#1E1F25"
typography:
  display:
    fontFamily: "Google Sans Flex, Roboto, sans-serif"
    fontSize: "60sp"
    fontWeight: 600
    lineHeight: "64sp"
    letterSpacing: "-1sp"
    fontVariation: "'ROND' 50"
  headline:
    fontFamily: "Google Sans Flex, Roboto, sans-serif"
    fontSize: "28sp"
    fontWeight: 600
    lineHeight: "36sp"
    fontVariation: "'ROND' 50"
  title-large:
    fontFamily: "Google Sans Flex, Roboto, sans-serif"
    fontSize: "22sp"
    fontWeight: 600
    lineHeight: "28sp"
  title:
    fontFamily: "Roboto, sans-serif"
    fontSize: "16sp"
    fontWeight: 500
    lineHeight: "24sp"
  body:
    fontFamily: "Roboto, sans-serif"
    fontSize: "16sp"
    fontWeight: 400
    lineHeight: "24sp"
  label:
    fontFamily: "Roboto, sans-serif"
    fontSize: "14sp"
    fontWeight: 500
    lineHeight: "20sp"
rounded:
  xs: "8dp"
  sm: "12dp"
  md: "20dp"
  lg: "28dp"
  xl: "36dp"
  full: "50%"
spacing:
  xs: "4dp"
  sm: "8dp"
  md: "12dp"
  lg: "16dp"
  xl: "20dp"
  xxl: "24dp"
components:
  button-primary:
    backgroundColor: "{colors.ink-blue}"
    textColor: "{colors.surface}"
    rounded: "{rounded.xl}"
    height: "72dp"
  button-tonal:
    backgroundColor: "{colors.slate-container}"
    textColor: "{colors.on-surface}"
    rounded: "{rounded.full}"
    height: "52dp"
  word-hero:
    backgroundColor: "{colors.ink-blue-container}"
    textColor: "{colors.on-ink-blue-container}"
    typography: "{typography.display}"
    rounded: "{rounded.lg}"
    padding: "24dp"
  alarm-word:
    backgroundColor: "{colors.apricot-container}"
    textColor: "{colors.on-apricot-container}"
    typography: "{typography.display}"
    rounded: "{rounded.lg}"
    padding: "24dp"
  group:
    backgroundColor: "{colors.surface-container-low}"
    rounded: "{rounded.lg}"
    padding: "20dp"
  pill:
    backgroundColor: "{colors.slate-container}"
    textColor: "{colors.on-surface}"
    typography: "{typography.label}"
    rounded: "{rounded.full}"
    padding: "6dp 12dp"
  record-button:
    backgroundColor: "{colors.ink-blue}"
    rounded: "{rounded.full}"
    size: "104dp"
  record-button-recording:
    backgroundColor: "{colors.alert}"
    rounded: "{rounded.lg}"
---

# Design System: Word Alarm

## Overview

**Creative North Star: "The Word on the Clock Face"**

Word Alarm is polished Material 3 Expressive, played straight. The bar is Google Clock, Google Recorder and Pixel Weather/Fit. Every screen gives the day's word the place a clock gives the time: one large rounded headword on a tonal block, with everything else in supporting roles. Density is calm. Each screen has one primary action, and content sits in a few tonal groups rather than many cards.

Identity comes from a fixed palette (no wallpaper dynamic colour), the half-rounded Google Sans Flex for words and numerals, a large shape scale, and spring motion on the record button. It must work at 2 a.m. and at 7 a.m. half-awake, in both light and dark themes, which follow the system setting.

Rejected looks (user-confirmed): childish gamification (mascots, confetti, cartoon badges), cold or clinical settings-panel screens, busy screens, and generic AI-template looks (gradients, glass, purple).

**Key Characteristics:**
- The headword in display type on a tonal block leads each screen.
- One full-width primary action per moment.
- Tonal groups with no shadows.
- Ink blue for the work, apricot for streak and the morning.
- Spring motion only where the voice is: the record button and its level wave.

## Colors

A cool ink-blue scheme with one warm apricot voice, defined as full Material 3 role sets for light and dark (`app/src/main/java/com/wordalarm/ui/Theme.kt`).

### Primary
- **Ink Blue** (`ink-blue`; dark `dark-ink-blue`): primary buttons, the play and record buttons, chart lines and bars, and status checks.
- **Ink Blue Container** (`ink-blue-container`; dark `dark-ink-blue-container`): the word hero and the score hero, which are the two places a screen's main fact lives.

### Secondary
- **Slate** (`slate`, `slate-container`): synonym pills, the icon tiles on link rows, tonal buttons and the "words learned" tile.

### Tertiary
- **Apricot** (`apricot`, `apricot-container`; dark `dark-apricot`, `dark-apricot-container`): the streak pill, the streak tile, earned badges, the monotone shading in the pitch graph, and the alarm screen's word block. It means streak, warmth and morning.

### Neutral
- **Surface** (`surface` / `dark-surface`): the screen ground and the top app bar.
- **Surface containers** (`surface-container-low`, `surface-container`, `surface-container-high`): the low step for groups, the middle step for the recorder block and the "not scored yet" block, the high step for the neutral stat tile and the points pill.
- **On-surface variant** (`on-surface-variant`): secondary text, captions and chevrons.
- **Alert** (`alert`, `alert-container`): the setup notice, errors, a stop button while recording, used tries on the alarm, and destructive buttons.

### Named Rules
**The Two Voices Rule.** Ink blue is the work and apricot is the streak and the morning. Don't add a third accent hue.
**The Fixed Palette Rule.** Never use dynamic wallpaper colour, because the scheme is the identity.

## Typography

**Display Font:** Google Sans Flex, variable, ROND 50 (bundled at `res/font/google_sans_flex.ttf`, OFL)
**Body Font:** Roboto (system)

**Character:** The half-rounded geometric Google Sans Flex gives words and numbers the friendly weight of a Pixel clock face. Roboto keeps the reading text and controls native.

### Hierarchy
- **Display** (600, 60sp, auto-shrinks to 28sp on one line): the headword on Home, Evening and the alarm, and the points total.
- **Display medium / small** (600): the recording timer, the time on the alarm screen, stat tile values.
- **Headline** (600, 24–32sp): large app bar titles and the alarm times in the schedule.
- **Title large** (Google Sans Flex 600, 22sp): review words, the session list's points, and the word line on Results.
- **Title** (Roboto 500, 16sp): row titles, section titles, button labels.
- **Body** (Roboto 400, 14–16sp): meanings, feedback, explanations.
- **Label** (Roboto 500, 14sp): pills and small captions.

### Named Rules
**The Flex for Facts Rule.** Google Sans Flex is reserved for words, numbers and titles. Running text stays in Roboto.

## Layout

The app is single-column with a 16dp side gutter, and content stacks with 12dp gaps. Screens use a collapsing large top app bar. Navigation is one home hub: Progress and Settings are icon actions in its top bar, and every other screen has a back arrow (system Back works everywhere). Section titles have 16dp above and the 12dp stack gap below. Groups pad 20dp, and hero blocks pad 24dp. Rows that are lists (schedule, badges, sessions, setup) sit inside one group with 8dp padding and no gaps between rows.

## Elevation & Depth

The system is flat. Depth comes only from tonal surface steps (surface → container low → container → container high) and the coloured container roles. No surface has a drop shadow.

**The Tone Not Shadow Rule.** To lift something, move it up a tonal step; never add a shadow.

## Shapes

The shape scale is large and soft: 8, 12, 20, 28 and 36dp. Groups and heroes use 28dp. The primary action button is a 72dp-tall rounded rectangle at 36dp. Pills, the play button and the idle record button are full circles. While recording, the record button morphs from a circle to a 28dp rounded square. Icon tiles on link rows use 12dp.

## Components

### Buttons
- **Primary:** a full-width filled ink-blue button, 72dp tall at 36dp radius, with a leading icon and a two-line label (action plus deadline). One per screen.
- **Tonal:** a full-width filled tonal button at 52dp, for secondary actions (Test key, Play my clip, Score now).
- **Destructive:** an outlined button in error colour with a delete icon, always behind a confirm dialog. On the alarm, Emergency dismiss is a text button in error colour.

### Chips (Pills)
- **Style:** a non-interactive full-round label, 6×12dp padding, in label type. On Home it carries the streak (apricot) and points (neutral). It also holds synonyms (slate) and the tier.

### Cards / Containers
- **Group:** a 28dp radius block in surface-container-low, 20dp padding, no border and no shadow. Never nest groups.
- **Hero:** a group in a coloured container (ink blue for the word or score, apricot for the alarm word), 24dp padding.

### Inputs / Fields
- **Style:** an outlined Material text field at 20dp radius. The API key field is masked.

### Navigation
- **Hub:** a collapsing large top app bar with icon actions (chart, gear). Other screens show a back arrow, plus link rows: a 12dp tonal icon tile, two lines of text and a chevron.

### Time Cards (schedule)
Google Clock-style: one 28dp group per distinct time, holding the time in display-small numerals (tap to change), a day summary ("Mon–Fri"), a switch, and seven 44dp day circles. A filled ink-blue circle means on, an outlined one means off at this time, and a faded letter means the day is set to another time (tap it to move the day here).

### Score Bands
Every score shows a five-segment band bar with a marker, plus a band pill. Bands are a share of the part's maximum: Poor <25%, Average 25–50%, Training 50–75%, Good 75–87.5%, Elite ≥87.5% (on the 40-point part: 0–10, 10–20, 20–30, 30–35, 35+). Band colours run red → orange → amber → green → ink blue, with lighter tints in dark mode. They are the only hues outside the two accent voices, and they appear only on scores.

### Clip Player
A 52dp filled play/pause button with a slider timeline and elapsed/total times. While playing, a media session plus a low-importance notification mirror the controls in Android's media panel.

### Record Button (signature)
The voice is the signature: a 104dp circle (120dp on the alarm) with a mic glyph. While recording it turns error red and becomes a rounded square with a stop glyph. Behind it a soft halo scales with the mic level on a medium-bouncy spring, and above it a rolling 48-bar level wave fills in ink blue.

## Do's and Don'ts

### Do:
- **Do** lead every word screen with the headword in display type on a tonal hero.
- **Do** keep one full-width primary action per screen, with the deadline in its second line.
- **Do** use the theme's colour roles; both light and dark schemes are first-class.
- **Do** use Material icons or the authored `AppIcons` (mic, stop, alarm, chart) on the 24-unit grid.

### Don't:
- **Don't** use mascots, confetti or cartoon reward art; badges are a star or a lock on a tonal tile.
- **Don't** use gradients, glass, or purple-led palettes.
- **Don't** add drop shadows, or nest a group inside a group.
- **Don't** use emoji or Unicode glyphs as icons.
- **Don't** let wallpaper dynamic colour override the scheme.
