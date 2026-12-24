<p align="center"><img src="assets/qtools_icon.webp" alt="QTools logo" width="144"></p>

# QTools for OriginOS

Advanced rootless toolkit for OriginOS. Developed by **JoyBoy**, with contributions from **Mahesh & Aditya**.

**v1.1.0-alpha.7 · development prerelease** · Android ARM64 · Package `com.qtools.originos`

The stable release is not published yet. The production-signing gate, dependency review, license review and final device checks must be completed first.

## Features

| Feature | Description |
| --- | --- |
| Home | Live CPU, memory, storage and battery readings, with detailed hardware views |
| FPS Monitor | System-wide presentation FPS, draggable numeric overlay, timed recording and local session reports |
| Games | Manage the detected and manually included game library |
| App Manager | Package details, storage, UAD data, guarded app management and APK backup/install |
| ADB Shell | User-operated Access Domain shell with bounded output, background execution, history and TXT export |
| Network Lock | Open supported Vivo/iQOO RAT and Band Lock screens |
| Force Refresh Rate | Direct Vivo RMS controls, with supported display modes and opt-in reboot restoration |
| Game Mode Editor (BETA) | Per-game modes, FPS caps and rendering resolution overrides, subject to firmware support |
| Hidden Ultra Monster Mode (EXCLUSIVE) | A harmless joke; no system performance changes |
| About | App logo, version, credits and community links |

## Installation

After the stable release is published, use the APK from [GitHub Releases](https://github.com/JoyBoy6996/QTools-for-originos/releases). Verify its SHA-256 checksum and signing certificate before installing. Test APKs are available from successful [Actions runs](https://github.com/JoyBoy6996/QTools-for-originos/actions), but are not production releases.

1. Use an ARM64 Android device running supported OriginOS firmware.
2. Install and start Shizuku through wireless debugging, then grant QTools access when requested. Some utilities require shell UID 2000. Other forks and rooted Shizuku have not been fully validated.
3. Grant display-over-other-apps access for FPS monitoring. Notifications and Usage Access are optional where applicable.
4. Open the FPS tab, start monitoring, then tap the floating FPS overlay to select a recording duration or stop an active recording. Dragging the widget moves it without starting a recording.
5. Stop monitoring when finished and review the saved session.

If a previous test APK has a different signing certificate, export important reports and reset active refresh-rate votes / resolve network recovery before uninstalling. Android will not install an update signed with a different certificate over the existing app.

## Limitations and safety

- FPS measures observed presentation intervals, not guaranteed game-engine FPS. Supported floating-window task evidence keeps the visible fullscreen primary application selected; unrecognized OEM task formats retain legacy focus behavior. Unsupported readings are marked unavailable (√−1).
- Network rates and recording traffic totals are device-wide. Real-time per-app network counters are not verified and are marked unavailable. See [multi-window tracking validation](docs/v1-multi-window-tracking.md).
- Game Mode cannot unlock FPS beyond the game itself; supported interventions vary by Android and firmware. Reset may clear overrides created outside QTools.
- Network Lock opens the OEM interface; changing bands or RAT can affect calls, messages and emergency connectivity. Use the native UI to restore settings.
- Force Refresh Rate is limited to supported Vivo RMS interfaces. Reset QTools' votes before uninstalling. Higher rates can increase battery consumption.
- App Manager and ADB Shell can change system state; review commands and keep backups. Shizuku privileges do not imply root.
- Reports are local unless explicitly shared. No claim of compatibility with all devices or all Shizuku forks.
- Stable signing does not establish independent security certification.

## Community

- [Support group](https://t.me/iqoo_neo10)
- [Donate to support us](https://t.me/iqoo_neo10_channel/1235)

Built with passion for the OriginOS community.

## Development and notices

Build with `bash scripts/bootstrap.sh` and the Android workflow. The generated app is tested with TypeScript and Kotlin JVM checks. See [release preparation](docs/release-v1.0.0.md), [persistent engine validation](docs/qpe-final-report.md), and [cloud integration](docs/supabase-cloud.md) for release gates, device testing and backend setup. Earlier development notes remain available in Git history.

Third-party notices: [UAD license](assets/uad/LICENSE), [UAD notice](assets/uad/NOTICE.txt), [Force Refresh Rate MIT notice](assets/licenses/forcehz-MIT.txt). The independent Network Lock integration references GPL-3.0 upstream behavior; verify the exact implementation and distribution obligations before publishing. No project-wide license is asserted here.

## Experimental native daemon

See [native daemon integration and device tests](docs/native-daemon.md). The native daemon work is being integrated into main for continued prerelease testing. The earlier v1.0.0 beta remains in Git history. The optional provider supports FPS, hardware, Game Mode, App Manager and Network Lock through explicit one-tap activation using an authorized Shizuku shell bridge. ADB Shell uses the authenticated Access Domain; legacy capture can retain Shizuku.
