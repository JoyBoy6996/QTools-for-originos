# QTools App Bridge — experimental shell API v13

The initial restricted diagnostic phase created a separate shell-UID worker from the authenticated Domain. It can deliver the public Shizuku v13 Binder to a matching application provider, verify the calling UID, package, current signer set, install/update identity and process callback, receive and resolve a permission request, and execute two fixed diagnostics (`id` and `getprop ro.build.version.sdk`) after explicit consent. Those initial grants were in-memory and tied to an attached process. The current implementation is described below.

## Test APKs
Install the branch's QTools test APK and the separate **QTools-Bridge-Probe** debug APK from Actions. Use a spare/test device. The initial experiment conservatively blocks Bridge startup when the official Shizuku manager is installed; it does not interfere with its services. Do not uninstall apps or disable security checks on a device you rely on for banking.

1. Activate QTools Domain using its existing authorized activation.
2. Access Domain → App Bridge → Inspect installed apps → Start Bridge → Connect / refresh Binder for QTools Bridge Probe.
3. Open the Probe and check Binder. Request permission; return to QTools, refresh Bridge status, and allow.
4. In Probe run id (expect UID 2000), read SDK version, and run echo compatibility test (expect bridge-ok).
5. Revoke from QTools; Probe must reject further shell requests even if the SDK caches the previous result.
6. Request again, deny, test again; retry and allow. Stop Bridge; Probe must observe Binder death. Start Bridge and deliver again.
7. Force stop/uninstall/reinstall Probe; repeat with changed signing identity and fresh sessions. Test official manager installed, shared UID, owner/profile restrictions and Domain stop, reset, switching providers, update handover, expiry, crash, reboot and background app removal. Repeat baseline FPS / Frame Engine / CoreSync checks. Inspect only genuine banking app launch compatibility and honor all application security checks.

## Historical boundaries of the initial diagnostic phase
The initial phase had no arbitrary command execution, raw Binder forwarding, setprop, UserService, old API, persistent grants or automatic app-start delivery. The test client specifically calls the public AIDL remote-process API; other apps may depend on UserService and are not claimed compatible. Only explicitly approved fixed diagnostics exist; no new privileged public component is added to QTools. The separate debug client uses the ordinary protected Shizuku provider. Diagnostic output may be consumed after revoke if already returned; no new command can be requested.

Neither version is a complete Shizuku replacement. CI compilation and actual device testing are required; no claim of verified runtime interoperability yet.

## Android 17 attribution fix
The normal ContentResolver path used an inherited framework package identity (`android`, UID 1000) in a shell-UID worker (UID 2000), which Android correctly rejected. The diagnostic bridge now acquires only the intended client's external provider through ActivityManager's permission-checked shell API, validates the returned provider owner and permission, calls with the real `com.android.shell` attribution, and releases the external reference in a finally block. Android 11 uses its string-identity API; Android 12+ uses AttributionSource. Test delivery after starting Bridge and verify both successful client attachment and denial for mismatched provider/UID. No broader execution capability was added.

## Shell API v13 expansion
The current implementation supersedes the restricted diagnostic phase: explicitly approved applications may start bounded remote shell processes, forward Binder transactions, and read/write system properties within the OS shell user's permissions. QTools credentials are not passed into child environments. Consent applies to the verified installed package only while Bridge runs, and reconnects are attempted for previously attached, explicitly selected apps after their process appears. Reinstallation, signature/UID change, official Shizuku conflict and explicit revocation fail closed. Revocation stops directly tracked child processes, not necessarily independently detached children; it cannot undo completed changes or capabilities already returned. UserService and arbitrary app startup assistance remain unsupported. Do not treat this as universal Shizuku compatibility until APK and device audits pass.

GAMA v1.3 uses the legacy remote-process API. For testing, approve shell access, close GAMA's process if its startup screen remains stale, reconnect Binder from QTools **before launching GAMA**, then reopen it. Test renderer detection first; do not use aggressive app-restart mode for initial testing. The actual renderer write remains subject to OriginOS restrictions. The updated probe's echo test should return bridge-ok, and after revocation remote-process requests should fail.

Security boundary: authorized shell commands run at the same Android UID as the QTools Domain; the worker is a process separation, not an isolation sandbox against an authorized shell client. No app-detection evasion is implemented. Revocation stops tracked children and denies future broker calls, not already dispatched operations or detached descendants.

## Connection lifecycle follow-up
The control screen refreshes while foregrounded at 1.5-second intervals. Explicit selections queue bounded provider work outside the control channel; running selected apps retry with a one-second scan and bounded backoff. Revocation disables automatic reconnect, is keyed by the endpoint even across client death, and refreshes the client's SDK permission cache via its existing callback. A provider acquisition already in progress may finish after revocation but cannot grant access. Reopen apps that only check authorization at startup. Test connect, deny, revoke during reconnect, repeated app restarts, Bridge stop and restart, and concurrent selected apps. Timing on OriginOS is not guaranteed.
