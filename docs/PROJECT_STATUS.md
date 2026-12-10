# GameBox OS current release status

Updated 10 December 2026. **Not production-ready yet.** This page is the current summary; historical device captures and dated UAT records remain in [UAT.md](UAT.md) and [ROADMAP.md](../ROADMAP.md).

## Merged Android build

- The release path now targets the pinned GameBox Gaming + GameBox TV integration (`b7028012fbc19379974a005ae3ae79ac6787822d`), builds `fullRelease`, uses GameBox's semantic version code/name, requires the protected GameBox signing key, verifies package/version/signature, and records the upstream revision, integration patch digest, source commit, and APK checksum in release provenance.
- The previous merged `fullDebug` build produced `com.gamebox.os.nuviointegration`; 98 focused launcher, controller-navigation, setup, and GameBox channel-migration tests passed. The newest backup-policy plumbing was added afterward, so a fresh full APK with every current change still needs CI.
- The pinned merged release manifest processed successfully with a synthetic version (`123456789`, `v12.34.567`), and the updated backup resources merged successfully. This verifies Gradle version injection and manifest/resource processing only; it is not a signed release build. GitHub run [48642667511](https://github.com/AleksandarMilosevicSingidunum/GameBoxOS/actions/runs/48642667511) stopped its merged build before compilation because Maven Central returned HTTP 429 while resolving Gson. Root unit tests and lint passed; Android instrumentation then failed to compile two orphan TV UI tests that reference components absent from this standalone Gaming app and the pinned merged source. Those stale tests are removed; the merged-build retry/cache and this correction need a new CI run.
- A separate full Windows run executed 3,668 merged host tests and reported 53 failures and 1 skip. Failures include WorkManager initialization in Robolectric, DataStore file replacement errors under Windows, and existing playback, guide, catalog-order, and theme assertions. These results are not accepted as a passing full-suite run; confirm the failures on Linux CI and resolve or explain each before release.
- The merged host's `allowBackup=false` is now supplemented with GameBox's explicit legacy, cloud, and device-transfer exclusions. Root backup-policy tests passed; the merged resource and release-manifest processing passed locally.

## Device and product acceptance still open

- ADB currently authorizes the HONOR Magic6 Pro, but `dumpsys display` shows only its built-in panel and a virtual screen-sharing display; physical HDMI is disconnected. No device acceptance was performed in this work session. Keep the physical TV as the target; emulator screenshots do not substitute for the device.
- Physical controller acceptance remains open for navigation, text entry, downloads, dialogs, gameplay, reconnect, HDMI reconnect, and switching between GameBox and HONOR Desktop. The HONOR Dock/fullscreen limitation is not closed.
- Serbian Live TV quality and actual decoded resolution remain unverified on the physical TV. Do not count playlist labels as resolution evidence.
- Console/emulator coverage is partial. Each advertised playable platform still needs an authorized import-to-play/save/return/uninstall flow on target hardware.
- Windows Companion clean-install, upgrade, rollback, and signed package acceptance remain open.
- Android backup is intentionally disabled for app-private data. Use GameBox's explicit save export/backup flow when migrating; imported files and credentials are not implicitly restored.

## Recent lifecycle hardening

- The Remote foreground service now handles Android 15's `dataSync` timeout callback by closing its listeners, removing the foreground notification, and stopping itself. The change exists in both the standalone source and the pinned merged integration patch.
- Validation: root `testDebugUnitTest` and `compileDebugAndroidTestKotlin` passed locally; fresh pinned integration preparation and merged `:app:compileFullDebugKotlin` passed. The timeout behavior itself still needs an Android runtime timeout test; local compilation is not runtime evidence.

## Release exit criteria

Publish only after the merged signed artifact passes the release workflow and CI, the unresolved full-suite failures are dispositioned, and the HONOR TV, Serbian playback, console, Remote, and Windows UAT gates have current evidence. Keep the release tag and rollback tag distinct; preserve all user data during upgrade/rollback checks.
