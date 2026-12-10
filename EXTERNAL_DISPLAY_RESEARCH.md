# HONOR external-display research and proof of concept

**Status: proof of concept verified on physical HDMI; broader acceptance remains in progress.** This report separates direct HONOR/HDMI observations from upstream claims and pending acceptance checks. All device tests here target the physical TV output, not the handset screen or Android Studio virtual display.

## Executive recommendation

Keep HONOR Magic Desktop as the supported wired-display transport and use GameBox's own dedicated activity on the external display. Use Shizuku and Android Display Extend as optional experiments for user-controlled display routing and diagnostics; do not make GameBox depend on them. Shizuku is an ADB-backed privilege bridge, not a permanent system service, and Extend's GPL-3.0 license makes code incorporation a separate legal decision. The other desktop projects add virtual/windowed environments and do not improve the verified wired HDMI baseline enough to justify a runtime dependency.

The merged app's real launcher is `com.nuvio.tv.MainActivity`; GameBox's existing standalone launcher activity is not the merged app entry point. This proof of concept adds physical-display detection and a one-time-per-connection launch of `ExternalDisplayActivity` to the actual merged launcher. The fresh debug build was installed and tested on the HONOR's physical HDMI output. The bundled MIT Galaxy Patrol homebrew installed, launched in NES.emu on HDMI, and returned to GameBox after closing the game and exiting the emulator. Production acceptance remains incomplete: HONOR's dock stays visible, and physical-controller, audio, reconnect, and longer-session tests are pending.

## Device and baseline

| Item | HONOR observation |
| --- | --- |
| Device | HONOR Magic6 Pro, PGT-N19 / PGT-N19EEA, device code HNPGT |
| SoC / ABI | Qualcomm SM8550, arm64-v8a |
| OS | Android 16, API 36; MagicOS 10.0.0.163 (C431E5R2P2) |
| RAM snapshot | 11,408,820 kB total; 5,508,400 kB available at the recorded sample |
| Built-in panel | 1312×2848; system-reported modes include 60/90/120 Hz (and low-power modes) |
| Physical HDMI | Display ID 3, 1920×1080 at 60 Hz; only 1080p60 was advertised by the connected sink |
| Virtual displays | ADB `studio.screen.sharing` displays were also present (IDs 5 and 6); they must not receive the launcher handoff |
| Thermal/power sample | Latest test snapshot: about 42% and charging, battery temperature about 43°C, Android thermal status 3 (moderate) |
| HDMI audio | `dumpsys audio` reported HDMI as an available output route; audible playback has not been verified |

No root, bootloader changes, system-package disabling, display-mode changes, accessibility grants, or global settings modifications were made. The HONOR taskbar remains part of the vendor desktop shell unless a fullscreen activity successfully hides it.

**Test-data note:** while installing the fresh-install build, an unintended `pm clear` reset the local data for `com.gamebox.os.nuviointegration`. Its app-private preferences/database may need to be configured again. No external game files, other app data, or system settings were targeted; the old test-package state cannot be restored from this session.

## Reviewed projects

Versions and licenses below refer to official project repositories/releases checked for this investigation. These projects were not copied into GameBox.

| Project | Version / license | Device assessment |
| --- | --- | --- |
| [Shizuku](https://github.com/RikkaApps/Shizuku) | 13.6.0; Apache-2.0 | Installed from the official release and started over ADB as shell UID 2000. No root. The server must be restarted after reboot; wireless-debugging setup is not a persistent system service. |
| [Android Display Extend](https://github.com/jqssun/android-display-extend) | 0.0.27; GPL-3.0 | Installed from the official release. Shizuku authorization succeeded. It listed Display 0 and physical HDMI Display 3 and offered app casting/touchpad controls. Actual app casting and input routing are not yet accepted. |
| [Android Display Mirror](https://github.com/jqssun/android-display-mirror) | 0.0.36; GPL-3.0 | Reviewed, not installed. Its mirroring/sink use cases are distinct from launching GameBox as a native task on HONOR's wired HDMI display. |
| [Dextop](https://github.com/NarYuki/Dextop) | 2.0.0; GPL-3.0-or-later | Reviewed, not installed. Upstream lists newer HONOR hardware as experimental; Magic6 Pro compatibility is unverified. |
| [Olyvexis](https://github.com/Kryvanta/Olyvexis) | 0.3.10; AGPL-3.0 | Reviewed, not installed. Experimental Shizuku/root-oriented virtual-window behavior; no demonstrated advantage for the current native HDMI path. |

Installed APK records:

| App | Package | Artifact / SHA-256 |
| --- | --- | --- |
| Shizuku 13.6.0 | `moe.shizuku.privileged.api` | `shizuku-v13.6.0.r1086.2650830c-release.apk` / `6E273AB0E991C4E79BC8B1BBB9B9DD739CCAC1A8712A541A214078886B7B790F` |
| Android Display Extend 0.0.27 | `io.github.jqssun.displayextend` | `app-release.apk` / `3495FF18FDDE91875762A8F6BBAB86109D397FFD9D35D6FAB5C36641FDB33231` |

Shizuku's per-app API permission was granted to Display Extend using Android's permission prompt. It does not grant root. Shizuku service availability is temporary across reboot. APKs and captures are stored only under ignored `tmp/` investigation directories and are not part of the source patch.

## Verification matrix

`Pass` means observed on the physical HONOR HDMI display. `Partial` means only the stated part was observed. `Pending` means no acceptance evidence yet.

| Configuration / feature | Status | Evidence / limitation |
| --- | --- | --- |
| Native HONOR Magic Desktop baseline | Pass | Physical HDMI Display 3 is present at 1920×1080/60 Hz; desktop and dock are visible when no fullscreen app owns the TV task. |
| Shizuku ADB initialization | Pass | Official Shizuku UI reported running after its displayed ADB start command; shell UID was used, not root. |
| Extend + Shizuku authorization | Pass | Extend received its Shizuku permission and enumerated HDMI Display 3. |
| Extend app casting / touchpad | Partial | Controls were visible in the Extend Display 3 page; no completed end-to-end cast/input acceptance yet. |
| 1440p / 4K / refresh above 60 Hz over current HDMI sink | Unsupported by current sink | Device/sink inventory exposed only 1920×1080 at 60 Hz. Other resolutions/rates cannot be tested on this connection. |
| Merged debug build and install | Pass | Built from the pinned Nuvio revision and installed as `com.gamebox.os.nuviointegration`; version `1.2.0-test.494957+beta.3`, about 151 MB. |
| Automatic GameBox handoff on HDMI | Pass | Launching the merged host on physical display 3 brought `ExternalDisplayActivity` up on display 3. No handoff to Android Studio virtual displays was observed. |
| Gaming UI on physical HDMI | Pass | GameBox Overview rendered at 1920×1080 on the TV. Android system bars were hidden; HONOR's bottom dock remained over the app. |
| Legal homebrew install | Pass | Galaxy Patrol changed to Installed and appeared in the collection after importing the verified MIT NES fixture. |
| Emulator launch and return | Pass, limited | Galaxy Patrol launched in NES.emu on HDMI using the merged `.files` FileProvider URI. Closing content and exiting NES.emu returned to GameBox on HDMI. TV touch/ADB input was used; physical controller acceptance was not performed. |
| Fullscreen / taskbar hidden | Partial | GameBox owns the 1920×1080 external task; HONOR's approximately 43 px dock still overlays GameBox and emulator. Fully dock-free presentation is not achieved. |
| GameBox controller navigation / physical controller | Pending | No K90 is ADB-connected; a previously paired Bluetooth gamepad is not currently available for this session. ADB-injected keys are not a substitute for physical input acceptance. |
| Emulator start on HDMI and return to GameBox | Pass for NES.emu only | Galaxy Patrol launch and return were verified. Other emulators/consoles were not tested in this run. |
| HDMI audio | Partial | HDMI is listed by Android's audio service; audible game playback is not verified. |
| Phone display off while TV gaming | Pending | Not tested. |
| HDMI unplug/reconnect, suspend/resume, app switching | Pending | Not tested after the new handoff patch. |
| Long session, performance, input latency | Pending | No sustained session or external measurement completed. |

Installed emulator packages observed through ADB include Dolphin (`org.dolphinemu.dolphinemu`), Azahar (`org.azahar_emu.azahar`), Mupen64Plus AE (`org.mupen64plusae.v3.alpha`), DuckStation (`com.github.stenzek.duckstation`), and Ex Plus Alpha NES/GBA/GBC/Mega Drive emulators. This inventory confirms installation only; it does not confirm supported console coverage, successful ROM launch, full-screen rendering, controller mapping, or stable game playback.

## GameBox architecture findings

- The merged Nuvio `MainActivity` is the active application launcher. GameBox's standalone `MainActivity` is not selected by the merged manifest alias.
- GameBox already provides `ExternalDisplayActivity`, display enumeration/selection, fullscreen window options, and emulator activity launch options using `launchDisplayId`.
- The missing integration edge was the active host launcher: it never called the GameBox external-display launch helper when HDMI was present or added.
- The new patch selects a non-virtual target, prevents duplicate launch per display connection, retries after foreground resume, clears the latch on physical display removal, and surfaces a launch error to the user.
- Android input routing to external activities and HONOR's desktop taskbar are partly controlled by the vendor shell. Keep controller verification on physical hardware and do not infer success from ADB key injection.
- External display management should remain optional and capability-based. The standard path uses public `DisplayManager` / `ActivityOptions` APIs; Shizuku should only be an opt-in enhancement where a platform permits it.

## Upstream implementation and licensing notes

- Android Display Extend's README describes Shizuku-backed `IDisplayManager`, `IWindowManager`, and `IInputManager` operations. Keep its implementation separate unless GPL-3.0 obligations are intentionally accepted.
- Shizuku exposes privileged Android APIs through an ADB/root-started service; it does not remove Android's normal security boundaries and is not a robust unattended boot service without additional device privileges.
- Android Display Mirror, Dextop, and Olyvexis have GPL/AGPL licenses. Do not copy source into this GPL-3.0-only project without checking compatibility, attribution, notices, and any network-copyleft implications.
- Relevant upstream release pages: [Shizuku 13.6.0](https://github.com/RikkaApps/Shizuku), [Extend 0.0.27](https://github.com/jqssun/android-display-extend/releases/tag/v0.0.27), [Mirror 0.0.36](https://github.com/jqssun/android-display-mirror/releases/tag/v0.0.36), [Dextop 2.0.0](https://github.com/NarYuki/Dextop/releases/tag/v2.0.0), [Olyvexis 0.3.10](https://github.com/Kryvanta/Olyvexis/releases/tag/v0.3.10).

## Prioritized roadmap

1. Address the HONOR dock overlap using supported platform behavior if available; otherwise make the OEM limitation clear in UX.
2. Verify physical Bluetooth/USB controller focus and gameplay input, reconnect behavior, and companion-remote navigation with the K90.
3. Verify HDMI audio, display-off, suspend/resume, app switching, and a longer thermal/performance sample on the target dock.
4. Test HDMI unplug/reconnect for duplicate launches, phone-session preservation, and reliable restart.
5. Test additional installed emulators with legally distributable homebrew fixtures. Current game evidence covers NES.emu only.
6. Only if native HONOR behavior remains a blocker, trial one alternative display environment at a time; keep unsupported 1440p/4K/120 Hz claims out of the product.

## Reproduction

Build the pinned merge using `integration/nuvio/Build-GameBox.ps1`. The tested Android SDK path for this workstation is `C:\Users\calak\AppData\Local\Android\Sdk`; the script expects Java 17, Go 1.21+, Android SDK 36, and NDK `29.0.14206865`. The test package is `com.gamebox.os.nuviointegration` to avoid replacing the primary GameBox package.

Do not commit APKs, ROMs, screenshots, or raw device logs from `tmp/`. The investigation log and screenshots contain runtime/device detail and are retained locally as ignored artifacts only.
