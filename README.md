<p align="center"><img src="assets/logo.svg" alt="Baton logo" width="128" /></p>

# Baton (QIP / SBAR)

[![Android CI / Release](https://github.com/HikaruIchijyo/Baton/actions/workflows/android.yml/badge.svg)](https://github.com/HikaruIchijyo/Baton/actions/workflows/android.yml)
[![Release](https://img.shields.io/github/v/release/HikaruIchijyo/Baton?include_prereleases&label=release)](https://github.com/HikaruIchijyo/Baton/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-green)](LICENSE)
![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF)

Baton is an offline Android app for clinical shift handovers using the **SBAR** framework, with a built-in **QIP (Quality Improvement)** audit view.

- **SBAR** = Situation, Background, Assessment, Recommendation — a structured handover method that reduces missed information.
- **QIP** = Quality Improvement Project — Baton tracks handover completeness, acknowledgement, and read-back so teams can see and improve handover quality.

> Communication/QIP aid only — **not a medical record**. Data stays on-device.

## Features

- **Settings (editable)**: profile/role/default shift, ward management, and backup controls are available in Settings.
- **Encrypted file backup/restore**: manual “Backup now” and optional auto backup to a selected file (AES-GCM password-encrypted). Restore replaces on-device data after confirmation.

- **Ward + shift handovers** (starts with ER; add/remove wards as needed) with per-bed patient cards and a day strip (Today + history). The UI shows one day at a time; history stays on-device.
- **Ward management**: bottom-sheet ward picker, add ward, and remove saved ward only after confirmation. Removing a ward does **not** delete handovers; existing handovers keep their ward data and display as "Unknown ward" if the ward is gone.
- **SBAR editor** with severity/ESI, completeness score (0–8), guided boxed inputs per S/B/A/R field (Reason/Vitals/Pain/PMH/Allergies/If-Then etc.), a built-in example per section, full-text fallback, and normal defaults auto-filled for any box left empty.
- **Handoff tasks for next shift** (if-then actions) with carry-forward of unfinished tasks and clear completion in the Tasks tab (strikethrough when done).
- **Give / receive workflow**: giver recorded, receiver acknowledgement with read-back confirmation.
- **Offline sharing (no server)**:
  - Single QR for normal handovers; automatically switches to animated multi-frame QR for large payloads (JSON → gzip → base64).
  - Camera QR scan (CameraX + ZXing) that reassembles frames automatically.
  - Nearby Connections (Wi‑Fi Direct / Bluetooth) peer-to-peer send/receive.
  - Copy/paste payload fallback. Bundles can include earlier shifts of the same day.
- **QIP report**: average completeness per S/B/A/R, by shift and by ward, % acknowledged, % read-back, weakest section + improvement tip.
- **Audit log**: append-only, hash-chained log of key actions.
- **Export**: share report/log as CSV or text via the Android share sheet.
- **Local persistence**: Room database (`baton.db`) on-device (no account, no backend); existing v0.1.x state is imported once on first launch.
- **Conflict handling**: version-aware import with side-by-side conflict resolution.

## Download

Get the APK from the [Releases](../../releases) page (latest pre-release: **v0.3.3**). Install the `baton-0.3.3.apk` (**release**, R8-minified/shrunk) asset on your Android device (Android 8.0+).

## Build (CI)

This repo is built with GitHub Actions (no local build required).

- Workflow: `.github/workflows/android.yml`
- Push/PR: builds the **release** APK (R8 minified/shrunk).
- Tag `v0.2.5` (or `0.2.2`): builds and publishes a **pre-release** with the APK attached and changelog notes.

Local build (optional, if you have Android SDK/Gradle):

```bash
./gradlew :app:assembleRelease
```

## Tech

- Kotlin, Jetpack Compose (Material 3), single-activity
- kotlinx-serialization for state/payload
- ZXing (QR generation + scan) + CameraX (QR scan)
- Google Nearby Connections (offline P2P)
- Min SDK 26, Target SDK 35

## Privacy & safety

- No backend, no analytics. Handover data is stored locally on the device.
- Sharing is user-initiated (QR/Nearby/copy/share sheet).
- **Not a medical record and not clinical decision support.** Verify all information at the point of care and follow local policy.

## Project

- Package: `com.qip.sbar`
- Version: `0.3.3`

## License

No license file is included yet. Add a LICENSE file before external distribution if needed.
