<p align="center">
  <img src="assets/qtools_icon.webp" alt="QTools" width="120">
</p>

<h1 align="center">QTools for OriginOS</h1>

<p align="center">
  <strong>Monitor. Optimize. Take control.</strong><br>
  A native-powered, rootless Android toolkit for vivo and iQOO devices.
</p>

<p align="center">
  <a href="https://github.com/JoyBoy6996/QTools-for-originos/releases"><strong>Download</strong></a> ·
  <a href="https://t.me/iqoo_neo10">Support Group</a> ·
  <a href="https://t.me/iqoo_neo10_channel/1235">Donate</a> ·
  <a href="https://github.com/JoyBoy6996/QTools-for-originos/issues">Report a Bug</a>
</p>

<p align="center">
  <img alt="Platform: Android ARM64" src="https://img.shields.io/badge/Platform-Android%20ARM64-3DDC84">
  <img alt="Root required: No" src="https://img.shields.io/badge/Root%20required-No-4DA3FF">
  <img alt="Designed for OriginOS" src="https://img.shields.io/badge/Designed%20for-OriginOS-222222">
</p>

---

## Overview

QTools brings performance monitoring, gaming utilities, hardware diagnostics and advanced Android management into one consistent experience. Built for the OriginOS community, it pairs a customizable interface with a native Access Domain to run supported privileged operations without root.

Whether you want to understand frame pacing during a game, investigate battery drain, manage installed applications or fine-tune supported display and performance settings, QTools gives you the tools to do it from one place.

- **Rootless by design** — works with authorized Android shell access; no bootloader unlock required.
- **Real measurements** — live hardware readings, presentation FPS, frame pacing and recorded session telemetry.
- **Native monitoring** — background engine processes separate monitoring from the main interface where supported.
- **Local-first reports** — record, compare and export sessions without automatically uploading them.
- **Designed for OriginOS** — OEM-specific tools validate available device and firmware capabilities.

## Features

### Monitoring & diagnostics

| Feature | What it does |
| :--- | :--- |
| **Device & Hardware Overview** | Live CPU utilization and frequency, RAM, storage, battery and detailed hardware information. |
| **FPS Monitor** | Observe system-wide presentation FPS with a movable, customizable overlay and supported hardware readings. |
| **Performance Recording** | Record timed sessions, inspect FPS and frame pacing, temperatures, power and hardware telemetry; compare saved sessions. |
| **Session Reports** | Export reports locally as PDF, PNG, CSV or JSON, or create a shareable PDF link on demand. |
| **Battery Monitor** | Live battery and thermal readings, charging/discharging information, usage history and session tracking. |
| **RAM Monitor** | Memory and process diagnostics, app CPU information where available, and eligible cached-process cleanup through Quick Boost. |

### Gaming & performance

| Tool | What it does |
| :--- | :--- |
| **CoreSync** | Time-limited CPU and memory performance requests through compatible vendor interfaces, with selectable profiles and stop controls. |
| **Game Library** | View recognized games and manually include apps for game-related utilities. |
| **Game Mode Editor** | Configure supported per-game performance interventions, FPS caps and rendering options. |
| **Frame Interpolation & Super Resolution** | Experimental vendor-backed graphics enhancements for compatible apps and firmware. |
| **Force Refresh Rate** | Request supported refresh rates through Vivo RMS, with reset controls and optional reboot restoration. |
| **System Tweaks** | Supported performance, touch-response, display, animation and system settings. |

### Advanced utilities

| Tool | What it does |
| :--- | :--- |
| **App Manager** | Inspect applications, storage and package details; manage supported packages with safeguards and backup options. |
| **App Compiler** | Run supported Android ART compilation modes for selected apps. |
| **ADB Shell** | Run commands through the authenticated Access Domain, with streamed output, command history, TXT export and background execution. |
| **File Manager** | Browse supported storage locations, manage files and archives, and perform authorized file operations. |
| **APK Editor** | Inspect and edit supported APK resources and metadata, handle split APK sets, rebuild and sign output. |
| **Network Lock** | Access supported Vivo/iQOO network RAT and band-lock screens. |
| **Access Domain** | Set up and manage rootless privileged access through Wireless ADB, Shizuku or a generated activation command. |

Customize quick access, themes and fonts, and explore [QSpoof](https://t.me/iqoo_neo10_channel/700) through its community link.

## Download

**[QTools — GitHub Releases →](https://github.com/JoyBoy6996/QTools-for-originos/releases)**

### Compatibility

- Android devices with a **64-bit ARM (arm64-v8a)** architecture.
- Designed and tested primarily for compatible vivo/iQOO devices running OriginOS.
- Wireless ADB activation requires Android 11 or newer and the owner device profile.
- Shizuku in ADB shell mode is an optional activation path for supported tools.
- Hardware readings and vendor controls vary by model, chipset, firmware and permissions. Unsupported functions may be unavailable.

## Getting started

1. Download and install the official QTools APK.
2. Open the app and complete the introductory prompts. Optional diagnostic sharing is your choice.
3. Open **Access Domain** from Home.
4. Choose a supported activation method:
   - **Wireless ADB:** follow the in-app steps to enable Developer options and Wireless debugging, then pair your device.
   - **Shizuku:** start Shizuku using ADB, grant permission and activate the Domain.
   - **Activate using command:** copy the command generated inside QTools into an authorized computer ADB or Android shell.
5. Confirm that the Domain is active. Grant additional permissions only for the tools you use.

You can view hardware information without enabling every permission. For the FPS overlay, grant display-over-other-apps access when requested. Background services may also need notifications and appropriate battery settings.

Access can survive closing the main app under supported conditions, but Android may terminate processes. After rebooting, or if the Domain is no longer active, reactivate it as needed.

### Record your first gaming session

1. Open the **FPS** tab and start monitoring.
2. Use the floating overlay to choose a recording duration.
3. Launch your game and play normally.
4. Stop the recording and open the saved session.
5. Review the charts, compare with another session, or export the report.

To share a report online, explicitly choose **Share** on a completed session and confirm the upload.

## Updates

Check for new releases from the update row in **Settings**, directly below **About QTools**. QTools checks GitHub Releases and provides the official download link when an eligible newer version is available. Updates are not installed silently.

When updating, use an APK signed with the same signing certificate. If you need to switch from a development-signed build to a differently signed release, first export important reports and resolve active system settings or recovery states before uninstalling.

## Privacy & data

QTools is designed to keep performance measurements and session history on your device by default.

| Data or activity | Behavior |
| :--- | :--- |
| **Local recordings and exports** | Saving, viewing and exporting sessions locally does not upload the report. |
| **Session link sharing** | Uploads a visual PDF snapshot to the cloud only after you explicitly choose and confirm Share. Links are unlisted and expire after 30 days; you can revoke them before expiry. Anyone with the link can read the report. |
| **Optional diagnostics** | Off by default. Consent enables anonymous aggregate usage and operation-outcome counts, coarse app/device compatibility fields and coarse error categories. Change your preference in Settings → Privacy. |
| **Downloads and updates** | Official tracked download links count link requests; GitHub provides its official download counters. |
| **Active-user tracking** | No active-user heartbeat or unique installation identifiers. |

Optional diagnostics do not include your shell commands, package names, session contents, serial number, stack traces or exception messages. Revoking a report link cannot recall copies other people already downloaded.

## Important limitations

- **FPS:** measured presentation activity is not necessarily identical to a game's internal FPS counter. Floating windows and OEM behavior can affect detection.
- **Performance controls:** CoreSync, frame interpolation, refresh rate and Game Mode settings depend on verified firmware support. Higher settings can increase heat and battery drain; they do not guarantee an FPS improvement.
- **System operations:** shell commands, package changes, APK editing and network settings can affect device behavior. Review changes, keep backups and restore temporary controls before removing QTools.
- **Network Lock:** changing RAT or bands can affect cellular calls and connectivity. Use the native interface to restore the previous settings.
- **Background execution:** Android force-stop, system process termination and battery restrictions cannot be bypassed. Continuous recording is not guaranteed after an engine process is killed.

## Bug reports & feedback

Found a bug or a device-specific issue? Join the [Telegram support group](https://t.me/iqoo_neo10) or open a [GitHub issue](https://github.com/JoyBoy6996/QTools-for-originos/issues/new).

Please include:

- Device name and OriginOS/Android version
- QTools version and affected tool
- Steps to reproduce
- A screenshot or screen recording, if possible

Remove private information, pairing codes and sensitive command output before sharing. Feature requests and compatibility feedback are welcome.

## Development

QTools uses React Native and TypeScript for the interface, Kotlin for native Android modules and services, and Supabase Edge Functions for optional cloud functionality.

The source repository generates the Android project using the bootstrap script:

```bash
git clone https://github.com/JoyBoy6996/QTools-for-originos.git
cd QTools-for-originos
bash scripts/bootstrap.sh
```

Use the [Android build workflow](.github/workflows/android.yml) for the reference CI build and regression suite. Review the maintainer-owned signing and security gates before distributing a production APK. Do not commit signing credentials or backend secrets.


## Credits

**Developer:** [JoyBoy](https://github.com/JoyBoy6996)

**Contributors:** Mahesh · Aditya · `##UNKNOWN` · Atom · Soum

Thank you to everyone who tests builds, reports firmware-specific issues and helps improve QTools.

### Third-party notices

QTools incorporates third-party components and references with their own applicable license terms. The native file manager includes components adapted from [Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next/tree/acf26ca97515449a6d831fd1ae352090fa12d4a7) (Apache 2.0). See the [license notices](assets/licenses/), [Universal Android Debloater license](assets/uad/LICENSE) and [UAD notice](assets/uad/NOTICE.txt). Network Lock references GPL-3.0 upstream behavior; distribution obligations and dependency/font permissions must be reviewed before a production release. The repository does not currently declare a project-wide license.

---

<h2 align="center">Support QTools</h2>

<p align="center">
  If QTools makes your OriginOS experience better, consider supporting its development.<br>
  A star, a useful bug report or a donation helps the project grow.
</p>

<p align="center">
  <a href="https://github.com/JoyBoy6996/QTools-for-originos"><strong>Star on GitHub</strong></a> ·
  <a href="https://t.me/iqoo_neo10"><strong>Join Telegram</strong></a> ·
  <a href="https://t.me/iqoo_neo10_channel/1235"><strong>Donate</strong></a>
</p>

<p align="center"><em>Built with passion for the OriginOS community.</em></p>


### Screen Recorder (screen-recorder branch)

- Turn on the recorder to display movable Record/Stop, Pause/Resume and elapsed-time controls. Drag the timer to reposition them.
- Tap Record and approve Android's screen-sharing dialog. Select the game/app rather than the entire display for clean app-only capture. The floating control window is marked secure; full-display exclusion (including whether a black region remains) must be verified on each firmware.
- Phone Native uses the largest advertised display mode, oriented when Record is pressed. Game Native requires Access Domain and a uniquely detected SurfaceView output buffer for the selected game. This is not necessarily the game's internal render resolution. Unknown/ambiguous dimensions and unsupported encoder combinations fail explicitly.
- H.264/H.265, 30/60/90/120 FPS targets, automatic/custom bitrate, mic and optional Android playback audio; actual rates and audio availability depend on the hardware/app. Playback capture can be refused by the recorded app. Simultaneous playback and microphone capture requires vendor support.
- Optional thermal stop follows Android thermal status. Optional performance recording starts only if FPS Monitor is already running and no other performance recording is active; it does not pause with the video. Files are published to Movies/QTools.
- This branch requires real-device validation of secure-overlay behavior, capture picker/orientation, audio synchronization, sustained high-FPS capture, and process/storage interruptions.
