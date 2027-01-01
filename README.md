# Office Climate

**Current version: 1.7.0**, branch `claude/heater-control-v170`. `main` is still the old v0.6 demo. The sections below are a history, oldest first; where they conflict with this one, this one is right.

## How it works now
- **Readings:** reads TH06 and Office Heater through the Google Home SDK. While open, it checks every minute and forces a new reading every five. When closed, it checks about every 15 minutes if Android allows.
- **Outside temperature:** for a town chosen in Settings, from Open-Meteo.com (no key; free for non-commercial use, attribution required). Only the town's position is sent. Updated with each office reading, at most every 10 minutes, and hidden after three hours without an update.
- **Turn on / Turn off:** on the Home screen. On is for 30 minutes, 1 hour or 2 hours. Google Home holds a confirmed switch-off rule before the plug is switched on; if that cannot be set, the heater is not turned on. The schedule's temperature limit and finish time still apply. Off is immediate, and offers to pause the schedule if it could switch back on that day.
- **Schedule:** the app creates six rules in Google Home. Four run the working day; the two cold-protection rules stay off.
- **Holiday:** pauses the heating rules, switches the plug off, then pauses the shutoff rules. If the plug is not confirmed off, the shutoff rules stay on.
- **End holiday:** confirms the plug is off, then turns the saved schedule back on.

## Known limits
- Google only shows the app automations it created. Pause routines made in the Google Home app there.
- Set the Android battery setting to Unrestricted, or background checks may be delayed or skipped.
- The Russell Hobbs RHCVH4002 manual is recorded below as prohibiting external automatic switching. The schedule, and End holiday, switch the plug on automatically.
- The SDK archive must not be published. This repository was public on 27 December 2026 with the archive attached to its `office-climate-sdk-input` release.

## To check on the phone (v1.7.0)
- [ ] With a lamp: Turn on for 30 min switches it on, and it goes off at the time shown with the app closed.
- [ ] Turn off works straight away, and a "Heater timer" rule is not left in Google Home.
- [ ] Choosing a town shows a plausible outside temperature in the app and on all three widgets.
- [ ] The three widget sizes fit without cutting off text.
- [ ] The reading changes on refresh, and in the background with the app closed.
- [ ] The widget Refresh button updates the time shown.
- [ ] Holiday switches the plug off and pauses the rules in Google Home.
- [ ] End holiday turns the four working-day rules back on.

# Version history

## v0.2
Android commissioning preview only. It simulates the Monday–Thursday 08:30–17:30 heating schedule, supervised warm-up, 19°C setpoint, 17.5°C economy, 60-minute boost, holiday, virtual history and energy estimates. New sessions start off. No live switch commands, actual notifications or background thermostat control. The widget is a cached demo snapshot.

## Build
GitHub Actions > Office Climate Android. It runs 13 engine tests, Android lint, assembleDebug and verifies the signature, then publishes a ZIP artifact containing app-debug.apk. Debug keys may differ between runs; uninstall before updating if signatures mismatch. A local build requires Java 17, Gradle 8.9 and Android SDK 35.

## Setup
Follow the in-app Setup tab. Keep heater unplugged during commissioning; use a lamp. Pair Tapo P100 in Tapo and ZenithCove in Smart Life or Tuya Smart on 2.4 GHz Wi-Fi. Place sensor on an open shelf about 1.1–1.5 m above floor near seated area, away from heater airflow, direct sun, windows, exterior walls, doors and computer exhaust. Place heater on stable flat floor, at least 1 m from combustible materials or greater manual clearance. Use a suitable wall socket, no extension lead. Verify heater manufacturer explicitly permits external switching, actual wattage, independent safety cutoff, safe power recovery and independent plug auto-off. Portable heaters must not run unattended.

The read-only check requires always-on Home Assistant with TP-Link Smart Home and Tuya integrations, trusted HTTPS URL, token and entity IDs. Token is not saved. No HA mobile app needed. It reads a single snapshot, not a validated fresh sensor measurement. Do not expose HA directly to the internet for this preview. Device reports, safety checks and physical operation have not been verified. 

## v0.3 Jazzy
Neon aqua, pink, gold and violet cards, color-coded simulated status and new launcher icon. Three home widgets: Pocket 2×2, Strip 4×1 and Dashboard 4×2. Tap any to open the app; all are cached demo snapshots, not live temperature readings or controls. Widget dimensions depend on your launcher. No new heater commands. Debug signatures may differ from v0.2; uninstall old preview if Android rejects the update (local settings/history will be lost).

## v0.4
Normal startup shows disconnected devices and no invented readings. Simulation is opt-in in Settings and resets each launch; test history is separate and ephemeral. Four bottom tabs, compact dashboard, root-level system bar/cutout/keyboard insets. Device checks are one-off read-only snapshots; no real heater commands or armed schedule. Widgets are cached status only. Debug signing may require uninstalling v0.3.

## v0.5 Google Home setup
Preferred route is guided manual setup through Tapo, Smart Life and Google Home, with seven self-reported checks and app-launch shortcuts. No Google OAuth or direct Home API integration yet: SDK must be downloaded from authenticated developer portal and OAuth configured for the stable app signing certificate and test user. See https://developers.home.google.com/apis/android/sdk and https://developers.home.google.com/apis/android/oauth. Home Assistant is an optional read-only fallback. No heater-on commands, automated schedule or background data access. Test with a lamp only. Redesigned widgets remain cached snapshots and open the app. Debug signature may require reinstall.

## v0.6 – Google Home companion
Existing Google Home routines remain external; the Home APIs list only app-created automations. Confirm lamp tests, record actual manually observed temperature/humidity/plug state with timestamp, view up to 500 local observations and cached labelled widget. Local preferences do not change Google Home routines, including holiday/off. Simulation remains isolated. For direct API integration, download the official SDK after sign-in and supply the SDK files privately; configure OAuth with a stable signing certificate, Android package com.officeclimate, and the Google account as test user. The in-app fingerprint shows the current installed debug cert, not a promise of stable signing. First integration should be read-only device discovery and measurement; no heater commands or duplicated routines. No Home Assistant required for existing routines. 

## v0.7 SDK integration branch (uncompiled draft)
SDK 1.12.0 ships both play-services-home and play-services-home-types 17.12.0, supplied as a local Maven repository. Do not commit or publicly redistribute the SDK. The native read-only activity uses Google's consent UI and identifies supported temperature, humidity and on/off plug device types, showing timestamped SDK snapshots. It does not modify existing automations or send switch commands. Native code still needs a full SDK build and phone verification. Dashboard/widget wiring deliberately deferred until compatibility is proven.

Local build: JDK 17, Gradle 8.13, Android platform 36, extract the authorized SDK archive into home-sdk/ (com/ directly below home-sdk/). Run gradle :app:assembleDebug with OC_KEYSTORE and OC_STORE_PASSWORD set for a private stable development key (alias officeclimate). Never commit signing material. To use the optional private CI workflow, supply SDK as a private build input named home.android.sdk_1_12_0.zip on private release tag office-climate-sdk-input, only where the SDK licence permits your organization's internal build storage. Do not publish the archive or make the repo public. Configure the two private signing secrets in repository settings. Run existing Office Climate Android workflow on branch google-home-sdk-v07 manually. GitHub artifact contains APK only. Register com.officeclimate and that exact certificate SHA-1 as Android OAuth client and add your Google Home account as test user. No new Google Home hardware required for existing cloud routines.

## v0.7.1 diagnostic
Native screen now checks the installed Google Play services version (SDK 1.12 minimum 26.43.32), guards initialization and coroutine errors, and saves local exception types/stack frames without exception messages, credentials or household data. A previous crash report can be copied on next native screen launch; emulator smoke test exercises activity startup without consent or device commands. This is not a confirmed fix for the Samsung crash until runtime testing. Signing remains temporary unless stable secrets supplied; only register the actual certificate for any installed build.

## v0.7.2
Phone diagnostic NoSuchMethodError in zzbu.invokeSuspend line 5 matched to SDK bytecode invoking Mutex.unlock$default on the interface, whereas v0.7.1 APK defined it only on Mutex$DefaultImpls. Aligns all three coroutine dependencies to 1.11.0 as in Google's v1.12.0 sample app. CI verifies the required method definition in the actual APK before uploading; runtime smoke test still required. No new device commands. Signing still temporary if stable key not supplied.

## v0.7.3 (branch claude/sdk-linkage-v073)
Root cause and evidence are in INVESTIGATION.md. Summary: Google Home SDK 17.12.0 calls static interface methods (Mutex.unlock$default, Job.cancel$default) that exist only in kotlinx-coroutines builds compiled with Kotlin 2.2+ jvm-default (1.11.0+); its POM under-declares coroutines 1.7.3. v0.7.2's dependency change was the correct fix. The "same" failure reported against v0.7.2 carries coroutines 1.10.2 line numbers (CoroutineScheduler.kt:820), so it came from a 1.10.2 build: a stale persisted report or an install that never replaced v0.7.1 (CI keys change every run without signing secrets, so Android refuses the update).
- Diagnostics now include exception messages (sanitised), app version/build SHA/time, device, Play services, and a live coroutine-ABI probe; reports from older builds are discarded.
- The native screen refuses to start the SDK if the ABI is missing instead of crashing.
- CI: whole-APK linkage check, negative control (coroutines 1.10.2 must fail), and emulator runtime A/B tests that start the real HomeClient.

## v0.8.0 dashboard integration
Based on user-confirmed v0.7.3 SDK device discovery. Exact unique device names TH06 and Office Heater (no arbitrary household selection). Native successful authorization enables read-only dashboard snapshots and foreground 60-second polling; dashboard re-reads local cache every five seconds. Last successful SDK check time, not sensor report time. Local history sampled every 15 minutes while app open. Widgets display cached checked timestamps, not continuous background readings. No commands or routine edits. Requires existing stable CI signing secrets. Real S24 verification remains necessary.

Existing permission is checked silently on dashboard resume even when migrating from 0.7.3; no automatic consent prompt. Tests updated to require the new read-only behavior rather than obsolete UI copy. No real-device result claimed until tested.

## v0.9.0 background monitoring
Based on phone-confirmed v0.8.0. Uses native persisted JobScheduler (no new third-party dependency) with 15-minute periodic network/battery-not-low constraints. Starts after granted Home permission; can pause via Settings. No permission prompt from background. Foreground remains 60s. Native history stores up to 500 samples (15min minimum interval), merges existing local history; widget cache refreshed by job. Reports last attempted/successful background check; Doze, force-stop, Samsung battery restrictions and Google Home background availability can delay or prevent readings. Physical phone validation needed; emulator only verifies scheduling/history without real Home access. No device commands or automation changes.

## v1.0.0 cloud routine validation preview
Phone-confirmed v0.9 base. Native editor creates or updates four inactive Google Home automation drafts: low temp during selected work window; start-of-day low temp check; high temp off; daily end off. Matter temperature thresholds use hundredths °C. Exact unique office devices in a single authorized structure; ownership marker stored locally; never mutates other routines. Shows cloud validation status and supports disable/delete of owned drafts. No execute or enable path; require a physical lamp and no heater before saving. A successful SDK read does not establish automation support; physical cloud validation and supervised lamp tests are next. Google Home-created routines cannot be imported. Relevant docs: https://developers.home.google.com/apis/android/automation/build and /automation/dsl/operators. Do not reconnect a heater to a test automation or run unattended.

## v1.0.1 holiday and minimum-temperature preview
Fixes SDK's Short temperature operand types. Adds two disabled outside-work-window cold-protection drafts (12°C default, +1°C hysteresis). Deliberately no enable/execute path. End-of-day off remains unconditional, so a temperature-change starter alone cannot guarantee maintenance at boundary; validate starters, transition logic and stale/unavailable sensor behaviour before any activation. Holiday disables only owned rules and checks cloud readback; cannot stop plug or legacy routines, and monitoring remains on. Native monitoring computes dew point and warns for cold, critical cold, persistent humidity, stale readings or plug on after confirmed holiday. Notifications opt-in, throttled and best effort; not a safety interlock. User reports manufacturer approval, scope not independently verified. Keep heater disconnected during cloud validation and lamp tests.

## v1.0.2 validation correction
User's real phone result: six disabled cloud drafts created; start of day, high temperature and end of day valid; low temperature and both cold-protection rules each received two InvalidArgumentsForOperator errors. Shared suspect: relational LocalTime expressions. Replace with dedicated LocalTime between overload (https://developers.home.google.com/apis/android/automation/dsl/operators); use inclusive second-based intervals with scheduled finish excluded from working hours, explicit outside-work ranges, skip pre-start range when start is midnight. Preserve day, temperature, ownership, and inactive flags. Report actual operator, supplied argument types and accepted candidates, copyable. Do not enable or execute anything. Real backend validation of revised expressions, time resolution, transitions, and supervised lamp tests remain necessary. Upgrade in place to preserve ownership token; save/update disabled drafts again; do not delete existing rules.

## v1.0.3 readback hardening (separate branch)
Keeps all six v1.0.2 graph definitions unchanged pending actual Home cloud validation. Cloud save checks the expected plan description, unique names and disabled state; holiday checks non-empty identical owned IDs and all disabled with a bounded readback. Invalidate previous holiday confirmation before requests; report last-confirmed time rather than an enduring guarantee. Missing sensor channels warn independently of valid plug data. No enabling or switching path. Pending actual 6/6 validation, transition design, and supervised lamp testing. Static regression assertions do not prove cloud behavior.

## v1.0.4 supervised lamp test
User confirmed all six v1.0.2 drafts cloud-valid and disabled. Preserve graphs. Adds a separate owned temporary OFF-only scheduled lamp rule for a supervised test, requiring all six drafts valid and inactive, physical heater disconnection and user turning the lamp on manually. Test rule must be explicitly removed (daily recurrence, no guaranteed automatic expiry). Holiday removes it too. No heating-rule activation, no ON commands in test code. Actual scheduling and execution remain unverified on phone. Original Google Home routines must be temporarily disabled manually for the test. Full routine transition and failure-mode design still needed.

## v1.1.0 consolidated test preview
No separate v1.0.4 install. Fix its test counting the seventh temporary OFF-only rule as a heating draft; add live plug-on precheck for the supervised lamp test and clearer separation of saved draft, simulation and actual cloud status. Pure reference model exercises 10,080 week minutes, hysteresis, holiday/protection-only intent, invalid data, and both daily transitions. It is not the cloud implementation or a device controller; in particular the actual six validated graphs still have a boundary gap (daily unconditional off can leave an already-cold room below minimum until a new sensor event). No heating activation or protection-only cloud mode yet. Must resolve boundary/failure design, verify execution with physically disconnected heater and supervised lamp, and verify independent hardware safety before enabling. User wants minimum manual tests, so keep intermediate artifacts internal.

## v1.1.1 glass UI preview
User reference: oversized numeric temperature, blue/cyan scale, warm gold OFFICE label, translucent purple/blue card and compact plan row. Redesign dashboard, collapse legacy setup/manual/energy controls, prioritise actual history and environmental settings, replace native inline time pickers with dialogs, align widget colors. Retains all existing bridge IDs, storage and disabled automation graphs. Target explicitly labelled as a plan; scale 5–30°C (visual only). CSS simulates glass; no real wallpaper blur in native widgets. No heating activation changes. UI static tests, Android build and actual visual QA pending.

## v1.2.0 working schedule activation
User observed original Google Home start-of-day working on 17 Dec at 08:15. Local default becomes 08:15; no cloud edits on install. Explicit Apply working schedule updates owned inactive drafts, checks plug OFF and any visible active legacy Office routines, waits for exact revised plan descriptions and four valid work graphs, enables the two shutoff rules first with readback, then the two ON starter rules, verifies four active and two cold drafts inactive. On errors, best-effort rollback of owned ON rules; report uncertainty. No direct ON, and no automatic unattended cold protection. User must pause original routines separately (may be invisible to API), test with a supervised lamp and confirm manufacturer approval covers external scheduled switching and independent safeguards. Holiday disables ON starters first, then other owned rules; does not physically turn plug off. Cached mode is last observed, not real-time. Manufacturer approval reported by user, scope not independently verified. Actual cloud execution and new version build pending.

## v1.2.1 watch notifications (phone only)
Standard bridgeable phone notifications, no Wear OS package. Optional status updates default off, at most hourly on meaningful temperature/plug/humidity changes; existing warnings include cached/live provenance. Native WearableExtender adds a read-only refresh action using a non-exported receiver and separate network-constrained JobScheduler service. Explicit Send reading now in Settings, notification permission and Galaxy Wearable app notifications required. No heating commands or changes to the schedule graphs. Background refresh and watch delivery depend on the OS, connection and user settings; real watch delivery still unverified. Build pending.

## v1.3.0 routine editor
User-facing native cards, comfort/cold-warning steppers, day chips, time picker, Save schedule, pause and collapsed diagnostics. On open read cloud state; existing active owned schedule can be updated with one save after manually switching plug off, then pause ON before OFF and recheck identity and plug off before editing; enable OFF before ON as previously. No cloud changes on install. First migration still requires originals paused and supervised lamp test; no immediate ON or automatic overnight heating. New verified plan is persisted after cloud readback and synchronized to the dashboard; cached status not real-time. UI and real Google account execution still require verification.


## v1.4.0 daily running costs
Read-only persistent UK-day socket accounting of new Google Home snapshots, including background checks. Intervals up to 20 minutes between successful matched ON/OFF snapshots are estimated (midpoint for a state transition); failed/unknown/gapped checks are excluded. Not continuous monitoring or actual energy measurement. Month-to-date and rolling-seven-day totals include only logged periods. User may override each day with observed runtime or heater-specific metered kWh; rate and wattage are editable, defaults 23.72p/kWh and 1250W, applied to all history. No historical reconstruction or alteration to automation, notifications, OAuth, or heater commands. Manufacturer manual prohibits external automatic switching on the previously reported Russell Hobbs model; disable the automatic ON rules and use directly from wall socket while present. The display does not make the heater safe to automate. Verify on phone.

## v1.4.1 history recovery
Energy now reconstructs previous daily estimates from saved Google Home plug-state snapshots (both native history and the merged WebView history). Deduplicates timestamps, treats conflicting/unknown state as unknown, excludes gaps over 30 minutes, splits at UK midnight, estimates transitions at the midpoint, and never uses temperature-only, simulated, or manual readings as automatic plug data. Historical checks cannot establish the exact runtime or record every failed check. Retains the more complete reconstructed aggregate per day as the bounded history rolls forward; chooses a single most complete aggregate (live preferred at equal coverage) rather than summing overlapping native and reconstructed estimates. Manual overrides continue to supersede both. No automation, watch, connection, or signing changes.

## v1.4.2 — truthful running costs
The user confirmed the Russell Hobbs RHCVH4002 is set to medium and assumes full heater power whenever the socket is on. No duty-cycle factor is applied; default 1250W × 23.72p/kWh = 29.65p/hour. Model and configured wattage/rate displayed. Costs from partial sampled intervals are labelled partial rather than full-day bills, no on observed is shown as unavailable instead of a false zero, and coverage bars show the actual fraction of UK elapsed day monitored (DST aware). Full-day socket runtime may be entered from Tapo when available, observed runtime or independently measured approved meter kWh may be entered, and old entries persist. The Tapo P100 cannot measure electricity; no added device control or background scheduling changes. The manual prohibits external auto-switching with this heater; keep this feature read-only and follow manufacturer instructions.

## v1.5.0 — refresh and holiday repair
- Readings: `Flow.first()` returned Google Home's cached value and the app stamped it with the current time. Opening, manual refresh and background checks now call `forceRead()` first; an offline sensor is labelled. Background work no longer stops on low battery, runs at a steadier interval, and has a second trigger from widgets. Widgets have a Refresh action. Settings shows the Android battery restriction that most often blocks background checks.
- Holiday: there was no way to end one. "End holiday" now confirms the plug off, re-enables the saved schedule and checks it in Google Home. Holiday now switches the plug off before pausing the shutoff rules; if off cannot be confirmed, the shutoff rules stay on. OFF is the only direct device command in the app.
- Rules left by an earlier install are recognised again instead of reporting "no rules". A failed check no longer forgets a holiday. Rotating the screen no longer repeats the holiday request or cancels an update midway.
- Lamp test times use the home's time zone (Europe/London), not the phone's.
- Limit: Google only shows an app the automations it created. Routines made in the Google Home app must be paused there.

## v1.6.0 — outside temperature and redesign
- Adds the outside temperature to Home, the History chart and all widgets. History records it from this version on; earlier readings have none.
- One visual system: amber is the room, blue is outside, pale blue is an action. Home puts inside, outside and target on one scale from -10 to 30°C.
- History chart has a real time axis, temperature labels and the target. Gaps in readings stay gaps.
- Plain wording throughout. Setup and testing tools moved to the bottom of Settings. The Google Home connection screen and routine editor match the app.

## v1.7.0 — turn the heater on and off
- Adds Turn on (timed) and Turn off now to Home. This replaces the v1.5.0 statement that OFF is the only direct device command: ManualHeat may also send ON, only after its switch-off rule is active.
- Used timer rules are removed, since Google Home clock rules repeat daily. If a timer did not switch the plug off and no schedule is active, the next reading does, and a warning is sent while it stays on.
