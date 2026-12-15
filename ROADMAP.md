# Cadence — Feature Roadmap & Design Ideas

This document captures upcoming feature concepts for **Cadence** while keeping the app true to its core principles: **100% offline**, **zero AccessibilityService** (banking & UPI safe), **tiny APK footprint**, **minimal visual clutter**, and **zero-jank performance**.

> Note: Cadence intentionally stays focused on **attention, screen-time insights, and phone boundaries** — complementing (rather than duplicating) dedicated habit trackers or to-do apps.

---

## Priority 1: Scheduled Focus & Day Timeline ("Focus Schedule")

Turn Focus Mode from a manual toggle into an **automatic daily rhythm** that locks and unlocks the right apps across your day without you having to remember.

### What It Looks Like (UX Concept)
- **Home Screen (Zero Clutter):**
  - When Focus is idle and a schedule is upcoming, the Focus card simply shows a quiet subtitle:  
    `Next · Deep Work at 9:30 AM`
  - The moment a scheduled block begins, the Home Focus card, home screen widgets (with 60fps cosmic particles), and the unified live notification automatically shift into **Focus active**:  
    `Deep Work · 1h 42m left` · `Ends 1:00 PM · Allow 4 apps`
- **Day Timeline Screen (`⋮ → Schedules`):**
  - A clean vertical **24-hour Day Rhythm view** (morning → night) with subtle colored left accent bars showing each fixed block for the day:
    - `07:00 – 08:00` · **Morning Workout** *(Allow only: Spotify, Clock, Phone)*
    - `09:30 – 13:00` · **Deep Work** *(Block: Social group, YouTube, Swiggy)*
    - `14:30 – 17:30` · **Afternoon Sprint** *(Allow only: Teams, Outlook, Chrome, Phone)*
    - `23:00 – 07:00` · **Sleep** *(Allow only: Essentials)*
  - Day-of-week filter strip (`M T W T F S S`) at the top so weekday and weekend schedules stay distinct and immediately inspectable.
  - Tap `+ Add block` to open a compact full-screen editor using the existing **haptic wheel pickers** (`Start` → `End`, overnight spans supported) and **prefix-ranked app/group selector**.

### Behavioral Details & Edge Cases
- **Auto-Arm & Auto-Release:** Exact boundaries scheduled via `AlarmManager` (zero polling when idle). Automatically survives 12:00 AM midnight rollovers and phone reboots.
- **Optional 5-Minute Heads-Up:** Gentle haptic nudge (`"Deep Work starts in 5m"`) so you aren't abruptly cut off mid-message.
- **Skip Today / Pause Once:** One-tap **"Skip today"** on an upcoming block (e.g., on a holiday) without editing your recurring weekly schedule.
- **Manual Focus Precedence:** If you manually start a 25m Focus session during an idle gap, it runs normally; if a scheduled block starts while manual Focus is active, the stricter rule applies until both end.
- **Strict Mode Integration:** When Strict Mode is enabled, an active scheduled Focus block cannot be ended early or edited until its end time passes.
- **Zero Extra Permissions:** Reuses `UsageStatsManager`, `AlarmManager`, `CadenceMonitorService`, and Room — negligible APK size impact.

---

## Priority 2: Shared App-Group Budgets

Prevent "app hopping" (hitting a limit on X and immediately switching to Instagram or YouTube) by pooling related apps under a single shared allowance.

### What It Looks Like (UX Concept)
- **Create Named Groups** (with quick starter templates: *Social*, *Video*, *Food & Shopping*, *Games*):
  - Example: **Social** (`X`, `Instagram`, `Threads`, `Reddit`)
    - **Shared Daily Cap:** `45m / day` combined across all 4 apps
    - **Shared Session Block:** `10m` block · `15s` grace · `15m` cooldown
- **Pooled Pacing in Action:**
  - Use Instagram for 6 minutes → switch straight to X → Cadence continues the **same Social block** with **4 minutes left** (no free reset from hopping apps).
  - Once the 10-minute Social block expires, **every app in the Social group** enters the 15-minute cooldown together.
- **UI Placement (Clean & Non-Cluttered):**
  - Groups appear cleanly at the top of `All apps` (or as a compact stacked-icon row `[X][IG][YT] Social · 22m / 45m`) and can be selected as a single checkbox inside **Focus Schedules** (*"Block Social during Deep Work"*).
- **Precedence With Individual App Timers:**
  - If an app has both its own timer (e.g., Instagram `20m/day`) and a group timer (Social `45m/day`), **strictest wins** (`min(appRemaining, groupRemaining)`).

---

## Additional Future Ideas (v2 / v3 Backlog)

Curated ideas that deepen Cadence without adding bloat or breaking the minimal design:

### 1. Named Focus Presets (*Work*, *Study*, *Gym*, *Night*)
- Save 2–4 named Focus configurations (mode + apps/groups + default duration) and switch your 1-tap Focus preset directly from Home, the widget subtitle, or Quick Settings — no more editing one global Focus config every time your context changes.

### 2. Focus History & "Days Within Budget" in Metrics
- Log completed Focus sessions and daily budget adherence locally in Room.
- Surface positive momentum in Metrics alongside screen time:
  - **Focused hours this week** (scheduled + manual Focus)
  - **Budget streak** (consecutive days staying under your daily caps without emergency passes)
  - **Focus completion rate** (finished vs. ended early)

### 3. Weekday vs. Weekend Budgets
- Let any app timer or App Group optionally define separate **Mon–Fri** vs. **Sat–Sun** caps and session blocks (e.g., Social `35m/day` on weekdays, `1h 15m/day` on weekends).

### 4. Phone Pickups (Unlocks) & First/Last Use in Metrics
- Count screen unlocks via `ACTION_USER_PRESENT` (zero background polling cost).
- Show **Pickups today / 7-day average**, **First pickup time**, and **Last screen use** inside Metrics — one of the strongest signals of phone compulsion alongside App Opens.

### 5. Intentional Friction Unlock (Emergency Pass v2)
- Upgrade the emergency pass from a passive 10-second hold to configurable friction:
  - **Quick intention prompt:** Type a short reason (*"Checking a DM"*, *"OTP"*) before unlocking +3m.
  - **Calm breathing ring:** 15-second guided inhale/exhale before the button activates.
- Optional local log of your emergency-pass reasons so you can spot patterns at the end of the week.

### 6. Smart Escalating Cooldowns
- Gently slow down binge loops: e.g., after block #1 → `10m` cooldown, block #2 → `20m` cooldown, block #3+ → `30m` cooldown (resets automatically at midnight).

### 7. Gentle Wind-Down & Bedtime Cue
- Pair a recurring Sleep Focus Schedule with an optional soft haptic + notification 15 minutes beforehand (*"Sleep lock begins at 11:00 PM"*) so wrapping up feels calm instead of jarring.

### 8. Micro-Reflection Tag on Mindful Pause *(Optional)*
- On the 5-second Mindful Pause screen (after >10 opens of a timed app), offer 3 tiny one-tap chips: **Need it** · **Message** · **Bored**.
- Aggregates locally in per-app detail (*"68% of Instagram opens this week were Bored"*) — zero text typing, high self-awareness.

### 9. Widget Preset Quick-Switcher & Schedule Preview
- Show the active or next scheduled Focus block right in the widget header (`Deep Work · 1h 12m left` or `Next · Sleep 11 PM`) and let a tap on the header cycle saved Focus presets.

---

## Proposed Build Order

| Phase | Scope | Why First |
| :--- | :--- | :--- |
| **Phase A** | **Shared App-Group Budgets** + **Named Focus Presets** | Groups become reusable building blocks for schedules & Focus |
| **Phase B** | **Scheduled Focus & Day Timeline** | Automates your entire day using those groups & presets |
| **Phase C** | **Focus History, Pickups & Weekday/Weekend Rules** | Completes the analytics loop with positive streaks & context-aware limits |
| **Phase D** | **Intentional Friction Unlock & Escalating Cooldowns** | Optional behavioral polish for heavy-use days |
