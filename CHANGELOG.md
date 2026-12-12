# Changelog

## 0.4.1 - 2026-12-12 (pre-release)

### Added
- **LAN sync QR connect**: starting the LAN sync server shows a QR code; scanning it auto-fills server URL/token and lets you Preview/Apply pull (manual URL/token still available).
- **Admin settings PIN**: optional local admin PIN to control who can change Settings (wards/backup/restore/sync/lock). Role remains a visible label; admin PIN enforces settings access on-device.

### Changed
- Sync/Settings UX: clearer sync connection flow and admin-lock prompts.

## 0.3.0 - 2026-12-12 (pre-release)

### Added
- **Clinical scores (outside SBAR)**: add/remove scoring entries per handover (NEWS2, MEWS, GCS, Pain/NRS, RASS, or custom) in the editor near patient info; scores are included in share bundles, exports (CSV/text), and audit context where applicable.
- **Settings (categorized)**: new Settings tab/screen with sections (Profile & shift, Wards, Backup & restore, About) and a consistent Stream/glassy UI.
- **Encrypted backup & restore (default)**: export all data (wards, profile, handovers incl. scores/tasks, audit log) as an encrypted backup (AES-GCM, PBKDF2) and restore it from Settings.

# Changelog

## 0.3.6 - 2026-12-12 (pre-release)

### Fixed
- Fixed backup Store compile error (missing app context reference) that broke v0.3.5 CI build.

## 0.3.5 - 2026-12-12 (pre-release)

### Fixed
- Fixed Settings screen Kotlin string-template compile error in ward section (caused v0.3.2-v0.3.4 CI failures).

## 0.3.4 - 2026-12-12 (pre-release)

### Fixed
- Fixed Settings screen Kotlin compile error (escaped quotes) so release build passes.

## 0.3.3 - 2026-12-12 (pre-release)

### Fixed
- Fixed Settings screen compile error (escaped quotes) that broke v0.3.2 CI build.

## 0.3.2 - 2026-12-12 (pre-release)

### Added
- **File backup/restore (encrypted)**: Settings now uses SAF file backup/restore only (no text copy/paste backup). Backup files are encrypted (AES-GCM, password-protected).
- **Backup now**: one-tap manual encrypted backup to a selected file.
- **Auto backup**: optional auto backup to a selected file after changes (debounced), with saved on-device backup password, last-backup status, and error display.
- **Editable Settings**: profile/role/shift and ward management are editable directly in Settings (ward remove still requires confirmation and keeps handover history as "Unknown ward").

### Changed
- Home share button text simplified from `Share ⇪` to `Share`.
- Settings top bar/layout aligned with the rest of the app for better visibility/consistency.
- Version updated to `0.3.2`.

## 0.2.5 - 2026-12-12 (pre-release)

### Fixed
- Tab screens no longer hide the bottom buttons (e.g. Import/Reset on the Inbox "Receive" panel) behind the floating dock: scrollable lists on tab screens now keep 110dp bottom padding.
- Launcher icon and the in-app BatonLogo now use the app's Stream palette (dark background #0B0C0F→#101216, arcs in Pr/CS/CB) instead of the old navy/blue/amber mix.


## 0.2.4 - 2026-12-12 (pre-release)

### Changed
- Reduced the release APK size (~10x smaller): removed ML Kit barcode-scanning, which bundled ~20 MB of native libs (`libbarhopper_v3.so` per ABI) and ~1 MB of TFLite models, and switched camera QR/barcode scanning to ZXing (already a dependency) on CameraX frames.
- Version updated to `0.2.4`.

## 0.2.3 - 2026-12-12 (pre-release)

### Changed
- Applied Stream-style 0.2 UI across the app (refreshed theme/components/shell/editor/share/lists), with a glassy transparent floating navbar.
- Ward selector and other dropdown-style choices now use bottom sheets.
- Ward list starts with only ER by default (no hardcoded ward list). You can add wards and remove saved wards via a confirmation bottom sheet; removing a ward does not delete handovers and missing wards display as "Unknown ward" while keeping original ward data/id.
- Kept SBAR sections as separate S/B/A/R boxes (guided inputs + full-text fallback) and preserved existing handoff/share/QIP/audit behavior.
- Updated version to `0.2.3`.

## 0.2.2 - 2026-12-09 (pre-release)

### Changed
- SBAR editor: boxed/pill-style guided inputs per section (Reason, Vitals, Pain, Event/concern, PMH, Allergies, Code status, Lines/tubes, Key meds, Impression, Trend, Concern, If/Then call/Review/Monitor, etc.) so users don't have to remember what to type; "Edit full text" fallback preserved.
- Any SBAR box left empty is filled with a normal default value in the saved/given handover (no fake patient-specific data).
- Tasks clarified as handoff tasks for the next/receiving shift: completion is done from the Tasks tab (strikethrough + completed state), editor keeps add/remove/edit but shows completion read-only to avoid accidental clearing.

## 0.2.1 - 2026-12-09 (pre-release)

### Changed
- Adopted the Baton 0.2 design across the whole UI (new shell, day strip, patient cards, profile flow, and screen layout) while keeping offline/on-device behavior.
- Restored the built-in SBAR example template in the editor ("Use example" per section).
- Updated version to `0.2.1`.

## 0.1.2 - 2026-12-08 (pre-release)

### Changed
- Switched CI/distribution to **release APK** (`assembleRelease`, R8 minified/shrunk) instead of debug (smaller install).
- Added build/release/platform badges to README.
- Workflow now triggers on any semver tag (`v*.*.*`).

## 0.1.1 - 2026-12-08 (pre-release)

### Changed
- Bumped app version to `0.1.1` (versionCode 2).
- Enabled R8 minify/shrink for smaller, optimized builds.
- CI release workflow now versions APK/release artifacts from the tag.

## 0.1.0 - 2026-12-08 (pre-release)

Initial pre-release of **Baton** (QIP / SBAR).

### Added
- SBAR handover editor (Situation, Background, Assessment, Recommendation) with severity, ER ESI triage, and completeness scoring (0–8).
- Ward + shift workflow (ER/IPD/ICU, Day/Evening/Night) with per-bed patient list.
- Give/receive flow with receiver acknowledgement and read-back confirmation.
- Tasks from Recommendation, including carry-forward of unfinished tasks.
- Offline sharing with no server: animated multi-frame QR payload, camera QR scan (CameraX + ML Kit) with auto frame reassembly, and Nearby Connections peer-to-peer send/receive; copy/paste payload fallback.
- QIP report: completeness by S/B/A/R, by shift and ward, % acknowledged, % read-back, weakest-section improvement tip.
- Append-only hash-chained audit log.
- Export/share report and audit log as CSV/text via Android share sheet.
- On-device persistence for handovers, profile, and audit log; profile (name/role) used for attribution.
- Conflict detection and side-by-side resolution for imported handovers.
- GitHub Actions CI to build APK and publish a pre-release on tag.

### Notes
- Communication/QIP aid only — not a medical record.
- Data stays on-device; sharing is user-initiated.
