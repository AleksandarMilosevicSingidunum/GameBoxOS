# GameBox OS current release status

Updated 11 December 2026. **Not production-ready.** Historical build and device records are preserved in [the dated status archive](archive/PROJECT_STATUS_HISTORY_2026-12-11.md); older UAT evidence remains in [UAT.md](UAT.md).

## Latest verified source and build

- Source commit [`dd55ab2b`](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/commit/dd55ab2ba0e56d71cfe6469c1db820b6c9fafba4) is pushed to `feature/external-display-integration`. CI run [48729218316](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/actions/runs/48729218316) is pending; verify its final result before treating CI as passed. The Android production workflow rejects rollback tags newer than the candidate. The Windows production workflow now requires a previous signed MSIX and gates publication on clean install, populated-library and DPAPI-pairing preservation through upgrade, and in-place rollback.
- Pinned GameBox TV integration: `b7028012fbc19379974a005ae3ae79ac6787822d`.
- Focused unit tests for pointer bounds, emulator availability labels, and installed-content reconciliation passed; Android instrumentation sources compiled. A fresh pinned integration checkout passed `:app:compileFullDebugKotlin` and `:app:assembleFullDebug`.
- Latest local merged debug APK: arm64, SHA-256 `2C8CB048FC9F37AF04A64CAFBD79FACCD4592CADCC6BF9276E0E3CE47C9CE586`. It is unsigned/debug and was not installed; it is not the signed production candidate.
- This change adds browser air-mouse movement/click rendering, foreground-safe companion-service start/restart, and clear “Stored only” status for imported games lacking an approved emulator. The integration preparation script copies these authoritative root sources into fresh merged checkouts.
- Current and historical CI results are tracked on [GitHub Actions for this branch](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/actions?query=branch%3Afeature%2Fexternal-display-integration). A green CI result is necessary but does not replace HONOR/TV acceptance.
- Startup reconciliation now checks imported files and internal or external installed content, reports missing or unavailable content as missing, and restores the Installed state when recorded files are present again. The merge script copies the matching SAF store and validates its own source hash to reject stale prepared checkouts.
- The Windows core regression harness passed; a self-contained win-x64 publish and unsigned MSIX package were generated successfully. Local MSIX SHA-256: `B5B1F28363D647621BC1C6CD05F71322B4AABB57DB31F2EDC156278CD5535056`. The package was not signed or installed; clean-machine install/upgrade/rollback UAT remains open.
- On 11 December 2026, the Windows core regression harness passed again. Android release-version and APK-manifest unit checks also passed (9 tests); candidate `v1.0.0` correctly orders newer than rollback `v0.9.0`.
- The Windows MSIX lifecycle fixture passed locally: the test harness seeded and verified a populated library plus a DPAPI-protected pairing profile under the same Windows account. The lifecycle PowerShell script parsed successfully, its older-candidate rejection passed, and `actionlint` accepted both changed workflows. The signed MSIX install/upgrade/rollback itself has not run yet; the protected release workflow needs a prior signed Windows release asset and signing secrets.

## Acceptance gates still open

- **HONOR TV:** no device is currently listed by the Android SDK's ADB. No install or runtime acceptance was performed in this update. Dock/fullscreen, physical controller, HDMI reconnect, and app switching still need direct testing.
- **TV channels:** verify Serbian channels, decoded frames, actual resolution, guide, favorites, search, switching, and return on the TV.
- **Gaming:** complete legal import-to-play, controller, save/restore, return, uninstall, and reinstall checks for every advertised playable console.
- **Remote:** complete service-lifetime, reconnect, pairing/revocation, text input, and second-phone air-mouse acceptance on hardware.
- **Windows Companion:** clean-system install, discovery, launch, transfers, and signed MSIX lifecycle UAT remain open. A hosted release gate now checks install, upgrade, rollback, library retention, and DPAPI pairing retention, but has not yet been run against signed release packages.
- **Production release:** signed fullRelease, provenance/checksum, clean install, populated-data upgrade, and rollback have not passed together on the final candidate.

Android system backup remains disabled for app-private content; use GameBox export for migration. Do not treat CI, a debug APK, screenshots, playlist labels, or synthetic controller events as hardware acceptance.

## Release decision

Do not publish until the merged signed candidate and all required hardware, data-safety, gaming, TV, Remote, and Windows gates pass. Update this page with concise evidence as each gate closes; keep detailed dated records in the archive and UAT log.
