# Independent Domain activation — Wireless ADB

Status: first integrated implementation on feature/wireless-adb; compilation, protocol interoperability and on-device verification pending. User confirmed the pre-existing Domain survives manual debugging shutdown on OriginOS. This does not establish automatic shutdown or pairing retention.

## Scope and constraints

- QTools Domain remains the existing authenticated, single shell-UID daemon. Keep FPS monitoring and the file/battery engines unchanged.
- Access screen order: QTools Domain, Wireless ADB, Shizuku (optional fallback).
- No permanent ADB connection, watchdog, background polling or extra persistent service.
- Wireless ADB pairing and starting Domain are separate explicit user actions.

## Guided pairing

1. Pair device opens a two-step setup dialog. Detect Developer Options and skip step 1 when already enabled. Only unlock step 2 after step 1 is confirmed.
2. Open the nearest supported Android settings screen for each step; recheck when settings change or the app resumes. Never claim a setting is enabled when detection is unavailable.
3. After wireless debugging is enabled, show pairing instructions through a temporary notification and discover the local pairing service. Ask the user to open Android's Pair device with pairing code dialog.
4. On discovery of the device's own pairing endpoint, update the notification with six-digit RemoteInput. Submit automatically on reply, without a second in-app pairing button. Validate the code and target; never log or persist pairing codes. Do not pair with arbitrary LAN endpoints.
5. Save authenticated ADB credentials in app-private, protected storage; show paired only after protocol success. Stop discovery, notification and temporary workers on success, cancellation, or bounded timeout. Provide retry/manual endpoint fallback where discovery is unavailable.

## Activation and recovery

- Start Domain uses saved authorization to connect temporarily and launch the existing daemon with shell UID 2000. Preserve the daemon's authenticated localhost protocol and existing key transport constraints.
- Verify daemon identity, capabilities and response before any settings cleanup. With explicit user consent, attempt to disable Developer Options and Wireless Debugging, disconnect and verify daemon health again. Never silently change developer settings or report independent operation if verification fails.
- ADB credentials and daemon credentials are separate. Pair again only when authorization is lost; reset operations must clearly distinguish the two.
- After daemon death or reboot, guide the user to re-enable Developer Options and Wireless Debugging, then reactivate with saved credentials if still valid. No watchdog.
- ADB Shell and legacy manual FPS timestamp diagnostics need their own compatibility decisions. The existing live FPS engine already works via Domain.

## Implementation gates

1. Device proof of concept: with the current Domain active and Shizuku stopped, manually turn off Wireless Debugging and Developer Options. Confirm Domain remains authenticated and a privileged tool still works after leaving and reopening QTools. Test pairing retention separately.
2. Select and review an ADB library/protocol implementation, licensing, Android compatibility, local endpoint validation and credential storage. Use bounded temporary sessions.
3. Implement guided settings UI, notification pairing and lifecycle tests; integrate activation only after protocol tests pass.
4. Test cleanup, reconnect, wrong/expired code, cancellation, permission denial, process death, reboot, rotation and explicit credential revocation on OriginOS. Measure idle CPU/RAM and battery impact against the current daemon baseline.
5. Preserve Shizuku fallback until feature parity and device tests are demonstrated.

Manufacturer-specific settings deep links and shell process survival are not guaranteed; use a safe fallback and truthful status.

## Transport implementation notes

LibADB Android 3.1.1 is fetched at pinned source commit c849886ebc6d48e7b46d967e78a6bb65c90c3b74 (Apache-2.0 option; upstream license files packaged). The generated source patch removes cached TLS identities, bounds local socket/stream waits, fixes the open acknowledgement race, and makes pairing cancellation close its socket. The app connects only to IPv4 loopback after local-interface discovery, or a connection port explicitly confirmed by the user in Android Settings. This library has not undergone an independent security audit. ADB credentials are stored encrypted with an Android Keystore AES-GCM wrapping key. ADB pairing and daemon keys are separate. No daemon key is put in a shell command, environment or persistent file accessible to shell; the fixed raw exec helper transfers it through stdin to the existing launcher. ADB Shell and legacy manual FPS timestamp capture remain Shizuku-only during this activation migration. Settings deep-link behavior, FGS notification direct reply, pairing retention and the effect of settings writes on OEM debugging UI must be checked on the device. Manual port fallback uses the connection port (distinct from the pairing port). Pairing reset removes only the app's local identity; revoke the host in Android Settings to remove its authorization there.

Security boundary: the upstream TLS implementation authenticates the host to adbd but does not pin the adbd server certificate. QTools requires TLS, restricts the target to loopback, prefers the system-reported port where readable, and verifies UID and Domain authentication. When the system port cannot be read, the app refuses to send the daemon key based on mDNS alone and requires the user to confirm the actual connection port from Settings. This reduces local endpoint spoofing risk but is not a cryptographic server-certificate pin. This is a development build; independent transport review and real-device validation are required before a production release.
