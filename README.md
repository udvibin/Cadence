# Cadence

An ultra-lightweight, 100% offline Android screen time and intentional app-pacing upgrade to Digital Wellbeing — built in native Kotlin & Jetpack Compose.

Cadence pairs all-app daily, weekly, and per-app hourly screen time analytics (with **app open counts**) with **session blocks**, **grace windows**, **cooldowns**, **Mindful Pause**, **timed Focus Sessions (Allow-only & Block-selected)**, **scheduled lock profiles**, and **native RemoteViews home screen widgets** with fluid 60fps cosmic Focus particles — all packed into a **1.47 MB** R8-minified release APK with **zero `INTERNET` permission** and **zero `AccessibilityService`** (fully compatible with banking and UPI apps).

---

## Key Features

### Screen Time, Open Counts & Deep Insights
- **Interactive Donut Ring & Open Counts** — Tap any slice or legend item on the home hub to highlight its exact duration and percentage; tap the center to configure that app's timer directly. Live daily and per-app **open counts** appear on Home, in Metrics, and on the widget.
- **Per-Activity Screen Time Engine** — Tracks per-`(package, activity)` foreground spans with cross-midnight lookback so multi-activity apps stay accurate alongside Digital Wellbeing.
- **Stacked 7-Day Metrics & Insights** — Intuitive **`Daily` / `7-day`** toggle paired with a **stacked multi-color 7-day bar chart** (top 3 weekly apps + Other), **Top 5 apps** with expandable full list, a **7-day App Opens chart**, and a **2×2 Insights grid** (*Avg per open*, *Peak hour*, *Most opened*, *Pacing*).
- **Per-App Day-by-Day Breakdown** — Tap any app in Metrics to open its dedicated detail screen with a 7-day date selector strip, `Daily` / `Weekly` switch, **24-hour screen time histogram**, direct **App timer** shortcut, and **24-hour app opens histogram**.
- **Weekly Screen Time Summary Notification** — Automated local weekly digest summarizing total screen time, daily average, week-over-week delta, and top apps (customizable delivery day & time, plus instant preview).

### Intentional Session Pacing & Mindful Pause
- **Daily Caps + Session Blocks** — Combine a total daily limit (e.g., 45m/day) with short focused blocks (e.g., 5m per session) so you don't burn an entire day's allowance in one scroll session.
- **Mindful Pause (Timed Apps, >10 Opens)** — Whenever you open a **timed app** more than 10 times in a day (configurable threshold & toggle in Settings), Cadence shows a calm 5-second breathing pause with your daily open count and an instant **Never mind — Go Home** exit before letting you continue.
- **Configurable Grace Window** — Briefly switching away and returning within your grace window (e.g., 10–15s) resumes the active block seamlessly instead of resetting the clock.
- **Post-Block Cooldowns** — Optional calm cooldown period between blocks before an app unlocks again.
- **Pre-Expiry Nudges** — Automatic gentle haptics + heads-up notification before a block or daily cap ends, which disappears immediately as soon as you close the app.

### Focus Mode, Schedules & Fluid Animated Widgets
- **Full-Screen Focus Settings & Ranked Search** — Configure Focus session length (haptic wheel/numpad or *Until off*), choose **Allow only** (essentials like Phone, Settings, Launcher, Clock, Contacts, Camera & Cadence remain safety-exempt) or **Block selected**, and find apps instantly with prefix-ranked search (`exact` → `prefix` → `word-prefix` → `substring`).
- **One-Tap Focus Across Midnight** — Activate Focus from Home, either widget, or Quick Settings. Sessions persist reliably across 12:00 AM date rollovers and post a unified **live countdown notification** (large tabular countdown on top, `"Ends h:mm a · ..."` below, plus **End Focus** action).
- **Native Home Screen Widgets (`Cadence Today` & `Cadence Focus`)** — Zero-Glance native `RemoteViews` widgets modeled cleanly after Digital Wellbeing with live Day/Night picker previews, top-3 app bars with open counts, spinning refresh indicator, and **60fps RenderThread-animated cosmic aurora & drifting bokeh particles** when Focus is active.
- **Reusable Lock Profiles & Per-App Schedules** — Group apps onto shared schedules (includes **Night** and **Work** templates) with overnight span support, or attach custom lock windows to individual apps.
- **Friction-Based Emergency Passes & Strict Mode** — Optional 10-second hold-to-unlock emergency extensions with daily pass budgets, or **Strict Mode** to disable emergency passes and lock Focus settings while a timed session is running.
- **Local JSON Backup & Restore** — Export and restore all app rules, schedules, profiles, and preferences offline.

### Editorial Minimal Design
- **Warm Editorial Sand** & **Midnight Dark** themes (plus System auto) with bundled offline **Outfit** and **Plus Jakarta Sans** variable fonts.
- **Crisp Haptic Wheel & Numpad Pickers** — Scroll-wheel duration pickers using pre-allocated `PRIMITIVE_CLICK` (`0.85f`) / `EFFECT_CLICK` mechanical haptics, or tap the center number to type directly with the Android numeric keypad.
- **Zero Fluff** — No bottom navigation bar, scrolling top headers, spinning refresh indicators, unboxed adaptive app icons, and a serene collapsible Settings screen.

---

## Minimal Banking-Safe Permissions (Zero Accessibility)

Cadence intentionally **does not declare `BIND_ACCESSIBILITY_SERVICE`** so banking and UPI apps (e.g., HSBC, GPay, PhonePe, Paytm) work without security warnings or payment blocks.

Cadence requests **only 3 user-facing permissions** (plus silent install-time `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE`, and scoped `<queries>` limited strictly to launchable apps and the home launcher):

1. **Usage Access** (`PACKAGE_USAGE_STATS`) — Powers daily/weekly/hourly screen time analytics and banking-safe foreground app detection.
2. **Display over other apps** (`SYSTEM_ALERT_WINDOW`) — Allows Cadence to snap the full-screen lock or Mindful Pause shield immediately over a locked app (Cadence never draws floating overlays over unlocked or banking apps).
3. **Notifications** (`POST_NOTIFICATIONS`) — Live Focus countdown, pre-expiry heads-up reminders, and the weekly screen time digest.

Intentionally **omitted**: `INTERNET`, `ACCESS_NETWORK_STATE`, `BIND_ACCESSIBILITY_SERVICE`, `SCHEDULE_EXACT_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, and `QUERY_ALL_PACKAGES`.

---

## Performance & Size Architecture

Cadence is engineered to stay tiny, snappy, and battery-light:

| Optimization | Implementation | Impact |
| :--- | :--- | :--- |
| **1.47 MB Release APK** | R8 full mode + DEX startup optimization, resource shrinking, `en`-only resources, native `RemoteViews` widgets (no Glance runtime), no `WorkManager`, no `material-icons-extended` (replaced with ~3 KB inline `CadenceIcons`) | **1.47 MB** (`1,538,329` bytes) release APK |
| **Adaptive Zero-Alloc Monitor** | `CadenceMonitorService` reuses a single `UsageEvents.Event` per tick, polls `100ms` only on the launcher while a lock is armed (catching locked taps mid-animation), `250ms` inside apps when armed, `400ms` for calm timers, **0ms** while screen is off/locked, and **stops completely** when idle | Instant lock interception with minimal battery impact |
| **Unified Single Notification** | Reuses the Focus countdown notification (`id=8901`) as the foreground service notification when Focus is active; uses a silent `IMPORTANCE_MIN` / `VISIBILITY_SECRET` channel (`Background monitor`) with a 1-tap **Hide** link in Settings when Focus is off | Zero duplicate notifications and 0 notifications when idle |
| **Single-Pass Screen Time** | 14-day `UsageEvents` partitioned into previous-week, 7 daily buckets, top-3 segments, open counts, and peak hour in **1 Binder IPC call** (cached 60s) | Instant Home resume & fast Metrics loads |
| **Zero-Jank UI & 60fps Widget** | Off-main-thread 96px icon decoding with 120-entry `ImageBitmap` `LruCache`, zero-transition `BlockActivity` snap-in, and GPU RenderThread `AnimatedVectorDrawable` widget particles | Smooth 60/120fps scrolling & fluid widget motion |
| **100% Offline Privacy** | Manifest intentionally declares **no `INTERNET` permission** | All data stays strictly on-device |

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material 3, Custom Variable Typography (`Outfit` + `Plus Jakarta Sans`)
- **Persistence:** Room (SQLite + KSP), Jetpack DataStore Preferences
- **Android Platform:** `UsageStatsManager`, `AlarmManager`, `TileService` (Quick Settings), Native `AppWidgetProvider` / `RemoteViews` + `AnimatedVectorDrawable`
- **Min / Target SDK:** Android 8.0 (API 26) / Android 15 (API 35)

---

## Build & Install

### Prerequisites
- JDK 17
- Android SDK (API 35)

### Build Commands
```powershell
# Run JVM unit tests (23 tests: SessionEngine, ScreenTimeAggregator, ScheduleEvaluator, AppSearchMatcher)
.\gradlew.bat testDebugUnitTest --no-daemon

# Build R8-minified, resource-shrunk Release APK (1.47 MB)
.\gradlew.bat assembleRelease --no-daemon
```

The release APK is generated at:
`app/build/outputs/apk/release/app-release.apk`

### Sideload via ADB
```powershell
adb install -r app/build/outputs/apk/release/app-release.apk
```

After launching Cadence, grant **Usage Access**, **Display over other apps**, and **Notifications** from onboarding or **Settings → Permissions**. *(Optional: tap **Settings → Background monitor icon → Hide** to hide the silent monitor channel in One UI / Android notification settings while keeping Focus and reminder notifications visible.)*

---

## Project Structure

```text
app/src/main/java/com/cadence/app/
├── CadenceApp.kt & CadenceContainer.kt   # Manual DI container, engine wiring, unified notifications & widget sync
├── data/
│   ├── db/                               # Room entities, DAOs & CadenceDatabase
│   ├── prefs/                            # DataStore GlobalSettings store
│   ├── InstalledAppsRepository.kt        # Launchable apps + off-main-thread 96px ImageBitmap LruCache
│   ├── ScreenTimeRepository.kt           # Single-pass UsageEvents daily, weekly & 24h per-app analytics
│   └── BackupManager.kt                  # Offline JSON export & import
├── domain/
│   ├── Models.kt                         # Immutable models & duration formatting helpers
│   ├── SessionEngine.kt                  # Pure Kotlin state machine (blocks, grace, cooldowns, caps, rollover)
│   ├── ScheduleEvaluator.kt              # Day-bitmask & overnight schedule evaluation
│   ├── UsageEventAggregator.kt           # Pure per-activity UsageEvents & 24h histogram aggregator
│   └── AppSearchMatcher.kt               # Prefix-first ranked app search matcher
├── service/
│   ├── CadenceMonitorService.kt          # Zero-Accessibility adaptive foreground monitor (100ms turbo / 0ms screen-off)
│   ├── AlarmScheduler.kt                 # Zero-WorkManager alarms (Focus expiry, schedules, weekly digest)
│   ├── CadenceReceivers.kt               # BootReceiver (boot/midnight/clock) & CadenceAlarmReceiver
│   ├── ReminderManager.kt                # Unified Focus countdown, pre-expiry nudges, haptics & weekly summary
│   └── LockNowTileService.kt             # Quick Settings tile
├── ui/
│   ├── MainActivity.kt & BlockActivity.kt
│   ├── CadenceViewModel.kt
│   ├── components/                       # CadenceIcons, DonutRing, StackedWeeklyBarChart, HourlyHistogram, HapticTimePicker
│   ├── screens/                          # Today, Metrics, AppDetail, FocusSettings, AllApps, Schedules, Settings, Onboarding
│   └── theme/                            # Warm Sand & Midnight Dark palettes + variable font typography
└── widget/                               # Native RemoteViews TodayDashboard & QuickLock widgets + 60fps particle AVD
```

For full behavioral specifications and state-machine details, see [SPEC.md](SPEC.md).
