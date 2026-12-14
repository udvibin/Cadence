# Cadence — Product & Technical Specification

> **Status:** Draft v1.0  
> **Platform:** Android (Native — Kotlin, Jetpack Compose, Material 3, Jetpack Glance)  
> **Distribution:** Personal use first (sideloaded via USB/ADB)  
> **Project Directory:** `D:\fun\appdev\Cadence`

---

## 1. Vision & Summary

**Cadence** is an ultra-lightweight **upgrade to Digital Wellbeing** for Android — combining rich, customizable all-app screen time analytics with **intentional session pacing** (blocks, grace windows, and cooldowns). While Digital Wellbeing tracks daily totals and caps an app at 45 minutes a day, it still lets you burn all 45 minutes in a single doomscrolling session and offers limited customization.

Cadence upgrades that experience with:
1. **Full Screen Time Metrics & Insights** across all apps (daily/weekly breakdowns, top apps, customizable tracking, and a **Weekly Summary Notification** showing total time and where it was spent).
2. **Per-App Daily Limits + Session Blocks** (e.g., 45m/day total, broken into 5m blocks).
3. **Configurable Grace Windows** (e.g., 10–15s) so quick app switches don't artificially reset or break a session, while longer breaks do reset the block without losing daily accuracy.
4. **Post-Block Cooldowns** (e.g., 15–30m lock after each block) to create natural breathing room.
5. **Pre-Expiry Notifications with Haptics** so lockouts never feel abrupt.
6. **Reusable Lock Profiles, Per-App Schedules, and One-Tap "Lock Now"** for instant focus.
7. **Richer Home Screen Widgets** for one-tap locking and at-a-glance usage/pacing status.
8. **Ultra-Lightweight, Minimal-Battery Architecture** — strictly event-driven, zero idle polling, zero internet permission, and leveraging Android's native `UsageStatsManager` for zero-overhead screen time metrics.

### Scope
- **Native Android Apps Only:** Full all-app screen time metrics + customizable timers/blocks/locks for selected apps. Local-only storage (no accounts, no cloud, no `INTERNET` permission, no telemetry).

---

## 2. Core Mechanics & Timing Engine

### 2.1 Per-App Rule Parameters
Every tracked app can configure any combination of the following (falling back to editable global defaults):

| Parameter | Example | Notes |
|---|---|---|
| **Daily Total Limit** | `45 min` | Optional. Total cumulative foreground time allowed per day. Resets at daily reset time (default `00:00`). |
| **Session Block Limit** | `5 min` | Optional. Maximum continuous usage allowed in one sitting before a cooldown triggers. |
| **Grace Window** | `15 sec` | How long you can leave the app (or turn screen off) before the current block is considered ended. |
| **Post-Block Cooldown** | `20 min` | How long the app stays locked after a session block finishes. |
| **Pre-Expiry Reminders** | `1m, 15s` | Toggle on/off, reminder count, custom lead times, and haptic/notification style. |
| **Per-App Schedules** | `23:00–07:00` | Optional app-specific lock windows (in addition to reusable Lock Profiles). |
| **Emergency Passes** | `2 / day` | Optional override for friction-based unlock allowance. |

> A user can enable **Daily Limit only**, **Session Block + Cooldown only**, **Schedules only**, or **all of them together** for any app.

### 2.2 Session Block & Grace Window State Machine

Cadence tracks foreground time to the second using Android's monotonic clock (`SystemClock.elapsedRealtime()`) so system clock/timezone changes never break active timers.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> ActiveSession: App enters foreground\n(not locked)
    ActiveSession --> GracePeriod: App leaves foreground\nor screen turns off
    GracePeriod --> ActiveSession: Returns within\ngrace window (<= G)
    GracePeriod --> Idle: Grace window expires (> G)\n[Block timer resets;\ndaily total kept]
    ActiveSession --> CooldownLocked: Session block elapsed\n[Redirect + enforce cooldown]
    ActiveSession --> DailyLocked: Daily limit elapsed\n[Redirect + lock until reset]
    CooldownLocked --> Idle: Cooldown expires
    DailyLocked --> Idle: Daily reset time reached
```

#### Exact Counting & Edge-Case Rules
1. **Exact foreground counting:** During `GracePeriod`, the block timer and daily timer **pause** (they do not charge you for time spent outside the app). If you return within the grace window (e.g., 8s out of a 15s grace window), the exact same block resumes where it left off.
2. **Reset after grace expiry:** If you stay out of the app longer than the grace window before the block finishes, the session block resets to a fresh full block (e.g., `5:00`), while **Daily Total** preserves every second actually spent in the app.
3. **Remaining daily budget < block length:** If an app has a 5m block limit but only `2m 10s` left in its daily budget, the effective session cap becomes `2m 10s`. When that runs out, the app enters `DailyLocked` directly (not `CooldownLocked`).
4. **Screen off:** Turning off the screen while an app is open immediately transitions `ActiveSession -> GracePeriod` so pocket/screen-off time is never counted.
5. **System overlays / IME / notification shade:** Brief system dialogs (volume slider, keyboard, notification pull-down) are ignored or absorbed cleanly by the foreground filter and grace window.
6. **Device reboot:** Active cooldown end timestamps, daily accumulated seconds, active schedules, and manual Lock Now state are persisted to Room and restored on `BOOT_COMPLETED`.

### 2.3 Lock Priority Order
When a user opens (or is inside) a tracked app, Cadence evaluates locks in this priority order:
1. **Manual "Lock Now"** (highest priority)
2. **Active Lock Profile or Per-App Schedule**
3. **Daily Limit Reached**
4. **Active Post-Block Cooldown**
5. **Allowed (Active Session Block running)**

---

## 3. Reminders & Haptics

Pre-expiry warnings ensure a block doesn't abruptly yank the user out mid-sentence:
- **Per-app & global defaults:** Configure whether reminders are enabled, how many fire, and their exact lead times (e.g., `2 min`, `1 min`, `15 sec` before block or daily expiry).
- **Delivery channels:**
  - **Heads-Up Notification:** Clean, concise banner (e.g., *"Instagram — 1 min left in this 5m block"*). Auto-dismisses when the user leaves the app or the block ends.
  - **Haptic Patterns (`VibrationEffect`):** Distinct, recognizable tactile cues even on silent mode:
    - First warning (e.g., `1m left`): single gentle pulse.
    - Final warning (e.g., `15s left`): quick double pulse.
    - Block expired / lock triggered: firm confirmation tap.
  - Configurable modes per app: **Notification + Haptics** (default), **Haptics only**, **Notification only**, or **Off**.

### 3.1 Weekly Screen Time Summary Notification
- **Scheduled weekly digest** (configurable day & time, e.g., Sunday 8:00 PM; toggleable on/off) powered by `WorkManager` / `AlarmManager`.
- **Notification content:**
  - Total screen time for the past 7 days + daily average (e.g., *"21h 14m this week · 3h 02m/day · ↓ 12% vs last week"*).
  - Top 3 apps where time was spent (e.g., *"Instagram 5h 10m · YouTube 4h 40m · WhatsApp 2h 15m"*).
  - Tapping the notification opens the **Insights / Weekly Breakdown** screen inside Cadence.

---

## 4. Schedules, Profiles & One-Tap "Lock Now"

### 4.1 Reusable Lock Profiles + Per-App Schedules
- **Lock Profiles** (e.g., *Night Wind-Down*, *Deep Work*, *Study*):
  - Name, accent icon/color, enabled toggle.
  - Assigned set of apps.
  - One or more time windows (supports overnight spans like `23:00 -> 07:00`) + day-of-week selector (Mon–Sun).
- **Per-App Custom Schedules:**
  - Optional extra schedule rules attached directly inside an individual app's settings without needing to create a whole profile.

### 4.2 One-Tap "Lock Now"
- Covers **all apps with configured Cadence rules** by default (with an option in settings to customize the "Lock Now" target group or include extra apps).
- **Interaction modes:**
  - **Instant Toggle (1 tap):** Immediately locks all covered apps until manually toggled off.
  - **Optional Quick Timer:** Quick presets (`30m`, `1h`, `2h`, `Until Off`) accessible from the app dashboard or a compact dialog/chips on the widget.
- Immediately kicks the user out if a covered app is currently open.

---

## 5. Lock Enforcement & Strictness

Without root, Android apps cannot force-kill another app's process. Cadence enforces locks using **Accessibility Service + Full-Screen Block Activity** (reliable, fast, and clean):
- When a lock triggers (or when opening a locked app), Cadence immediately launches `BlockActivity` on top of the target app (and optionally issues `GLOBAL_ACTION_HOME` when the user taps "Close").

### 5.1 Lock Screen (`BlockActivity`) Contents
- Calm, uncluttered Material 3 screen showing:
  - Target app icon & name.
  - **Reason locked:** e.g., *"5m block complete — Cooldown active"*, *"Daily limit reached (45m / 45m)"*, *"Night Wind-Down schedule"*, or *"Lock Now is active"*.
  - **Live countdown** until the app unlocks (e.g., *"Unlocks in 18m 42s"* or *"Unlocks at 7:00 AM"*).
  - **Today's summary pill:** e.g., *"Used 20m / 45m today · 4 blocks"*.
  - Primary CTA button: **Go Home**.

### 5.2 Friction-Based Emergency Unlock & Strict Mode
- **Emergency Unlock (Default):**
  - Subtle secondary action at the bottom: *"Emergency unlock"*.
  - Requires intentional friction: **Press & hold for 10 seconds** (animated progress ring + subtle haptic tick), consuming **1 daily emergency pass** (default: 2 passes/day, granting a configurable `+3m` or `+5m` grace extension).
  - Once daily passes are spent, emergency unlock is unavailable until the next day.
- **Strict Mode (Optional Toggle):**
  - When enabled:
    - Hides/disables Emergency Unlock while locked.
    - Prevents disabling rules, raising limits, shortening active cooldowns, or turning off an active timed Lock Now / Schedule until the lock window ends.
    - Optional personal-use safeguard: warns or blocks opening Cadence's own App Info / Accessibility settings while an active Strict lock is running.

---

## 6. Home Screen Widgets (Jetpack Glance)

Both widgets follow **Material You** dynamic theming (adapting to wallpaper colors, light/dark mode, rounded corners).

### Widget 1: Quick Lock (`2×1` & `4×1`)
- **Primary action:** Large tactile **Lock Now** toggle button covering all managed apps.
- **Visual states:**
  - *Unlocked:* Calm surface color, unlock icon, label `"Lock Now"` + count of managed apps (e.g., `"6 apps"`).
  - *Locked:* Accent/primary container color, lock icon, label `"Locked"` + live remaining timer (or `"Until off"`).
- **`4×1` expanded layout:** Adds quick duration chips (`30m`, `1h`, `∞`) right next to the toggle.

### Widget 2: Cadence Today Dashboard (`4×2`, resizable)
*Inspired by the Digital Wellbeing widget, upgraded for pacing & action:*
- **Header row:**
  - Total tracked screen time today (e.g., `1h 14m`) + mini **Lock Now** pill button right in the header.
- **Tracked / Pinned Apps list (top 3–4 apps, user-pinnable):**
  - App icon + name.
  - **Daily progress bar** (`24m / 45m`).
  - **Live status badge:**
    - `5m ready` (green/neutral)
    - `Cooldown 14m` (amber)
    - `Locked · Night` (muted/accent)
    - `Limit reached` (error/muted)
- Tapping an app row opens that app's rule/detail sheet inside Cadence; tapping the header opens the Today dashboard.

> **Stretch bonus:** Add an Android **Quick Settings Tile** (`TileService`) for "Cadence Lock Now" so you can toggle focus straight from the notification shade too!

---

## 7. App Navigation & Screen Map

Clean **Material 3 / Material You** UI with dynamic colors (Android 12+), dark & light theme support, and 4 bottom navigation tabs:

1. **Today (Home Dashboard & Insights)**
   - Summary card: Total device screen time today (across all apps via `UsageStatsManager`, with customizable app exclusion/grouping), weekly trend toggle (**Today / 7-Day Insights** with top-app breakdown chart), and apps currently locked/in cooldown.
   - Prominent **Lock Now** control card (toggle + quick timer chips `30m / 1h / 2h / ∞`).
   - Tracked apps list showing daily progress bar, current block/cooldown state, and remaining passes.
   - `+ Track App` FAB.
2. **Apps (Rule Manager)**
   - Search bar + filter chips (*Tracked*, *All Apps*).
   - Tapping any app opens the **App Rule Editor**:
     - Master enable toggle.
     - Daily total limit picker.
     - Session block length, grace window, and cooldown pickers.
     - Reminders & haptics config (preset chips + custom lead times).
     - Assigned Lock Profiles + per-app custom schedule editor.
3. **Schedules (Profiles & Focus)**
   - Reusable Lock Profiles list with quick on/off switches and next trigger preview.
   - Profile Editor (name, days of week, start/end time, app checklist).
   - Lock Now target apps selector & **Strict Mode** configuration card.
4. **Settings**
   - **Permission Health Panel:** Live status checks (Usage Access, Accessibility Service, Display Over Other Apps, Notifications, Unrestricted Battery) with 1-tap deep links to Android Settings.
   - Global defaults (default block, grace window, cooldown, reminders, emergency passes).
   - Weekly summary notification settings (enable/disable, day of week, delivery time) & excluded system apps for screen time totals.
   - Daily reset hour (default `00:00`).
   - Backup & Restore (export/import rules as JSON).

### First-Run Onboarding
Guided 4-step setup explaining in plain English *why* each permission is needed, verifying each permission automatically on resume:
1. Usage Access (`PACKAGE_USAGE_STATS`) — accurate daily time & usage breakdown.
2. Accessibility Service — instant foreground app detection & block enforcement.
3. Display Over Other Apps (`SYSTEM_ALERT_WINDOW`) — smooth lock screen presentation.
4. Notifications & Battery Optimization Exemption — reliable haptic reminders and background stability.

---

## 8. Technical Architecture

### 8.1 Tech Stack
- **Language:** Kotlin (Coroutines + Flow)
- **UI:** Jetpack Compose + Material 3 (`androidx.compose.material3`)
- **Widgets:** Jetpack Glance (`androidx.glance:glance-appwidget`, `glance-material3`)
- **Database:** Room (`androidx.room`) + DataStore Preferences
- **DI:** Hilt (with KSP) or lightweight manual `AppContainer` (Hilt recommended for clean service/worker injection)
- **Background Scheduling:** `AlarmManager` (`setExactAndAllowWhileIdle`) + `WorkManager` (widget refresh / cleanup)
- **SDK Targets:** `minSdk = 26` (Android 8.0), `compileSdk = 35`, `targetSdk = 35`

### 8.2 System Architecture

```mermaid
flowchart TD
    AS["CadenceAccessibilityService\n(Foreground pkg detector)"] --> SE["SessionEngine\n(StateFlow + Monotonic Clock)"]
    BR["Screen / Boot / Alarm\nBroadcastReceivers"] --> SE
    US["UsageStatsManager\n(Daily reconciliation)"] --> SE
    SE --> DB[("Room Database\nRules, Schedules, Sessions")]
    SE --> NOTIF["Reminder & Haptics Manager\n(Notifications + VibrationEffect)"]
    SE --> BLOCK["BlockActivity\n(Full-screen Lock + Hold Unlock)"]
    SE --> WIDGET["Glance Widgets\n(Quick Lock & Today Dashboard)"]
    UI["Compose UI\n(Today / Apps / Schedules / Settings)"] <--> DB
    UI <--> SE
```

### 8.3 Key Android Permissions & Manifest Requirements
- `BIND_ACCESSIBILITY_SERVICE` — real-time foreground package detection & `GLOBAL_ACTION_HOME`.
- `PACKAGE_USAGE_STATS` — reading installed app usage stats for reconciliation & initial history.
- `SYSTEM_ALERT_WINDOW` — launching `BlockActivity` reliably from background on Android 10+.
- `POST_NOTIFICATIONS` — heads-up pre-expiry reminders and optional persistent active-session notification (Android 13+).
- `VIBRATE` — custom haptic reminder patterns.
- `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` — exact schedule start/end and cooldown expiry triggers.
- `QUERY_ALL_PACKAGES` — listing user-installed launcher apps (personal sideloaded app).
- `RECEIVE_BOOT_COMPLETED` — restoring active schedules, Lock Now, and cooldowns after reboot.
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` — preventing OEM background kills (Samsung/OnePlus/Xiaomi/Pixel).

### 8.4 Core Data Model (Room Entities)
- `AppRuleEntity`: `packageName` (PK), `isEnabled`, `dailyLimitSec`, `sessionBlockSec`, `graceWindowSec`, `cooldownSec`, `remindersEnabled`, `reminderMode`, `reminderLeadTimesCsv`, `customEmergencyPasses`.
- `LockProfileEntity`: `id` (PK), `name`, `isEnabled`, `colorToken`, `iconName`.
- `ScheduleWindowEntity`: `id` (PK), `profileId` (nullable), `packageName` (nullable), `daysBitmask`, `startMinuteOfDay`, `endMinuteOfDay`.
- `ProfileAppCrossRef`: `profileId`, `packageName`.
- `DailyUsageEntity`: `dateKey` (`YYYY-MM-DD`), `packageName`, `totalForegroundSec`, `blocksCompleted`, `emergencyPassesUsed`.
- `AppRuntimeStateEntity`: `packageName` (PK), `activeBlockElapsedSec`, `lastBackgroundElapsedMs`, `cooldownUntilEpochMs`, `emergencyUnlockUntilEpochMs`.
- `GlobalLockState` (DataStore): `lockNowActive`, `lockNowUntilEpochMs`, `strictModeEnabled`, `dailyResetMinute`, `defaultBlockSec`, `defaultGraceSec`, `defaultCooldownSec`, `defaultDailyPasses`.

### 8.5 Ultra-Lightweight & Minimal-Battery Architecture
Battery efficiency is a first-class requirement:
- **Zero-cost screen time metrics:** All-app daily & weekly screen time charts read directly from Android's system-maintained `UsageStatsManager` on demand (and once a week for the weekly digest) — zero custom background polling required.
- **Event-driven AccessibilityService:** Subscribe **only** to `TYPE_WINDOW_STATE_CHANGED` with `flags = 0` (no `flagRetrieveInteractiveWindows`, no `canRetrieveWindowContent`, no view-hierarchy traversal). Immediately early-return on launcher, SystemUI, IME, or any package with no active rule/Lock Now.
- **Zero 1-second background polling loops:** Even while a tracked app is open, do **not** wake up every second in the background. Instead, compute the exact monotonic deadline for the next reminder and block/daily expiry, and schedule a single `Handler.postDelayed` / coroutine `delay(exactMillis)` (cancelled immediately if the user leaves the app or turns the screen off). Live 1-second UI countdowns run *only* while Cadence's own UI or `BlockActivity` is visible on screen.
- **No permanent foreground service:** Rely on the system-bound `AccessibilityService` + `AlarmManager` (`setExactAndAllowWhileIdle` only when an active schedule/cooldown/Lock Now needs an exact transition) + `WorkManager` (for the weekly summary digest).
- **Minimal app footprint:** Zero `INTERNET` permission, no analytics/crash SDKs, no heavy third-party libraries, and R8 minification + resource shrinking enabled for release APKs.
- **OEM Reliability Helper:** Surface a one-tap battery optimization exemption helper in Settings for devices with aggressive app killers (Samsung/OnePlus/Xiaomi).

---

## 9. Phased Implementation Plan

### Phase 1 — Foundation & Project Setup
- Initialize clean Gradle / Kotlin / Jetpack Compose / Material 3 Android project in `D:\fun\appdev\Cadence` (no `INTERNET` permission, R8-ready).
- Set up Room database, DataStore preferences, and core repositories.
- Build Onboarding permission checklist & Settings permission health screen.
- Build **Today & Screen Time Insights** (powered by `UsageStatsManager` for all-app daily/weekly breakdowns) + Installed Apps picker + App Rule Editor UI.

### Phase 2 — Ultra-Lightweight Session Engine & Block Enforcement
- Implement lean `CadenceAccessibilityService` (`TYPE_WINDOW_STATE_CHANGED` only, screen on/off receiver, fast package filter).
- Implement event-driven `SessionEngine` state machine (exact monotonic deadlines with zero background polling, grace window, block reset, daily totals, cooldowns, reboot persistence).
- Build `BlockActivity` with live countdown, reason display, Go Home action, and 10s hold-to-unlock emergency pass mechanism.
- Add unit tests for the timing state machine (grace window boundary, overnight reset, daily budget < block length, cooldown transitions).

### Phase 3 — Reminders, Haptics, Weekly Digest, Schedules & Lock Now
- Implement heads-up pre-expiry notification channel + custom `VibrationEffect` haptic patterns.
- Implement customizable **Weekly Screen Time Summary Notification** (`WorkManager` + `UsageStatsManager` 7-day report).
- Implement reusable Lock Profiles + per-app schedules + `AlarmManager` exact boundary triggers.
- Implement one-tap **Lock Now** (toggle + quick timers) and **Strict Mode** enforcement guards.

### Phase 4 — Widgets, Quick Settings Tile & Polish
- Build Jetpack Glance **Quick Lock** widget (`2×1` & `4×1`).
- Build Jetpack Glance **Cadence Today** dashboard widget (`4×2` resizable) with on-event updates (no frequent widget polling).
- Add Quick Settings Tile for Lock Now.
- Add JSON rule backup/restore, release APK shrinking, and real-device battery & enforcement testing via USB/ADB.
