# Independent Domain activation — Wireless ADB

Status: integrated Wireless ADB on feature/wireless-adb; revised two-step navigation and automatic-only port discovery. Android build and protocol/device verification of the revised implementation are pending. User confirmed the pre-existing Domain survives manual debugging shutdown on OriginOS. This does not establish automatic shutdown or pairing retention.

## Scope and constraints

- QTools Domain remains the existing authenticated, single shell-UID daemon. Keep FPS monitoring and the file/battery engines unchanged.
- Access screen: Domain status and Start/Stop, Recovery and Reset; active Domain exposes explicit debugging controls. Wireless ADB opens the guided two-step popup directly; its pairing-management actions are available within that popup. Shizuku remains a compact action menu; command activation appears only while Domain is inactive.
- No permanent ADB connection, watchdog, background polling or extra persistent service.
- Wireless ADB pairing and starting Domain are separate explicit user actions.

## Guided pairing

1. Wireless ADB, or Start Domain when new setup is required, opens a two-step setup dialog with names, state icons and necessary actions only. Automatic navigation waits for the dialog to show. Skip step 1 when already enabled; step 2 becomes available only when Developer Options are confirmed enabled.
2. Open the real exported system Developer Options activity if available; if unavailable or mapped to the known disabled placeholder, open Device Info and show a Toast to tap Build Number seven times. If an OEM uses the same activity for locked and disabled states, the Device Info button is a fallback. For Wireless Debugging on Vivo/iQOO, first try the user-verified VivoSubSettings activity with the fixed AdbWirelessDebuggingFragment extra, subject to normal app-UID export and permission checks. Next resolve a genuine exported wireless settings activity, including explicit OEM activities without public filters. Reject the generic quick-tile and Developer Options routes as direct pages. If no such exported activity exists, fall back to Developer Options with the wireless entry highlighted and explicitly state that the direct page is unavailable. Show Toast guidance. Recheck on foreground return; no background activity launches.
3. After wireless debugging is enabled, show pairing instructions through a temporary notification and discover the local pairing service. Ask the user to open Android's Pair device with pairing code dialog.
4. On discovery of the device's own pairing endpoint, update the notification with six-digit RemoteInput. Submit automatically on reply, without a second in-app pairing button. Validate the code and target; never log or persist pairing codes. Do not pair with arbitrary LAN endpoints.
5. Save authenticated ADB credentials in app-private, protected storage; show paired only after protocol success. Stop discovery, notification and temporary workers on success, cancellation, or bounded timeout. On success, keep the completed setup popup visible with Start Domain and Manage pairing; existing paired credentials skip the pairing session. Opening the popup while Domain is already active does not turn on debugging automatically. Retry discovery up to three times, then show retry guidance. No manual endpoint entry.

## Activation and recovery

- Start Domain uses saved authorization to connect temporarily and launch the existing daemon with shell UID 2000. Preserve the daemon's authenticated localhost protocol and existing key transport constraints.
- Verify Domain identity and disconnect the temporary ADB transport without changing debugging settings. Once Domain is active, the user can explicitly turn off Developer Options, Wireless Debugging or both. The authenticated Domain accepts a fixed disable-only operation (wireless first for both); it never accepts arbitrary settings names, values or shell commands. Execute the user-tested settings put/get commands in a clean Android shell, unsetting the inherited launcher classpath and activation environment in the child only. Read before and after each attempted write, retain CLI errors even on zero exit, and report shell readback if control flags still disagree. The app reads back both Android settings and authenticates Domain again. No automatic cleanup during activation, no automatic write retry, no success message if Domain authentication or the requested setting state is unconfirmed.
- ADB credentials and daemon credentials are separate. Pair again only when authorization is lost; reset operations must clearly distinguish the two.
- After daemon death or reboot, guide the user to re-enable Developer Options and Wireless Debugging, then reactivate with saved credentials if still valid. No watchdog.
- ADB Shell and legacy manual FPS timestamp diagnostics need their own compatibility decisions. The existing live FPS engine already works via Domain.

## Implementation gates

1. Device proof of concept: with the current Domain active and Shizuku stopped, manually turn off Wireless Debugging and Developer Options. Confirm Domain remains authenticated and a privileged tool still works after leaving and reopening QTools. Test pairing retention separately.
2. Select and review an ADB library/protocol implementation, licensing, Android compatibility, local endpoint validation and credential storage. Use bounded temporary sessions.
3. Implement guided settings UI, notification pairing and lifecycle tests; integrate activation only after protocol tests pass.
4. Test explicit debugging shutdown, reconnect, wrong/expired code, cancellation, permission denial, process death, reboot, rotation and explicit credential revocation on OriginOS. Measure idle CPU/RAM and battery impact against the current daemon baseline.
5. Preserve Shizuku fallback until feature parity and device tests are demonstrated.

Manufacturer-specific settings deep links and shell process survival are not guaranteed; use a safe fallback and truthful status.

## Transport implementation notes

LibADB Android 3.1.1 is fetched at pinned source commit c849886ebc6d48e7b46d967e78a6bb65c90c3b74 (Apache-2.0 option; upstream license files packaged). The generated source patch removes cached TLS identities, bounds local socket/stream waits, fixes the open acknowledgement race, and makes pairing cancellation close its socket. The app pairs only on IPv4 loopback using local-interface discovery and the six-digit code. Activation prefers the Android-published service.adb.tls.port. If the property is hidden from ordinary app UIDs, the local _adb-tls-connect mDNS advertisement supplies a candidate port. Two bounded connection attempts validate TLS, shell UID and the current system port when readable. If the port is not readable, the fixed APK launcher must complete a fresh, 20-second, one-use challenge via the existing shell-UID-only native engine ContentProvider before any Domain credential or privileged operation is sent. No privileged operation is automatically retried. This library has not undergone an independent security audit. ADB credentials are stored encrypted with an Android Keystore AES-GCM wrapping key. ADB pairing and daemon keys are separate. No daemon key is put in a shell command, environment or persistent file accessible to shell; the fixed raw exec helper transfers it through stdin to the existing launcher. ADB Shell and legacy manual FPS timestamp capture remain Shizuku-only during this activation migration. Settings deep-link behavior, FGS notification direct reply, pairing retention and the effect of settings writes on OEM debugging UI must be checked on the device. Neither pairing nor activation exposes a manual port field. Pairing reply only accepts the six-digit code. Pairing reset removes only the app's local identity; revoke the host in Android Settings to remove its authorization there.

Security boundary: the upstream TLS implementation authenticates the host to adbd but does not pin the adbd server certificate. QTools requires TLS, restricts the target to loopback, prefers the system-reported port where readable, and verifies UID and Domain authentication. When the system port cannot be read, the app requires a fresh Binder witness in addition to mDNS and TLS. The provider checks the actual Binder caller UID 2000 and returns an independently random one-use receipt only after receiving the active challenge. The transport checks that receipt before proceeding; fake, expired and replayed replies are rejected. The witness does not grant access, contain the Domain key, or initiate activation. A local app without authorized shell access cannot answer the challenge. Automatic discovery and the Binder round trip still require real-device validation. This reduces local endpoint spoofing risk but is not a cryptographic server-certificate pin. This is a development build; independent transport review and real-device validation are required before a production release.

## Regression checks

Pair once, return to QTools, and tap Start Domain without entering a connection port. Confirm the connection succeeds when the system port is inaccessible but the local service is discovered. Confirm TLS/UID/challenge failures never launch or recover Domain. Verify the direct Settings shortcut on each OEM; where unavailable, report the fallback accurately. Existing command activation and APK update continuity must remain functional.

## Access redesign verification

- Recovery and Reset remain under Domain even when inactive, with availability based on connection and access state.
- Command activation is hidden when Domain is active; pairing and alternate-provider actions are grouped into compact menus.
- Test individual debugging controls and both together; verify settings readback, Domain and a privileged tool. Re-enable debugging manually if the OEM terminates the shell process.
- Verify the VivoSubSettings route launched by the normal app UID; if denied or unavailable, use the openly identified Developer Options fallback.

## Manual shutdown fallback

If Domain remains active but automatic shutdown is not confirmed, open the guided shutdown popup for the original user-selected target. For both settings, unlock the Developer Options step only after fresh status confirms Wireless Debugging is off. Open system Settings only from an explicit button and give shutdown-specific guidance. Recheck app settings and authenticated Domain on foreground return; invalidate stale verification on background transition. Stop further steps if Domain cannot authenticate. No automatic write retries, Shizuku dependency, or automatic activation on return.
