# Cadence

An ultra-lightweight, 100% offline Android screen time and intentional app-pacing upgrade to Digital Wellbeing — built in native Kotlin & Jetpack Compose.

Cadence pairs all-app daily and weekly screen time analytics (with **app open counts**) with **session blocks**, **grace windows**, **cooldowns**, **Mindful Pause**, **timed Focus Sessions (Allow-only & Block-selected)**, **scheduled lock profiles**, and **interactive Jetpack Glance home screen widgets** — all packed into a **~2.2 MB** R8-minified release APK with **zero `INTERNET` permission** and **zero background polling**.

---

## Key Features

### Screen Time, Open Counts & Weekly Insights
- **Interactive Donut Ring & Open Counts** — Tap any slice or legend item on the home hub to highlight its exact duration and percentage; tap the center to configure that app's timer directly. Live daily and per-app **open counts** appear right on Home and in Metrics.
- **Per-Activity Screen Time Engine** — Tracks per-`(package, activity)` foreground spans with cross-midnight lookback so multi-activity apps stay accurate alongside Digital Wellbeing.
- **7-Day Bar Chart & Per-Day Breakdown** — Digital Wellbeing-inspired vertical bar graph with week-over-week comparison, daily average, open totals, and tap-to-inspect per-day app usage.
- **Weekly Screen Time Summary Notification** — Automated local weekly digest summarizing total screen time, daily average, week-over-week delta, and top apps (customizable delivery day & time, plus instant preview).

### Intentional Session Pacing & Mindful Pause
- **Daily Caps + Session Blocks** — Combine a total daily limit (e.g., 45m/day) with short focused blocks (e.g., 5m per session) so you don't burn an entire day's allowance in one scroll session.
- **Mindful Pause (>10 Opens)** — Anytime you open an app more than 10 times in a day (configurable threshold & toggle in Settings), Cadence gently shows a 4-second breathing pause with your daily open count and an instant **Never mind — Go Home** exit before letting you continue.
- **Configurable Grace Window** — Briefly switching away and returning within your grace window (e.g., 10–15s) resumes the active block seamlessly instead of resetting the clock.
- **Post-Block Cooldowns** — Optional calm cooldown period between blocks before an app unlocks again.
- **Pre-Expiry Nudges** — Automatic gentle haptics + heads-up notification before a block or daily cap ends, which disappears immediately as soon as you close the app.

### Focus Mode, Schedules & Clean Widgets
- **One-Tap Focus Sessions (Allow-only & Block-selected)** — Configure your session length (via haptic wheel/numpad or Until off) and mode once inside Focus Settings: **Allow only** locks every app except chosen essentials (Phone, Settings, Launcher, Clock, Contacts, Camera & Cadence stay safety-exempt), or **Block selected** locks only chosen distractions. Turning Focus on from Home, either widget, or Quick Settings activates your saved session in 1 tap, shifts the card & widgets into Focus Indigo, and posts a zero-polling **persistent live countdown notification** (with an **End Focus** action).
- **Minimal Home Screen Widgets with Live Previews** — Two bubble-free Jetpack Glance widgets (**Cadence Focus** and **Cadence Today**) with real Day/Night picker previews, dramatic full-card Focus color shift, top-app screen time & opens, and instant 1-tap Focus toggle. Tapping the widget opens Cadence.
- **Reusable Lock Profiles & Per-App Schedules** — Group apps onto shared schedules (includes quick **Night** and **Work** templates) with overnight span support, or attach custom lock windows to individual apps.
- **Friction-Based Emergency Passes & Strict Mode** — Optional 10-second hold-to-unlock emergency extensions with daily pass budgets, or **Strict Mode** to disable emergency passes and block rule edits while locked.
- **Local JSON Backup & Restore** — Export and restore all app rules, schedules, profiles, and preferences offline.

### Editorial Minimal Design
- **Warm Editorial Sand** & **Midnight Dark** themes (plus System auto) with bundled offline **Outfit** and **Plus Jakarta Sans** variable fonts.
- **Tactile Haptic Wheel & Numpad Pickers** — Scroll-wheel duration pickers firing `CLOCK_TICK` haptics, or tap the center number to type directly with the Android numeric keypad.
- **Zero Fluff** — No bottom navigation bar, scrolling top headers, unboxed adaptive app icons, 3-row app timer sheet with collapsible `More options`, and a serene 6-row Settings screen.

---

## Minimal Permissions (Strictly What's Needed)

Cadence requests **only 3 user-facing permissions** (plus silent install-time `VIBRATE` and `RECEIVE_BOOT_COMPLETED`, and scoped `<queries>` limited strictly to launchable apps and the home launcher):

1. **Usage Access** (`PACKAGE_USAGE_STATS`) — On-demand daily & 7-day screen time charts.
2. **Accessibility Service** (`canRetrieveWindowContent="false"`, `typeWindowStateChanged` only) — Instant zero-polling app-switch detection and BAL-compliant lock screen launch.
3. **Notifications** (`POST_NOTIFICATIONS`) — Pre-expiry heads-up reminders (auto-dismissed the moment you close the app) and the weekly screen time digest.

Intentionally **omitted**: `INTERNET`, `ACCESS_NETWORK_STATE`, `SYSTEM_ALERT_WINDOW`, `SCHEDULE_EXACT_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `FOREGROUND_SERVICE`, and `QUERY_ALL_PACKAGES`.

---

## Performance & Size Architecture

Cadence is engineered to stay imperceptible in battery usage and instant in everyday interaction:

| Optimization | Implementation | Impact |
| :--- | :--- | :--- |
| **Tiny Release APK** | R8 full mode, resource shrinking, `en`-only resources, removed `WorkManager` & `material-icons-extended` (replaced with ~3 KB inline `CadenceIcons`) | **~2.20 MB** release APK (down from 18.47 MB debug baseline) |
| **Zero Background Polling** | `AccessibilityService` listens strictly to `typeWindowStateChanged` (`canRetrieveWindowContent="false"`); exact wakeups via `AlarmManager` only | Near-zero idle CPU & battery drain |
| **Single-Pass Screen Time** | 14-day `UsageEvents` partitioned into previous-week + 7 daily buckets in **1 Binder IPC call** (lazy-loaded & cached 60s) | Instant Home resume & fast Metrics loads |
| **Zero-Jank Scrolling** | Off-main-thread 96px icon decoding with 120-entry `ImageBitmap` `LruCache`, top-app prefetch, and virtualized `LazyColumn` | Smooth 60/120fps scrolling |
| **Isolated Recomposition** | 1-second Focus countdown isolated inside `FocusLockCard`; synchronous widget refreshes on widget actions & 250ms debounced sync from in-app changes | Instant widget responsiveness & zero redundant IPC |
| **100% Offline Privacy** | Manifest intentionally declares **no `INTERNET` permission** | All data stays strictly on-device |

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material 3, Custom Variable Typography (`Outfit` + `Plus Jakarta Sans`)
- **Persistence:** Room (SQLite + KSP), Jetpack DataStore Preferences
- **Android Platform:** `AccessibilityService`, `UsageStatsManager`, `AlarmManager`, `TileService` (Quick Settings), Jetpack Glance (`AppWidget`)
- **Min / Target SDK:** Android 8.0 (API 26) / Android 15 (API 35)

---

## Build & Install

### Prerequisites
- JDK 17
- Android SDK (API 35)

### Build Commands
```powershell
# Run JVM unit tests (SessionEngine & ScheduleEvaluator)
.\gradlew.bat testDebugUnitTest --no-daemon

# Build R8-minified, resource-shrunk Release APK (~2.20 MB)
.\gradlew.bat assembleRelease --no-daemon
```

The release APK is generated at:
`app/build/outputs/apk/release/app-release.apk`

### Sideload via ADB
```powershell
adb install -r app/build/outputs/apk/release/app-release.apk
```

> **Android 13+ Sideload Note (Accessibility Service):**  
> When installing an APK outside the Play Store on Android 13+, Android restricts Accessibility access by default. To enable Cadence's app-switch detector:
> 1. Open **Settings → Apps → Cadence → ⋮ (top right) → Allow restricted settings**.
> 2. Open **Settings → Accessibility → Cadence** and turn it on.

---

## Project Structure

```text
app/src/main/java/com/cadence/app/
├── CadenceApp.kt & CadenceContainer.kt   # Manual DI container, engine wiring & debounced widget sync
├── data/
│   ├── db/                               # Room entities, DAOs & CadenceDatabase
│   ├── prefs/                            # DataStore GlobalSettings store
│   ├── InstalledAppsRepository.kt        # Launchable apps + off-main-thread 96px ImageBitmap LruCache
│   ├── ScreenTimeRepository.kt           # Single-pass UsageEvents daily & weekly analytics
│   └── BackupManager.kt                  # Offline JSON export & import
├── domain/
│   ├── Models.kt                         # Immutable models & duration formatting helpers
│   ├── SessionEngine.kt                  # Pure Kotlin state machine (blocks, grace, cooldowns, caps)
│   └── ScheduleEvaluator.kt              # Day-bitmask & overnight schedule evaluation
├── service/
│   ├── CadenceAccessibilityService.kt    # Event-only app switch listener (no content reading)
│   ├── AlarmScheduler.kt                 # Zero-WorkManager exact alarms (Lock Now, schedules, weekly digest)
│   ├── CadenceReceivers.kt               # BootReceiver & CadenceAlarmReceiver
│   ├── ReminderManager.kt                # Pre-expiry nudges, haptic patterns & Weekly Summary notification
│   └── LockNowTileService.kt             # Quick Settings tile
├── ui/
│   ├── MainActivity.kt & BlockActivity.kt
│   ├── CadenceViewModel.kt
│   ├── components/                       # CadenceIcons, DonutRing, BarChart, HapticDurationPicker
│   ├── screens/                          # Today, Metrics, AllApps + RuleSheet, Schedules, Settings, Onboarding
│   └── theme/                            # Warm Sand & Midnight Dark palettes + variable font typography
└── widget/                               # Jetpack Glance QuickLock & TodayDashboard widgets
```

For full behavioral specifications and state-machine details, see [SPEC.md](SPEC.md).
