# Office Climate 0.2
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
