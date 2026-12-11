# GameBox OS current release status

Updated 11 December 2026. **Not production-ready.** Historical build and device records are preserved in [the dated status archive](archive/PROJECT_STATUS_HISTORY_2026-12-11.md); older UAT evidence remains in [UAT.md](UAT.md).

## Latest verified source and build

- Source commit [`90cb1a2c`](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/commit/90cb1a2c7c4dbe0dbb82cda7661904bcd07ba84d) is pushed to `feature/external-display-integration`.
- Pinned GameBox TV integration: `b7028012fbc19379974a005ae3ae79ac6787822d`.
- Nine focused installed-content reconciliation tests passed. A fresh pinned integration checkout prepared, `:app:compileFullDebugKotlin` passed, and `:app:assembleFullDebug` passed.
- Local merged debug APK: GameBox `1.2.0-beta.3`, package `com.gamebox.os.debug`, arm64, SHA-256 `249CEF46DEA44A9468CA1345BAB1C66272ABEF5B8C74530BFFBC57C08D2DDF62`. This is a debug artifact, not a signed production release; it was not installed on a device.
- Current and historical CI results are tracked on [GitHub Actions for this branch](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/actions?query=branch%3Afeature%2Fexternal-display-integration). A green CI result is necessary but does not replace HONOR/TV acceptance.
- Startup reconciliation now checks imported files and internal or external installed content, reports missing or unavailable content as missing, and restores the Installed state when recorded files are present again. The merge script copies the matching SAF store and validates its own source hash to reject stale prepared checkouts.
- The Windows core regression harness passed; a self-contained win-x64 publish and unsigned MSIX package were generated successfully. Local MSIX SHA-256: `B5B1F28363D647621BC1C6CD05F71322B4AABB57DB31F2EDC156278CD5535056`. The package was not signed or installed; clean-machine install/upgrade/rollback UAT remains open.

## Acceptance gates still open

- **HONOR TV:** device is currently absent from ADB. No install or runtime acceptance was performed in this update. Dock/fullscreen, physical controller, HDMI reconnect, and app switching still need direct testing.
- **TV channels:** verify Serbian channels, decoded frames, actual resolution, guide, favorites, search, switching, and return on the TV.
- **Gaming:** complete legal import-to-play, controller, save/restore, return, uninstall, and reinstall checks for every advertised playable console.
- **Remote:** complete service-lifetime, reconnect, pairing/revocation, text input, and second-phone air-mouse acceptance on hardware.
- **Windows Companion:** clean-system install, discovery, library, launch, pairing, transfer, upgrade, and rollback UAT remains open.
- **Production release:** signed fullRelease, provenance/checksum, clean install, populated-data upgrade, and rollback have not passed together on the final candidate.

Android system backup remains disabled for app-private content; use GameBox export for migration. Do not treat CI, a debug APK, screenshots, playlist labels, or synthetic controller events as hardware acceptance.

## Release decision

Do not publish until the merged signed candidate and all required hardware, data-safety, gaming, TV, Remote, and Windows gates pass. Update this page with concise evidence as each gate closes; keep detailed dated records in the archive and UAT log.
