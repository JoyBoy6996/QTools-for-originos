# QTools — Beginner's Guide

QTools is a rootless Android toolkit built for vivo and iQOO phones running OriginOS. It helps you monitor gaming performance, understand battery and hardware usage, manage apps and files, and adjust supported system settings.

You do not need to root your phone or unlock its bootloader. Some tools require **Access Domain** before they can work.

> CoreSync supports **iQOO Neo 10 (I2405) and iQOO 15 (I2501)** after an on-device compatibility check. Other vendor-specific tools may also be limited by your phone model, Android version and firmware.

## Contents

- [Installation and initial setup](#installation-and-initial-setup)
- [Access Domain](#access-domain)
- [Home and navigation](#home-and-navigation)
- [FPS Monitor](#fps-monitor)
- [Performance recording and session reports](#performance-recording-and-session-reports)
- [Gaming and performance tools](#gaming-and-performance-tools)
- [Monitoring tools](#monitoring-tools)
- [System utilities](#system-utilities)
- [Settings and customization](#settings-and-customization)
- [Updates, privacy and sharing](#updates-privacy-and-sharing)
- [Troubleshooting](#troubleshooting)
- [Support](#support)

## Installation and initial setup

1. Download the latest official ARM64 APK from [GitHub Releases](https://github.com/JoyBoy6996/QTools-for-originos/releases).
2. Open the downloaded file and install it. If Android asks, allow installation from the app you are using to open the APK.
3. Open QTools. On a fresh installation or after an update, open the Support Group, Telegram Channel and GitHub repository links, return to QTools, then tap **Continue**.
4. Complete the welcome prompts. Optional diagnostics are your choice and are not required to use the app.
5. Open **Home → Access Domain** to enable privileged tools.
6. Grant additional permissions only when a feature needs them.

QTools is designed for 64-bit ARM devices. Wireless ADB requires Android 11 or later and the device's main owner profile. A feature marked unsupported may not work on your firmware even if another iQOO or vivo phone supports it.

### Permissions explained

| Permission or access | Why it is needed |
| --- | --- |
| Access Domain | Allows supported Android shell operations without root. |
| Display over other apps | Shows the floating FPS and hardware overlays over games. |
| Notifications | Displays monitoring, recording, pairing and background operation controls. |
| Background/battery settings | Helps Android keep monitoring services running when you leave QTools. |
| Usage access | Provides supported app storage and battery usage information. |
| Install unknown apps | Lets Android open APK installation requests from QTools. |
| Storage folder access | Allows saving exports to a folder you choose. |

Do not grant unrelated permissions or disable security features just to make a tool work.

## Access Domain

Access Domain is QTools' authorized background shell connection. It provides access to system information and supported settings that ordinary apps cannot normally read or change. The Domain runs with Android shell privileges, not root.

### Wireless Debugging

1. Open **Home → Access Domain**.
2. If Developer Options are unavailable, open Device Info from QTools and tap the build/version number seven times until Developer Options are enabled.
3. Open Developer Options and enable Wireless Debugging while connected to a trusted Wi-Fi network.
4. Tap **Pair device** in QTools and use Android's **Pair device with pairing code** option.
5. Follow the in-app pairing notification or prompts and enter the code shown by Android when requested.
6. Tap **Activate Domain** and wait for QTools to verify the connection.

Once the Domain is running, QTools can perform supported operations independently of the initial pairing connection. Saved pairing may help reconnect, but Android may require you to pair again.

### Managing the connection

- **Check again:** refreshes the connection status.
- **Reset pairing:** clears the saved Wireless ADB pairing identity so you can pair again.
- **Recover Domain:** helps stop stuck Domain processes.
- **Reset Domain:** stops Domain and clears its activation credentials; activation will be needed again.
- **Turn off debugging:** lets you manage debugging settings after you have finished using access.

Stop monitoring, CoreSync and active tweaks before recovering or resetting access. Domain may survive closing QTools, but it is not guaranteed to survive Android process termination or a reboot. Reactivate it when needed. If turning off debugging disconnects access, reactivate through Wireless Debugging.

## Home and navigation

The bottom navigation has four main tabs:

| Tab | What you can do |
| --- | --- |
| **Home** | View live hardware, connection status and quick-access shortcuts. |
| **FPS** | Start monitoring, customize overlays and open recordings. |
| **Tools** | Browse or search all available utilities. |
| **Settings** | Change appearance, permissions, efficiency, privacy and check updates. |

Swipe between tabs or tap the navigation pill. On Home, tap **Edit** under Quick access to choose and arrange up to four shortcuts.

Tap a hardware tile to see more details:

- **Processor and graphics:** CPU cores, clock speeds, utilization and available GPU readings.
- **Memory:** RAM and available swap/ZRAM details.
- **Storage:** used and free storage.
- **Battery:** charge, temperature, health-related readings and cycle count when available.
- **Display and network:** resolution, supported refresh rates and network information.

A dash means the reading is unavailable, stale or blocked by the phone. It does not mean the value is zero.

## FPS Monitor

**What it does:** Measures Android presentation activity and shows an FPS reading with supported CPU, GPU, temperature, memory and other hardware metrics.

**How to use:**

1. Activate Domain or connect a compatible monitoring provider.
2. Open the **FPS** tab and grant floating-overlay and notification permissions if requested.
3. Start monitoring and open your game.
4. Move the floating overlay to a comfortable position.
5. Return to QTools and stop monitoring when finished.

**Uses:** Check whether gameplay is smooth, detect stutters, compare graphics settings and observe temperature or resource usage.

QTools measures presented frames rather than directly reading every game's internal FPS counter. Frame interpolation, floating windows and system rendering can create differences between the in-game counter and QTools. Display refresh rate (Hz) is not the same as game FPS.

### Main and secondary overlays

Open **FPS → Overlay customization**.

- **Main overlay:** compact live readings and recording controls. Tap it to start or stop a session.
- **Secondary overlay:** an additional live display for up to 10 selected metrics; it does not control recording.
- Both overlays can run together. Choose supported metrics, layout, size, opacity, labels and colors, including a custom color.

**If the overlay vanishes:** check overlay permission, notification settings and background restrictions; reconnect access and restart monitoring if necessary.

## Performance recording and session reports

**What it does:** Saves a performance session locally so you can review gameplay after you finish.

1. Start FPS monitoring.
2. Tap the main overlay to choose a recording duration and begin recording.
3. Play your game normally.
4. Tap the overlay again to stop, or wait for the selected duration to finish.
5. Open the saved session under **FPS → Sessions**.

### Understanding your report

| Reading | Meaning |
| --- | --- |
| Average FPS | Overall measured frame rate during the session. |
| 5%, 1% and 0.1% low FPS | Performance during the slowest groups of frames; higher generally means smoother worst-case gameplay. |
| Jitter | Variation in frame timing; lower generally indicates more consistent pacing. |
| Frame time | Time between presented frames in milliseconds; useful for finding stutters. |
| Temperatures | Available CPU, GPU, battery and other sensor readings. |
| CPU/GPU, RAM and frequencies | How hardware resources behaved during gameplay. |
| Battery & power | Available energy use, consumed charge, estimated drain and battery temperature. |
| Network and storage activity | Available device-wide activity, not necessarily activity caused only by the game. |
| Coverage | How much usable measurement data was captured. |

Use **More metrics** and tap graphs to inspect details. Open **Compare sessions** to compare two recordings, preferably on the same game, graphics settings, duration and similar device temperature.

You can rename a report, add a note, export it as PDF, PNG, CSV or JSON, or delete it. On the first local save, select any writable folder (the QTools folder in internal storage is recommended) when asked. Change or reset access from Settings → Storage. **Share session link** is explained in [Updates, privacy and sharing](#updates-privacy-and-sharing).

**Troubleshooting:** If readings are missing, check Domain, permissions and firmware support. Keep recording services running and avoid force-stopping the app. Interrupted or incomplete sessions may contain gaps; missing readings are not estimated or guaranteed to be recoverable.

## Gaming and performance tools

### Game Library

Open the Game Library from the app's game/library shortcut or supported game selection flow. View recognized games and add an installed app manually if it is missing. Stop FPS monitoring before changing the library.

**Uses:** Helps QTools recognize and organize games for its gaming and monitoring features. Adding an app does not automatically boost it.

### CoreSync (iQOO Neo 10 & iQOO 15)

**What it does:** Requests higher CPU and memory frequency floors through the compatible OriginOS performance service for a limited time. This can reduce frequency ramp-up delays in some workloads; it does not guarantee higher FPS or lock the live clocks.

1. On a supported iQOO Neo 10 or iQOO 15, open **Tools → CoreSync** with authorized access.
2. Tap **Check compatibility** if requested and allow the short test to finish.
3. Select a duration from 10 to 90 minutes. MAX uses the currently permitted maximum frequency floors.
4. Slide to activate. Check the state and remaining time.
5. Slide to stop when finished, or allow the request to expire. Use the history icon to review previous sessions.

A new firmware does not remove device eligibility. QTools rechecks its known hardware mappings and only enables MAX when every required resource responds and restores correctly. Requested frequency floors are not measured live frequencies. Android and thermal limits remain in control. Do not stack performance tweaks blindly or continue if the device becomes uncomfortably hot.

**Troubleshooting:** If unsupported or unverified, do not force activation. Reconnect the original provider if a session needs stopping, wait for expiry when stop is unavailable near the end, and follow recovery instructions if the state is uncertain. A reboot may be needed for recovery.

### Force Refresh Rate

**What it does:** Requests a supported display refresh rate through vivo's display management system.

1. Open **Tools → Force Refresh Rate**.
2. Select an available rate.
3. Check the requested and active rates. Enable **Restore on reboot** only if you want QTools to attempt reapplying the saved rate.
4. Tap **Reset to system default** to undo the request.

**Uses:** Test display responsiveness and supported refresh-rate behavior. It cannot unlock unsupported display modes or guarantee a matching game FPS.

**Troubleshooting:** If the rate changes back, the app, system policy, temperature or firmware may be overriding the request. Reset to default and refresh status.

### Game Mode Editor (Beta)

**What it does:** Configures supported Android game interventions for selected games, such as game mode, FPS limits and resolution scaling.

1. Open **Tools → Game Mode Editor** and select a game.
2. Review the available modes and select the desired FPS limit and resolution scale.
3. Tap **Apply configuration** or **Apply & launch game**.
4. Check the result. Restart the game if needed.
5. Use **Reset to default** to remove the changes.

**Uses:** Lower rendering resolution may reduce GPU work, while FPS caps may improve consistency or reduce power use. Lower resolution can reduce image quality.

**Troubleshooting:** Games and firmware may ignore interventions. Refresh the configuration and reset if a previous operation is uncertain. This does not unlock a game's unsupported FPS setting.

### Frame Interpolation & Super Resolution (Experimental)

**What it does:** Sends native graphics enhancement requests to compatible OriginOS services. Frame interpolation attempts to generate additional displayed frames; Super Resolution requests image enhancement.

1. Open **Tools → Frame Interpolation & Super Resolution**.
2. Tap **Add application** and select a game.
3. Open its profile, enable Frame Interpolation and/or Super Resolution, and choose a supported preset or experimental custom source/target FPS pair.
4. Keep authorized access available and launch the game. Check the engine status and notifications.
5. Use **Thermal protection** to set pause/resume limits and leave protection enabled. Resume-after-reboot still needs authorized access.
6. Disable the profile or remove the application when finished; resolve restoration prompts if shown.

**Uses:** Experiment with smoother displayed motion or enhanced visuals on compatible devices. Interpolation does not increase the game's actual rendering or input-response rate; artifacts and added latency are possible.

**Troubleshooting:** If the engine is waiting, open the selected game in the foreground, avoid floating or split-screen windows while testing, check access and temperature, and use **Diagnostics**. A configured target is only a request, not proof that interpolation is working. Unsupported games or firmware may ignore it.

### QSpoof

Tap **QSpoof** in Tools to open its Telegram community link. It is an external utility reference, not a built-in QTools engine. Review the external project's instructions and risks independently; QTools does not control what it changes.

## Monitoring tools

### RAM Monitor & Smart Boost

**What it does:** Displays memory use, swap, ZRAM and eligible running processes when the Domain can read them.

1. Open **Tools → RAM Monitor** with active Domain access.
2. Review RAM and swap usage and inspect running processes.
3. If needed, stop FPS monitoring and tap **Quick Boost**, then confirm.
4. Check the result. You can also add QTools' RAM Boost Quick Settings tile in Android.

**Uses:** Identify memory-heavy apps and reclaim memory from eligible cached/background processes. Quick Boost does not permanently create extra RAM; apps may reload, and background work can be interrupted.

**Troubleshooting:** Stop live FPS monitoring before process inspection or boosting. Reconnect Domain and refresh. Avoid repeated boosting; Android normally manages cached memory automatically.

### Battery Monitor

**What it does:** Records supported battery and charging/discharging information in the background.

1. Open **Tools → Battery Monitor** and start or resume monitoring.
2. Allow notifications and suitable background access.
3. Use the phone normally or charge it as usual.
4. Review battery sessions, charging/discharging history and available app usage estimates.

**Uses:** Compare screen time, sleep time, charge gained, drain and temperatures across recorded intervals. App-level battery estimates come from Android and can be incomplete or revised.

**Troubleshooting:** If the history is empty, start monitoring and allow enough time for a session. Missing intervals are not estimated. If app usage is unavailable, refresh it and confirm the required access. Sensor readings and cycle counts depend on the device.

## System utilities

### System Tweaks

Open **Tools → System Tweaks**, connect the required provider, and refresh the current settings before changing anything. Make one change at a time so you know what affected the phone.

| Feature | How to use and what it does |
| --- | --- |
| BOOST+ / Monster Ultra | Toggle the supported performance settings on or off. May change vendor performance behavior and increase battery use or heat; no guaranteed FPS gain. |
| Enhanced Touch | Close games first and enable the supported high-rate touch mode. This requests vendor touch behavior, not a guaranteed sampling rate or reduced latency. |
| Status Bar Clock Seconds | Toggle seconds in the status-bar clock if supported. |
| Status Bar Icon Manager | Select which supported icons to hide or show. Hiding an icon does not disable its underlying service. |
| Disable Rotation Suggestions | Hide Android's rotation suggestion where supported. It does not force landscape or portrait mode. |
| Animation Speed | Set window, transition and animator scales, then apply. Smaller values make system animations shorter; they do not increase gameplay FPS. Use the 1× reset if necessary. |
| Full Brightness | Request the supported brightness setting. Use only when needed; higher brightness can increase heat and battery drain. |
| Custom Screen Timeout | Enter minutes and seconds, then apply the desired screen timeout. |

Use **Restore original** or **Restore Original Settings** for the relevant backed-up changes. If a previous touch profile recovery option appears, follow it instead of enabling another touch modification.

**Troubleshooting:** Unsupported or externally controlled settings may be read-only or unavailable. Reconnect the original provider, refresh, and restore before retrying. Do not repeatedly apply a setting that cannot be verified.

### App Manager

**What it does:** Lists installed user and system apps and provides supported package-management operations.

1. Open **Tools → App Manager** and search or filter the list.
2. Tap an app to view package name, version, storage, APK components, permissions and dependency/risk information.
3. Choose an available action: launch, force-stop, disable, enable, uninstall, restore an eligible system app, clear data or extract its APK.
4. Review confirmations and the operation history. Use **Install APKs** to select APK files and continue in the Android installer.

**Uses:** Find unwanted apps, inspect storage, export package information and back up APK files.

> An APK backup is not a backup of personal app data. Clearing data or uninstalling can remove local information. Avoid disabling essential system apps or apps with unknown dependencies; risk classifications are guidance, not a guarantee.

**Troubleshooting:** If an action is blocked, read the risk/protection message. Grant Usage Access for available storage statistics and reconnect authorized access for privileged actions. Android does not permit every operation on every package.

### App Compiler

**What it does:** Requests Android ART compilation for a selected app. It can change how app code is prepared for execution.

1. Open **Tools → App Compiler**, select an app and inspect its current profile.
2. Select a compilation mode and tap **Apply**.
3. Wait for completion and refresh the profile.

| Mode | Meaning |
| --- | --- |
| Speed Profile | Recommended starting point: profile-guided compilation. |
| Speed | More extensive compilation; can use more storage and take longer. |
| Verify | Code verification with minimal compilation optimization. |

**Uses:** Test app startup or execution behavior. Compilation does not guarantee better gameplay or higher FPS. Avoid compiling during gameplay.

**Troubleshooting:** Reconnect the original provider if compilation is unfinished, use **Recover** if offered, or wait for it to complete. **Reset compilation** clears local compilation/profile data; it is not an exact restoration of the old state.

### ADB Shell

**What it does:** Runs shell commands through the authenticated Access Domain and displays their output.

1. Open **Tools → ADB Shell** with Domain active.
2. Enter a command or use the built-in command library.
3. Execute it, read the result and exit status, then cancel if needed.
4. Use command history, saved commands and TXT export for later reference.

Begin with safe read-only commands such as:

```sh
id
getprop ro.product.model
dumpsys battery
df -h
```

**Uses:** Inspect system information and troubleshoot supported Android operations. Commands can continue independently of the UI while the Domain remains active, but individual executions have a timeout (30 seconds in v1.0.0).

**Troubleshooting:** Permission denied means Android restricts that operation; QTools is not root. If output is incomplete, a process may still be running. Never execute commands you do not understand, especially those that delete files, change settings or disable apps.

### Network Lock

**What it does:** Opens supported vivo/iQOO network control interfaces, including NR Lock (network mode) and Band Lock (cellular bands).

1. Stop FPS monitoring and connect the required access.
2. Open **Tools → Network Lock**.
3. Choose **NR Lock** or **Band Lock** and use the supported native controls.
4. Note the original selections before changing them; restore automatic/default selections when finished.

**Uses:** Troubleshoot supported cellular network options. Locking a mode or band cannot guarantee better signal or lower ping.

**Troubleshooting:** If calling, SMS or mobile data is affected, immediately restore the original/automatic network settings. If the tool displays an assistant recovery prompt, open Recovery and follow its instructions to restore the assistant configuration. Do not change unfamiliar radio settings or bypass unsupported-device restrictions.

### Download Manager

If you only know a webpage, tap **Mini browser**, enter its address or search, then tap its download button or **Detect files**. Select up to eight HTTP(S) files, review their names and download settings, and start or queue them. Browser login cookies are kept in memory for the selected file path; if a temporary link or session expires, pause the task and choose **Refresh link in Mini Browser**. Existing byte ranges are retained only when the server proves the file is unchanged. Browser-generated blob files up to 8 MiB can be captured one at a time; POST-only, protected streaming, and unsupported schemes are not replayed. Private browsing isolates browser data on Android 9+; files you explicitly download still appear in the Download Manager.

Open **Tools → Download Manager**, choose **New download**, paste a direct HTTP(S) file URL, choose the number of connections, then tap **Download**. Text links can also be shared from a browser. Files are exported to **Download/QTools** by default on Android 10 or newer, or to a folder you select using Android’s folder picker. Custom folders must support safe file creation and renaming. You can set a per-file or global speed limit, queue multiple downloads, choose a priority, move queued jobs up/down, or schedule a download for a later time.

Use **Pause** and **Resume** for supported servers. A valid server range response and resource validator are required to safely reuse parallel segments. Single-stream downloads may restart from zero. If a signed URL expires, pause the task, edit the URL, and resume; a mismatched file is rejected. Select **Restart** only to intentionally discard the old partial data.

Android can stop background work; persisted jobs can be resumed from the app. The foreground notification offers Pause all. On newer Android, automatic start after reboot or an inexact scheduled time may require tapping the notification or reopening QTools. If notification access is denied, reopen QTools to start the queued work. Direct HTTP downloads remain subject to Android’s cleartext network policy; prefer HTTPS. Actual speeds depend on the server and connection. Select an active download to inspect its speed history, retries and individual segments. A verified download whose export was interrupted can be saved again without downloading the bytes again.

### File Manager

**What it does:** Browses and manages files in supported storage locations using Domain access.

1. Open **Tools → File Manager**.
2. Use quick locations such as Internal storage, Data, OBB, Temp, System or Root as available.
3. Open files or long-press to select them. Use copy, cut/move, paste, rename, delete, ZIP/extract, and other available actions.
4. Bookmark frequently used folders, create folders, sort files or show hidden files using the available controls.

**Uses:** Organize files, inspect supported Android directories, work with archives and back up supported external app data/OBB using the dedicated backup option. Review the destination and restore warnings; the selected app may be stopped during backup or restore.

**Troubleshooting:** Root and system directory shortcuts do not grant root access. Android permissions and read-only partitions still apply. Check free space and access before large transfers. Never delete unknown system files; keep backups before restoring data.

### APK Editor (Beta)

**What it does:** Inspects and edits supported Android APK resources and metadata, then rebuilds and signs modified APKs.

1. Open **Tools → APK Editor**.
2. Select **Open APK** or choose an installed app.
3. Review the workspace and make supported edits, such as name, icon, declared permissions, strings, colors or assets where available.
4. Use Undo/Redo and review the changes.
5. Choose QTools' local signing key or your own PKCS#12 signing key.
6. Tap **Build & sign APK**, then save, share or install the verified output.

**Uses:** Inspect and customize APKs that you own or are authorized to modify. Adding a manifest permission does not automatically grant that permission.

**Troubleshooting:** Rebuilt APKs signed with a different key usually cannot update the original app. Uninstalling to install an edited app may delete its data. Back up important information and signing keys; uninstalling QTools may remove its local signing key. Some APK structures or modifications are unsupported.

#### Split APK Editor / AntiSplit

Use this option for multi-part applications (APKS, XAPK, APKM or multiple APK files).

1. Import a complete APK set or choose an installed split application.
2. Inspect the modules and make supported edits.
3. Choose **Preserve split structure** to keep splits, or **AntiSplit** to merge when compatibility analysis permits.
4. Build/sign using a consistent signing configuration and save, share or install the verified result.

**Troubleshooting:** Missing required splits, incompatible ABIs or unsupported resources can prevent merging or installation. Use the complete original set and preserve the split structure if merging is unsupported. Do not assume every bundled app can become one APK.

## Settings and customization

- **Theme:** choose your preferred light, dark, AMOLED or system-following appearance.
- **Accent colour:** change the app's accent; overlay colours can also be customized separately.
- **Font:** choose a bundled font or import a supported font file you are allowed to use.
- **Haptic feedback:** turn control vibration on or off.
- **Efficiency:** select the monitoring preset that balances responsiveness and resource use for your needs.
- **Keep screen awake:** prevents the screen from sleeping while live FPS monitoring is visible, if enabled.
- **Recording notifications:** control available recording notifications.
- **Permissions:** review overlay, notification, background and Domain access.
- **Hardware, Display and Network:** open detailed system information screens.
- **About QTools:** view app version, developer, contributors and official community links.
- **Advanced diagnostics:** inspect available resource, sampling and rendering information when troubleshooting. Do not share raw output containing personal data.

## Updates, privacy and sharing

### Checking for updates

Open **Settings → Check for updates** below About QTools. Tap to refresh if necessary, then open the official release or download link when a newer compatible version is available.

Use APKs signed with the same release certificate for in-place updates. Do not uninstall an existing release without backing up important reports and restoring active tweaks. Complete the community links again after an update as prompted. If access is lost, reactivate Domain.

### Sharing reports

Report history and exports are local by default. To create an online link:

1. Open a completed performance session.
2. Tap **Share session link**, then review and confirm the upload.
3. Copy or share the generated PDF link.

Links are unlisted and expire after 30 days. Anyone with the link can view the report. You can revoke access using the share-link controls when available, but this cannot remove copies that someone has already downloaded. For private sharing, export the report locally instead.

### Optional diagnostics

QTools diagnostics are off by default. You can choose to share anonymous aggregate usage and operation-outcome counts, coarse compatibility information and error categories under **Settings → Privacy**. You can turn this off at any time.

The optional diagnostic feature does not collect shell commands, package names, session contents, serial numbers, raw stack traces or exception messages. Official tracked download links count requests; QTools does not use an active-user heartbeat.

## Troubleshooting

| Problem | What to try |
| --- | --- |
| Domain is inactive after restarting the phone | Enable Wireless Debugging and reactivate using your saved pairing. |
| Wireless pairing fails | Use a trusted Wi-Fi connection, reopen the pairing prompt, check notifications and enter the current code. Reset pairing if needed. |
| Domain is connected but a tool is unavailable | Refresh connection status, check that the correct provider is selected and review the tool's compatibility message. |
| Monitoring stops when leaving QTools | Allow notifications and background usage in Android settings. Avoid force-stop or aggressive background cleanup. Reconnect and restart monitoring if needed. |
| FPS is missing or different from the game counter | Verify provider access, keep the game foregrounded, check display mode and allow new samples. Presented FPS and internal game FPS may differ. |
| Interpolation or refresh rate does not apply | Check compatibility, foreground app, current thermal conditions and vendor readback; restore defaults before retrying. |
| CPU/GPU temperature or utilization is blank | The device may not expose that sensor or permit access. A missing value is not zero. |
| Performance is worse or the phone is getting hot | Stop performance requests, restore defaults, lower in-game settings and let the phone cool. Test one feature at a time. |
| CoreSync cannot activate | Confirm you are using a supported iQOO Neo 10 or iQOO 15, complete its compatibility test, and resolve any existing session or recovery state. |
| App Manager cannot change a package | Read the protection/dependency warning; use supported actions only. |
| APK cannot be installed | Check architecture, required split files, signing certificate, version compatibility and installation permission. |
| A report link or update download fails | Check internet access, retry later or use the direct official GitHub release/local export instead. |
| Settings cannot be restored | Reconnect the original provider, follow the tool's recovery controls and retry. If instructed, restart the phone; persistent settings may still need manual restoration. |
| QTools freezes or crashes | Stop active operations if possible, reopen QTools, and check for updates. Report reproducible issues through the support group. |

### Before resetting or uninstalling QTools

1. Stop FPS, battery and frame-engine monitoring.
2. Stop CoreSync and wait for any outstanding timed request to finish.
3. Restore changed System Tweaks, Game Mode, refresh-rate and network settings.
4. Complete any outstanding recovery prompts.
5. Export important session reports and APK/file backups.
6. Stop or reset the Domain if necessary.

Uninstalling QTools does not automatically restore every Android or vendor setting you changed. Only clear app data or uninstall after you have saved everything important.

### A simple first gaming test

1. Activate Domain and enable the main FPS overlay.
2. Record a normal gaming session with default settings (for example, 30 minutes).
3. Review average FPS, low FPS, jitter and temperatures.
4. Change one supported setting only, then repeat the same test under similar conditions.
5. Compare the two sessions. Keep settings that provide a measurable benefit without excessive heat, drain or instability; restore the others.

Avoid applying multiple boosts at once. A game that is already running smoothly may not benefit from additional performance requests.

## Support

- [Official releases](https://github.com/JoyBoy6996/QTools-for-originos/releases)
- [Telegram support group](https://t.me/+nTutbLVD6fo3NTZl)
- [Telegram channel](https://t.me/+kvlRCoPVxHVlOTA1)
- [GitHub issues](https://github.com/JoyBoy6996/QTools-for-originos/issues)
- [Support development](https://t.me/c/2112511839/1235)

When reporting a bug, include your device name, OriginOS/Android version, QTools version, affected tool, steps to reproduce and a screenshot or screen recording if possible. Remove private information, pairing codes, credentials and sensitive command output.

[Back to README](README.md)
