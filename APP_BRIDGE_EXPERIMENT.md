# QTools App Bridge — restricted API v13 device experiment

The experimental branch creates a separate shell-UID worker from the authenticated Domain. It can deliver the public Shizuku v13 Binder to a matching application provider, verify the calling UID, package, current signer set, install/update identity and process callback, receive and resolve a permission request, and execute two fixed diagnostics (`id` and `getprop ro.build.version.sdk`) after explicit consent. Grants are in-memory, tied to an attached process, and do not survive worker restart.

## Test APKs
Install the branch's QTools test APK and the separate **QTools-Bridge-Probe** debug APK from Actions. Use a spare/test device. The initial experiment conservatively blocks Bridge startup when the official Shizuku manager is installed; it does not interfere with its services. Do not uninstall apps or disable security checks on a device you rely on for banking.

1. Activate QTools Domain using its existing authorized activation.
2. Access Domain → App Bridge → Inspect installed apps → Start Bridge → Deliver test Binder to QTools Bridge Probe.
3. Open the Probe and check Binder. Request permission; return to QTools, refresh Bridge status, and allow.
4. In Probe run id (expect UID 2000), read SDK version, and attempt the unsupported command (expect rejection).
5. Revoke from QTools; Probe must reject further diagnostic requests even if the SDK caches the previous result.
6. Request again, deny, test again; retry and allow. Stop Bridge; Probe must observe Binder death. Start Bridge and deliver again.
7. Force stop/uninstall/reinstall Probe; repeat with changed signing identity and fresh sessions. Test official manager installed, shared UID, owner/profile restrictions and Domain stop, reset, switching providers, update handover, expiry, crash, reboot and background app removal. Repeat baseline FPS / Frame Engine / CoreSync checks. Inspect only genuine banking app launch compatibility and honor all application security checks.

## Boundaries / remaining work
No arbitrary command execution, raw Binder forwarding, setprop, UserService, old API, persistent grants or automatic app-start delivery. The test client specifically calls the public AIDL remote-process API; other apps may depend on UserService and are not claimed compatible. Only explicitly approved fixed diagnostics exist; no new privileged public component is added to QTools. The separate debug client uses the ordinary protected Shizuku provider. Diagnostic output may be consumed after revoke if already returned; no new command can be requested.

This is a real, bounded on-device handshake and execution test, not a complete Shizuku replacement. CI compilation and actual device testing are required; no claim of verified runtime interoperability yet.

## Android 17 attribution fix
The normal ContentResolver path used an inherited framework package identity (`android`, UID 1000) in a shell-UID worker (UID 2000), which Android correctly rejected. The diagnostic bridge now acquires only the intended client's external provider through ActivityManager's permission-checked shell API, validates the returned provider owner and permission, calls with the real `com.android.shell` attribution, and releases the external reference in a finally block. Android 11 uses its string-identity API; Android 12+ uses AttributionSource. Test delivery after starting Bridge and verify both successful client attachment and denial for mismatched provider/UID. No broader execution capability was added.
