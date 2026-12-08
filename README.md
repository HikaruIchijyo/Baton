<p align="center"><img src="assets/logo.svg" alt="Baton logo" width="128" /></p>

# Baton (QIP / SBAR)

Baton is an offline Android app for clinical shift handovers using the **SBAR** framework, with a built-in **QIP (Quality Improvement)** audit view.

- **SBAR** = Situation, Background, Assessment, Recommendation — a structured handover method that reduces missed information.
- **QIP** = Quality Improvement Project — Baton tracks handover completeness, acknowledgement, and read-back so teams can see and improve handover quality.

> Communication/QIP aid only — **not a medical record**. Data stays on-device.

## Features

- **Ward + shift handovers** (ER / IPD / ICU, Day / Evening / Night) with per-bed patient cards.
- **SBAR editor** with severity/ESI, completeness score (0–8), and an if-then recommendation prompt for unstable/watch patients.
- **Tasks from Recommendation** (if-then actions) with carry-forward of unfinished tasks to the next handover.
- **Give / receive workflow**: giver recorded, receiver acknowledgement with read-back confirmation.
- **Offline sharing (no server)**:
  - Animated multi-frame QR payload (JSON → gzip → base64) for scan-to-import.
  - Camera QR scan (CameraX + ML Kit) that reassembles frames automatically.
  - Nearby Connections (Wi‑Fi Direct / Bluetooth) peer-to-peer send/receive.
  - Copy/paste payload fallback.
- **QIP report**: average completeness per S/B/A/R, by shift and by ward, % acknowledged, % read-back, weakest section + improvement tip.
- **Audit log**: append-only, hash-chained log of key actions (create/edit/give/receive/task/conflict/resolve/export context).
- **Export**: share report/log as CSV or text via the Android share sheet.
- **Local persistence**: handovers, profile, and log saved on-device (no account, no backend).
- **Conflict handling**: version-aware import with side-by-side conflict resolution.

## Download

Get the APK from the [Releases](../../releases) page (latest pre-release: **v0.1.1**). Install the `baton-0.1.1-debug.apk` asset on your Android device (Android 8.0+).

## Build (CI)

This repo is built with GitHub Actions (no local build required).

- Workflow: `.github/workflows/android.yml`
- Push/PR: builds the debug APK.
- Tag `v0.1.1` (or `0.1.1`): builds and publishes a **pre-release** with the APK attached and changelog notes.

Local build (optional, if you have Android SDK/Gradle):

```bash
./gradlew :app:assembleDebug
```

## Tech

- Kotlin, Jetpack Compose (Material 3), single-activity
- kotlinx-serialization for state/payload
- ZXing (QR generation) + ML Kit/CameraX (QR scan)
- Google Nearby Connections (offline P2P)
- Min SDK 26, Target SDK 35

## Privacy & safety

- No backend, no analytics. Handover data is stored locally on the device.
- Sharing is user-initiated (QR/Nearby/copy/share sheet).
- **Not a medical record and not clinical decision support.** Verify all information at the point of care and follow local policy.

## Project

- Package: `com.qip.sbar`
- Version: `0.1.1`

## License

No license file is included yet. Add a LICENSE file before external distribution if needed.
