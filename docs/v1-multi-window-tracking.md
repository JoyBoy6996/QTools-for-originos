# V1 multi-window tracking fix: audit and device validation

Target: feature/qtools-persistent-engine only. Original head: cf121cc956d20ff0e0e005865f99efc95272bbd2.

## Changes and phase audits

1. Window evidence: parse task IDs, windowing modes, visibility, and top activity history; retain the same relevant lines on bounded CLI fallback. Preserve the legacy resumed-activity parser API. Known floating focus without a unique visible fullscreen primary fails closed.
2. Stable target: use primary package for the gate epoch, retain raw focused package separately for diagnostics, validate target again after each frame read, and keep the existing frame calculation and sampling cadence. Explicit keyguard evidence pauses measurement. Both Shizuku and daemon use QToolsService.
3. Network scope: keep existing device-wide TrafficStats counters and adjacent-delta math. Persist networkScope=device and appNetworkStatus=unavailable, label charts and exports. No verified live UID-specific counter source exists in this implementation. Do not substitute history buckets or totals for per-app traffic.
4. Consumers: use measured package for live graph and recording attribution; preserve overlay target/freshness checks and reject stale/paused/terminal app event observations. Old reports keep their original event label.
5. Regression coverage: MultiWindowPolicyTest includes floating/PiP, multi-resume, ambiguous and clipped evidence, genuine fullscreen transitions, automatic game mode, keyguard and stale evidence; existing recording tests check explicit network and event scope. Full Android CI remains required.

## Device acceptance checklist (not yet performed)

- Capture owner-profile activity dumps with a fullscreen game, with a floating WhatsApp window focused, and after expanding WhatsApp fullscreen. Use read-only ADB:
  `adb shell dumpsys activity activities`
  Redact personal information and sensitive intent contents before sharing dumps.
- Verify task mode and visibility markers on the actual OriginOS firmware, including any vendor-only mini-window modes. Unrecognized formats retain legacy focus detection; do not claim support before checking the dump.
- Compare Diagnostics Target, Primary window, Focused window, App switches, Layer/reset gaps and FPS before/during/after mini-window interaction. A floating focus change must not reset the target, add a false app-switch event, or introduce other-app frame intervals.
- Verify both Shizuku and daemon routes; fullscreen switches, backgrounding, explicit screen lock, notification shade, split-screen, recreated game surfaces and provider failure. Split-screen currently follows focused app rather than inventing a primary.
- Compare recorded FPS and report attribution against the actual rendering layer; confirm device network totals can still include other apps.
- Investigate a rootless, permission-compliant, timestamped per-UID counter source on-device before adding app-specific bandwidth. Test VPN, shared UID, mobile/Wi-Fi and reset handling. Android public TrafficStats UID reads are restricted to the calling UID on Android N+; NetworkStatsManager exposes usage history, not a verified real-time counter.
- Compare CPU time, PSS, read cost and frame coverage to the original head. No added probe cadence, but parsing more task records has not been benchmarked on device.
- Require successful Kotlin/TypeScript tests, Android release build and device acceptance before declaring production-ready.

## Audit limitations

Diffs and source invariants were reviewed phase by phase. A local Kotlin harness compiled the exact pre-final-hardening foreground parser/gate blob and passed 13 synthetic assertions. This does not prove full Android compilation, runtime behavior on OriginOS or per-app network availability.

## OriginOS follow-up (2026-12-16)

The supplied iQOO device dump confirms visible BGMI in fullscreen and visible WhatsApp in `vivofreeform` at the same time. Both have per-task `topResumedActivity` records; `topDisplayFocusedRootTask` and the display-level `ResumedActivity` identify WhatsApp. Mode/visibility fields are outside the first Task brace and activity history uses multiple spaces after Hist.

The parser now reads the full anchored task line, supports variable history whitespace and Vivo's explicit floating mode, resolves the focused root against resumed records (including child tasks), and retains the focused-root line on CLI fallback. It only selects a unique explicitly visible fullscreen package on the same display when display information is available. Conflicting, clipped and ambiguous evidence remains unavailable. A reduced device-derived fixture tests both raw and filtered input, stable primary epochs, fullscreen changes, incomplete visibility, multiple fullscreen candidates and screen lock; the existing system-monitor test now consumes parser output instead of a fabricated floating observation.

This is device-derived evidence and a parser-level fix, not post-install device acceptance. No sampling cadence, FPS math, recording logic or privilege transport changes. Full Android build and an on-device test of opening, interacting with and expanding the floating window are still required.
