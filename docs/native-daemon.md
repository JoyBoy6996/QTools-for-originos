# QTools Daemon — experimental integration

This branch is based on v1.0.0 beta. It implements an optional, owner-authorized shell UID 2000 provider using Android abstract Unix-domain sockets, kernel peer UID checks on both ends and per-request HMAC-SHA256 authentication. No TCP listener or unrestricted command endpoint. The activation key remains in native app-private no-backup storage, with explicit secure dialog display. The key is intentionally disclosed to a trusted ADB host; it is not hardware-backed. Activation is manual, no root or boot restart. No external network access is needed for the daemon.

## Activation and lifecycle
Use Bash/WSL with authorized ADB and a single selected device. Install this branch's test APK; go to Settings > Privilege provider > Show private activation key. Run `bash scripts/start-qtools-daemon.sh` and enter the key in the private terminal (input may echo). Refresh status; select QTools Daemon only after authentication. App ID com.qtools.originos, generated class com.qtools.QToolsDaemonMain, owner profile only. The fixed socket may be occupied by another process: never weaken peer checks or broadly kill processes. If activation fails, inspect `adb logcat -d -s QToolsDaemon appproc AndroidRuntime`. Stop the daemon explicitly before upgrade/uninstall. If the key is lost or stop cannot be verified, reboot before reactivation. The old daemon expires after 24 hours without authenticated requests. The FPS monitor lease expires after 15 seconds without an authenticated FPS snapshot/record request; app loss does not leave a sampler running indefinitely. The daemon itself may remain after closing UI, subject to Android/OEM cleanup. No automatic reactivation.

## Scope
FPS monitor, history checkpoint integration, hardware metrics, Game Mode Editor use existing engines with a typed authenticated transport. Legacy frame capture, App Manager, ADB Shell and Network Lock retain Shizuku; Force Refresh Rate and Monster Mode are independent. Game Mode daemon operations are serialized and blocked while daemon FPS sampling is active. Native provider selection is explicit and does not fall back/retry mutations. Game Mode retains app-side journal and existing shell input validation. The daemon is not a generic Shizuku replacement. On-device pairing is not implemented. The transport is not audited by an external security assessor; SELinux, standalone ART, read/write deadlines, OEM process survival, memory, CPU and packaging must be tested. App Manager and Network Lock need a distinct context/Binder/recovery design before migration.

## Device acceptance
1. Confirm official Shizuku path still works for all existing tools.
2. Activate with owner-profile ADB and verify UID 2000, protocol 1, increasing uptime; unplug/disable ADB, close/reopen QTools, verify status.
3. Test duplicate activation, key mismatch, wrong UID peer and malformed payloads; do not bypass checks.
4. Select daemon; exercise FPS/overlay/recording and history, hardware readings, Game Mode inspect/apply/reset. Compare source, accuracy and overhead to Shizuku. Verify provider switching blocked during FPS or a Game Mode request.
5. Stop FPS, stop daemon, refresh status. Force-stop QTools while monitoring; after 15 seconds the daemon should cease sampling, with final local history limited to saved checkpoints. Verify no hidden monitor, no wake lock and no repeated process launch.
6. Reboot, verify inactive; reactivate manually. Stop before upgrade/uninstall. Test lost-key recovery via reboot. No persistence across reboot is claimed.
7. Validate actual OriginOS builds, idle PSS/CPU and battery use. Test denial by SELinux without falling back to an unauthenticated endpoint.

Production signing remains gated on the main branch; this is an experimental test artifact, not a stable release.
