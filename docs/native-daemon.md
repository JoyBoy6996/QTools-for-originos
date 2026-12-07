# QTools Daemon — v1.1.0-alpha.2

Experimental branch, versionCode 4. Same application ID com.qtools.originos. The working v1.0.0 beta is untouched.

## One-tap activation
1. Start Shizuku in ADB shell mode (UID 2000). Grant QTools access when prompted.
2. Open QTools > Settings > Privilege provider > Start daemon.
3. The native app obtains a private 32-byte credential from its no-backup storage and sends it through an authorized, dedicated Shizuku UserService. The service only accepts the owner app's Binder UID and starts the installed base APK's daemon entry point with a fixed argv. The credential is transferred over stdin and cleared from byte arrays; it is never returned to JS, passed through argv or written to a shared script/clipboard.
4. The daemon checks shell UID, active owner profile and installed APK/UID. QTools authenticates the local socket peer and HMAC response before selecting it. The activation UserService is released independently. No claim of survival after Shizuku stops until device tests pass.
5. Stop FPS monitoring before switching providers, stopping the daemon or resetting credentials. The themed screen refreshes while visible and after resuming.

No private app-directory permissions are changed. The fixed launch routine is packaged in the APK instead of executing a writable script from app data. The prior PC script remains a legacy maintainer fallback for an already-known key; Alpha 2 intentionally does not reveal or export newly generated credentials. Manual PC-only activation without an existing key is not offered. No automatic launch on boot or hidden watchdog.

## Failure and recovery
- Offline or denied Shizuku: start it or grant permission. Root-mode Shizuku is not supported for this operation.
- Duplicate activation: reuse an authenticated daemon; never claim success from launch alone. If a different/stale process owns the socket, authenticated verification fails; do not kill arbitrary processes or weaken authentication.
- After timeout, refresh first. If the daemon cannot be stopped/authenticated, reboot before retrying. If its private key is corrupt, reboot and clear app data only after exporting important records and resolving active tool overrides. Do not clear data while the old daemon might remain.
- Stop daemon is authenticated; credential reset clears the key only after authenticated STOP acknowledgement. If the reply is lost, retain the original key.
- Stop before upgrading or uninstalling. Reboot if cleanup is uncertain. The daemon has a 24-hour inactivity expiry and an approximately 15-second FPS monitor lease; these are not hard real-time guarantees under deep sleep.
- Startup uses Android app_process/nohup/setsid. Whether the pipe is inherited, the detached process survives Shizuku service destruction, and SELinux permits the local socket depends on actual OEM firmware.

## Scope
FPS monitor, recording and session checkpoints, hardware metrics and Game Mode Editor use the native provider. Legacy capture, App Manager, ADB Shell and Network Lock retain Shizuku; Force Refresh Rate and Monster Mode are independent. No generic command endpoint, TCP listener, external network exposure or root support. Fixed framed authenticated local Unix socket IPC with peer UID checks on both ends and bounded client work. Game Mode journal, command validation and uncertainty handling remain intact.

## Device acceptance
- Install the new test APK (same signing identity required for in-place update; export data and reset overrides before uninstall).
- Test Shizuku offline, denied, wrong UID, authorized start, duplicate tap, and startup timeout. Verify UID 2000 and uptime.
- Stop Shizuku after activation; reopen QTools and compare uptime, FPS, recording/history, hardware and Game Mode. Test disconnect, background, app force-stop, idle, reboot and shutdown. Verify no duplicate monitor or unwanted launch.
- Select Shizuku, validate existing tools, select a running daemon again. Test switching during active recording or Game Mode request; blocked.
- Stop/reset credentials, activate again, verify authenticated status. No key appears in UI, shell command history, logs or shared storage.
- Measure overhead and test actual OriginOS versions and Shizuku forks. This branch is not a production release.

## Reference
Shizuku API UserService documentation: https://github.com/RikkaApps/Shizuku-API/blob/master/README.md ; Android LocalSocket: https://developer.android.com/reference/android/net/LocalSocket ; AOSP RuntimeInit: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/com/android/internal/os/RuntimeInit.java . Source review and host-side policy tests are not proof of Android launch/SELinux compatibility.

## Review notes
Activation policy is compiled and tested on a host JVM using the exact Git blob (c61405a889215844d7c769dd1cc3bbecc64050c0). Fixed argv, exact 32-byte input, incomplete/extra data rejection, partial reads and Kotlin stdin-field syntax passed. First review corrected Kotlin Java-field interop, process exit reporting and API-level guard. Second review added a bounded unbind acknowledgement, a second authenticated status probe after unbind, real Shizuku state reporting, stop/restart cooldown reset and non-inert status refresh controls. Actual detached-process behavior after Shizuku itself stops remains a device test; a successful post-unbind probe is not proof of indefinite survival.
