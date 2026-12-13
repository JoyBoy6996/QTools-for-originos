# QPE phase 0 — source audit and release gates

Base: b83624ff9cd8c97668be86a2ce07d5118c3b6837. Status: preliminary source audit; device baseline and CI not yet established. No feature migration is included in this checkpoint.

## Confirmed lifecycle dependencies

| Area | Existing implementation | Migration gate |
| --- | --- | --- |
| Daemon | QToolsDaemonMain: authenticated encrypted loopback listener; 24-hour expiry; 15-second FPS monitor lease | Separate active-session ownership from connection lifetime without weakening explicit stop, authorization or expiry safeguards. |
| FI/SR | FrameEngineController already runs in the selected shell provider, with 20-second lease; FrameEngineMonitorService renews every four seconds and supplies interactive/lock state | Do not simply remove lease: move trustworthy screen/owner checks and stop/revocation handling to an independent owner. Preserve journal, provider lock, PID identity, thermal and conflict checks. |
| FPS and recording | Daemon QToolsService already collects FPS; QToolsModule owns telemetry aggregation, checkpoint/detail acknowledgements and history writes | Keep one writer; persist before acknowledging detail pages; preserve recording schema and terminal flush; distinguish reconnect from starting a new recording. |
| Overlay | FpsOverlayService uses process-local OverlayRuntime callbacks and checkpoint snapshots; sticky recovery only reconnects matching live daemon session | Replace process-local callbacks with authenticated IPC and authoritative state before manifest process isolation. Preserve controls, rendering, stop and settings. |
| Battery | BatteryMonitorService and BatteryEngine use an app-local singleton, public Android APIs, event receivers and BatteryStore | Keep event-driven sampling and single writer in a lean app process unless daemon access and accuracy are proven; don't replace public APIs with blind sysfs polling. |
| Provider compatibility | Existing Shizuku and daemon paths plus selected-provider checks | Preserve both providers and explicit handoff. No silent fallback or automatic privilege elevation. |

## Device evidence (user-supplied, December 13, 2026)

13 of 16 app exits reported LOW_MEMORY; nine recorded importance 125 and four importance 400. Main process PID 19363 OOM adj 704, RSS 138992 KiB, frozen in one snapshot; no service running in that snapshot. Daemon PID 31480 OOM adj -1000, RSS 25096 KiB; Shizuku PID 22981 OOM adj -1000. The latest snapshot does not prove survival through a new kill. No PSS or matched gaming CPU baseline yet.

## Gates

1. Run the unmodified functional regression suite and release build on this branch; record commit-specific CI outcomes.
2. Record paired device diagnostics before and after main UI loss with identical enabled features; verify daemon identity and uninterrupted sample timestamps. Do not use force-stop as a substitute for unexpected process death.
3. Design bounded active-session ownership and secure cross-process state, including explicit stop, permission loss, provider handoff, screen lock, user switch, stale/recycled PID, thermal pause, daemon expiry and restoration. Retain current safety behavior until replacement passes.
4. Migrate features incrementally, one authority/writer per feature, with migration-specific tests. Do not add another privileged daemon or change OOM/LMKD/ZRAM.
5. Isolate overlay and battery application APIs only after IPC and storage ownership are established. No React Native/Hermes initialization in the lean process. Validate foreground service declarations and restart restrictions.
6. Compare combined PSS/SwapPSS and RSS, CPU including children, game frame times, battery drain, sample coverage and actual FI/SR output. Suggested budgets: daemon RSS <=40 MiB, overlay <=50 MiB, combined <=90 MiB after UI reclamation; not verified results. No measurable gaming regression. Overlay survival is not guaranteed by Android.
7. Preserve explicit user stops and force-stop semantics; no unconditional resurrection or watchdog loop.

The companion scripts/qpe-snapshot.sh is a read-only collection helper. Run it from adb shell or a Shizuku shell before and after the event, without reopening QTools in between. Permission failures should be recorded, not worked around by changing device security. Snapshot outputs can contain local package details; review before sharing.
