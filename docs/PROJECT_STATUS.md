# GameBox OS current release status

Updated 11 December 2026. **Not production-ready.** Historical build and device records are preserved in [the dated status archive](archive/PROJECT_STATUS_HISTORY_2026-12-11.md); older UAT evidence remains in [UAT.md](UAT.md).

## Latest verified source and build

- Source commit [`5f9d27f1`](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/commit/5f9d27f1efdca3f586a99dbae7a8827a2f6907d4) is pushed to `feature/external-display-integration`. Windows CI run [48730209234](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/actions/runs/48730209234) passed, including core tests, Windows release-version ordering, the populated-library/DPAPI fixture, self-contained publish, and unsigned MSIX packaging/provenance. Android run [48729218316](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/actions/runs/48729218316), for earlier Android source, failed its unit-test job while resolving Compose plugin `2.3.21`; merged-build and instrumentation jobs continue. Verify the failure cause and rerun before treating Android CI as passed. The Android release workflow rejects rollback tags newer than the candidate.
- Pinned GameBox TV integration: `b7028012fbc19379974a005ae3ae79ac6787822d`.
- Focused unit tests for pointer bounds, emulator availability labels, and installed-content reconciliation passed; Android instrumentation sources compiled. A fresh pinned integration checkout passed `:app:compileFullDebugKotlin` and `:app:assembleFullDebug`.
- Latest local merged debug APK: arm64, SHA-256 `2C8CB048FC9F37AF04A64CAFBD79FACCD4592CADCC6BF9276E0E3CE47C9CE586`. It is unsigned/debug and was not installed; it is not the signed production candidate.
- This change adds browser air-mouse movement/click rendering, foreground-safe companion-service start/restart, and clear “Stored only” status for imported games lacking an approved emulator. The integration preparation script copies these authoritative root sources into fresh merged checkouts.
- Current and historical CI results are tracked on [GitHub Actions for this branch](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/actions?query=branch%3Afeature%2Fexternal-display-integration). A green CI result is necessary but does not replace HONOR/TV acceptance.
- Startup reconciliation now checks imported files and internal or external installed content, reports missing or unavailable content as missing, and restores the Installed state when recorded files are present again. The merge script copies the matching SAF store and validates its own source hash to reject stale prepared checkouts.
- The Windows core regression harness passed; a self-contained win-x64 publish and unsigned MSIX package were generated successfully. Local MSIX SHA-256: `B5B1F28363D647621BC1C6CD05F71322B4AABB57DB31F2EDC156278CD5535056`. The package was not signed or installed; clean-machine install/upgrade/rollback UAT remains open.
- On 11 December 2026, the Windows core regression harness passed again. Android release-version and APK-manifest unit checks also passed (9 tests); candidate `v1.0.0` correctly orders newer than rollback `v0.9.0`.
- A fresh local `:app:testDebugUnitTest` run with `--rerun-tasks` passed all configured Android app and Remote unit tests (`BUILD SUCCESSFUL`, 1m 6s). This confirms the code tests pass locally; CI run `48729218316` still needs its failed dependency-resolution job rerun and its merged/instrumentation jobs completed.
- The signed Android production workflow now downloads and verifies the previous signed APK, checks package/version/signer continuity, enables Android's platform rollback snapshot for the candidate update, and requires rollback plus relaunch before publishing. `actionlint` passed for this workflow change. It has not run: current GitHub releases contain only preview/debug Android APKs, not a signed `GameBoxOS-<tag>.apk`, so a signed baseline release is required before this production gate can execute.
- The Windows MSIX lifecycle fixture passed locally: the test harness seeded and verified a populated library plus a DPAPI-protected pairing profile under the same Windows account. The lifecycle PowerShell scripts parsed, version-order checks passed, and `actionlint` accepted the changed workflows. Since published Windows releases currently provide preview ZIPs rather than a signed MSIX, the protected workflow now builds a signed rollback MSIX from a checksum-verified prior ZIP when needed; otherwise it reuses a signed prior MSIX. Actual package install/upgrade/rollback remains unverified until the protected workflow runs with signing secrets.

## Acceptance gates still open

- **HONOR TV:** no device is currently listed by the Android SDK's ADB. No install or runtime acceptance was performed in this update. Dock/fullscreen, physical controller, HDMI reconnect, and app switching still need direct testing.
- **TV channels:** verify Serbian channels, decoded frames, actual resolution, guide, favorites, search, switching, and return on the TV.
- **Gaming:** complete legal import-to-play, controller, save/restore, return, uninstall, and reinstall checks for every advertised playable console.
- **Remote:** complete service-lifetime, reconnect, pairing/revocation, text input, and second-phone air-mouse acceptance on hardware.
- **Windows Companion:** clean-system install, discovery, launch, transfers, and signed MSIX lifecycle UAT remain open. A hosted release gate checks install, upgrade, rollback, library retention, and DPAPI pairing retention; its full signed-package run is still pending.
- **Production release:** signed fullRelease, provenance/checksum, clean install, populated-data upgrade, and rollback have not passed together on the final candidate. The Android workflow now contains a platform rollback gate, but no earlier signed Android release asset exists as its baseline; Windows lifecycle is likewise awaiting protected signing inputs for a real signed-package run.

Android system backup remains disabled for app-private content; use GameBox export for migration. Do not treat CI, a debug APK, screenshots, playlist labels, or synthetic controller events as hardware acceptance.

## Release decision

Do not publish until the merged signed candidate and all required hardware, data-safety, gaming, TV, Remote, and Windows gates pass. Update this page with concise evidence as each gate closes; keep detailed dated records in the archive and UAT log.
