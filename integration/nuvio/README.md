# GameBox Gaming + TV source integration

This integration layers GameBox Gaming into the pinned TV host and applies GameBox branding to the combined app. The host is based on the Nuvio project and remains separately licensed under GPL-3.0; retain its copyright and third-party notices when distributing a derivative.

## Rebuild

On Windows, install Temurin/OpenJDK 17, Go 1.21 or newer, Android SDK Platform 36, and Android NDK `29.0.14206865`. Gradle downloads the pinned Go 1.27.3 toolchain and Go modules on the first native build, so network access is required. If Go is installed outside `PATH`, set `NUVIO_GO` to the full path of `go.exe`.

The same script supports Linux CI. With `-RunGameBoxTests`, it runs the complete GameBox unit suite from this repository, then the focused launcher, controller-navigation, and legacy-channel regression tests in the pinned merged checkout. Production packaging uses `-BuildType Release -RunGameBoxTests -VersionCode <monotonic-code> -VersionName <release-tag>` and requires `GAMEBOX_RELEASE_STORE_FILE`, `GAMEBOX_RELEASE_STORE_PASSWORD`, `GAMEBOX_RELEASE_KEY_ALIAS`, and `GAMEBOX_RELEASE_KEY_PASSWORD` (the workflow maps these from the protected GameBox signing secrets). The signed merged `fullRelease` artifact is then built and verified before publishing.

The merged build requires `allowBackup=false` in the pinned host manifest and applies GameBox's explicit legacy, cloud-backup, and device-transfer exclusion rules. Private app data and imported game files are not implicitly restored by Android. Use GameBox's supported export flow when migrating user data. The manifest integration also registers `CompanionEndpointService` as a `connectedDevice` foreground service for its persistent LAN connection.

Then run from the project root:

```powershell
.\integration\nuvio\Build-GameBox.ps1
```

To validate the pinned checkout and all applied patches without starting Gradle, run `./integration/nuvio/Build-GameBox.ps1 -Checkout <fresh-path> -PrepareOnly`.

To install the debug build on a connected HONOR, use the same script with `-Install`:

```powershell
.\integration\nuvio\Build-GameBox.ps1 -Install
```

When installing, the script selects the HONOR's direct ADB serial to avoid duplicate Wi-Fi/mDNS aliases. If several distinct devices are connected, pass `-DeviceSerial <serial>`. For a new checkout it clones the upstream repository without following a branch, fetches the exact pinned commit `b7028012fbc19379974a005ae3ae79ac6787822d`, and checks out that commit detached. It verifies `HEAD` before applying the integration, branding, remote-control, legal catalog-fixture, external-activity and companion manifest, external-display, release-version, and companion-status patches in order. A generated state file records patch and target-file hashes so repeated builds validate the prepared checkout instead of misclassifying overlapping patches. Changed patches or files cause a clear stop; use a fresh checkout to rebuild. The default checkout is ignored `tmp\nuvio-upstream`. Use `-Checkout <path>` for a separate checkout at the same pinned revision. The patches include GameBox artwork and MIT-licensed Galaxy Patrol catalog metadata; the script separately verifies and copies the matching MIT ROM fixture, which is not included in the patch files.

## Verification status (2026-12-11)

- The external-display patch connects the actual merged Nuvio launcher to GameBox's existing physical-display handoff. It skips virtual/recording displays, launches once per physical display connection, resets its launch guard when HDMI is removed, and reports launch failures.
- The merged debug build was installed and tested on the HONOR's physical HDMI output. GameBox auto-opened on HDMI, installed the verified MIT Galaxy Patrol homebrew, launched it in NES.emu on the TV, and returned to GameBox after closing the emulator.
- The integration build registers both GameBox `.files` and Nuvio `.fileprovider` URI authorities and copies the matching homebrew ROM only after verifying its pinned SHA-256.
- Repeated builds validate a generated patch/target hash state file so prepared checkouts remain reusable and unexpected local edits stop the build.

- The base integration patch applies to a fresh checkout at pinned revision `b7028012fbc19379974a005ae3ae79ac6787822d`.
- The branding changes are already included in the base patch; the separate branding patch is retained for compatibility and is recognized as already applied by the build script.
- The remote-control patch applies cleanly after the base patch on a fresh pinned checkout. This adds Nuvio search/discover text-entry routing and keeps the remote command target available when the corresponding screen is active.
- The current arm64 debug APK build and focused HONOR/TV flow are complete. Broader physical controller, audio, HDMI reconnect, sustained gameplay, and other-emulator acceptance remain pending.
- A fresh pinned checkout passes `PrepareOnly` with the GameBox Remote manifest patch. A local merged `fullDebug` APK assembled successfully and AAPT confirmed `CompanionEndpointService` is declared as `connectedDevice`. This confirms build integration only; the HONOR is currently unavailable to ADB, so remote startup and long-session behavior need physical-device verification.
- Remote uses unauthenticated, unencrypted HTTP by explicit product choice. The GameBox settings screen now identifies the trusted-Wi-Fi requirement and states that LAN peers can send commands. Windows Companion continues to use its paired TLS protocol.
- `git diff --check` reports legacy trailing whitespace in imported localized strings from the base patch. No patch application conflicts were found; the whitespace is unrelated to the incremental remote changes.
- The pre-existing `tmp\nuvio-upstream` checkout was not used as the clean verification fixture.

## Historical implementation and device notes

The checklist below records earlier implementation and hardware observations. Its build and install entries are historical evidence only; they do not verify the current clean-checkout build process or the current patch set.

- [x] GameBox Gaming sources are integrated into the Nuvio host app.
- [x] The shared sidebar is simplified to Gaming, Home, TV, and Settings. Gaming expands into Overview, Library, Store, Downloads, Media, PC Hub, and Settings using the same grouped sidebar navigation as TV; the duplicate Gaming tab bar is removed. TV opens the live guide directly, with its secondary pages grouped underneath while browsing TV.
- [x] The obsolete GameBox TV Mode screens and controller keyboard are removed. The shared D-pad search keyboard remains available to GameBox Library and Store under a neutral component name.
- [x] Debug APK builds successfully with Temurin Java 17.
- [x] Earlier integration patch build and device checks completed (historical evidence; they do not verify the current patch series).
- [ ] Build the current merged arm64 debug APK from a fresh pinned checkout and install it to the HONOR test package.
- [x] Installed build `1.2.0-test.474916+beta.3` verified on HONOR HDMI at 1920×1080 while the phone was unlocked; the GameBox Gaming hero, title, card row, and quick launch render fully beside the shared sidebar. The repository build script completed a full build and installed it using its selected ADB serial.
- [x] ADB-generated D-pad navigation on the installed build moved Home → Gaming → TV guide → Gaming. This confirms software key navigation and return between the merged sections; physical-controller input remains unverified.
- [x] Rebranded the music-linking, Navidrome-linking, and music-party companion pages to GameBox. Upstream attribution remains in the in-app legal screen.
- [x] GameBox pages use the shared sidebar inset. The Gaming route now reserves the full expanded sidebar width on external displays; this fixes clipped hero text and cards found in the latest TV capture.
- [x] New profiles now default to a collapsed sidebar, matching the TV guide and preventing the Home hero from sitting under the expanded menu. The HONOR profile has a saved expanded preference; pressing D-pad Right collapsed it, after which the full Home hero and rows were readable at 1920×1080. Existing user layout choices remain intact.
- [x] GameBox TV branding is applied across the localized UI strings, including provider attribution descriptions; only required upstream legal credits retain the Nuvio name. Fixed duplicated “GameBox TVTV” accessibility and playback labels.
- [x] GameBox’s embedded theme now follows the TV theme’s active colors for surfaces, text, borders, and controller focus.
- [x] Gaming navigation now lives in the shared sidebar, with an expandable Gaming group and child entries styled and indented like TV subpages. The embedded Gaming area no longer renders a second navigation bar.
- [x] Verified the merged Gaming overview on the unlocked HONOR HDMI display at 1920×1080 after installing the latest debug APK. The Galaxy Patrol hero, collection headings, homebrew cards, and quick-launch row are fully visible beside the shared sidebar.
- [x] Latest clean-build install (`1.2.0-test.474993+beta.3`) launched on the active HONOR HDMI display 7 at 1920×1080. GameBox OS branding and TV Home rendered without a crash; localized branding resources were included in this exact APK.
- [ ] On that latest build, the HONOR bottom Dock still overlays the bottom 43 px. D-pad and touch events injected by ADB did not switch the Home route to Gaming, so Gaming acceptance and physical-controller navigation still need a direct hardware check.
- [x] Updated GameBox Gaming layout captured on the HONOR HDMI display at 1920×1080. Gaming hero shapes, shared corner tokens, GameBox theme, and left-side content inset now follow the TV shell more closely.
- [x] HDMI navigation smoke check on the installed merged build: D-pad Up from Home focused Gaming, confirm opened the Gaming overview, and selecting TV opened the live guide directly. TV's secondary pages remained available under TV. These checks used ADB-generated keys, not the physical controller.
- [ ] Verify D-pad focus movement between GameBox tabs and physical-controller confirm input. The controller was reported disconnected during this check, and ADB-generated key events did not fully verify tab traversal.
- [x] ADB D-pad/confirm events opened the TV guide from the compact shared menu on the latest build; the guide rendered its channel list on the HDMI display. This did not verify stream playback or physical-controller input.
- [ ] Verify TV playback and return behavior with an authorized playlist. The HDMI guide loaded 1,529 entries from the configured “IPTV US” source, including geoblocked channels; that source's authorization is unverified, so its playback does not count as acceptance evidence.
- [x] HONOR accepted Android's fullscreen request on HDMI. The merged activity now has fullscreen 1920×1080 task bounds and the window caption is gone.
- [ ] Hide the remaining 43 px HONOR Dock overlay. The latest HDMI capture still shows the Dock covering the Gaming controller footer. Its “Global Taskbar” control is not listed by Settings search on this Magic6 Pro, so the vendor setting remains unchanged. A test combining deprecated immersive flags with `WindowInsetsController` did not hide the Dock and visibly clipped the page, so those flags were removed.
- [x] Seven focused Live TV migration tests pass on Windows under Robolectric API 35, covering preference persistence, playlist import/idempotency, and legacy channel matching by guide id or normalized name. Upgrade migration with a populated old installation is still unverified on hardware.
- [ ] Verify saved playlists and channel choices migrate from retired GameBox TV Mode on an upgrade install, including file-picker URI access and retained permissions.
- [ ] Complete permissions/dependency/license review and run a signed GameBox release build. Release signing now requires GameBox-owned credentials supplied through `GAMEBOX_RELEASE_*`; no upstream signing defaults are used.

The install used package `com.gamebox.os.nuviointegration` to avoid replacing the existing GameBox installation before TV acceptance. This is a test package, not the final production package.
