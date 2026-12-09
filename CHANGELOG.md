# Changelog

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
