# QTools Persistent Engine (QPE) — implementation and validation report

Branch: feature/qtools-persistent-engine. Base: b83624ff9cd8c97668be86a2ce07d5118c3b6837. Development source implementation, not a release certification.

## Phase checkpoints
- 0 — 4de2965: lifecycle audit, diagnostics and CI enablement.
- 1–2 — 153b192: shared native engine process, private same-UID state and FI/SR foreground-service isolation.
- 3 — 58b023f: battery engine/service isolation with original data model, public APIs, usage accounting and history/export flows.
- 4–6 — 4c67deb: isolated FPS/overlay/recording runtime, typed native bridge, reconnect behavior and cross-process mutation gate.
- 7 — 19d7baf: bounded IPC workers, direct result transport, cross-process RAM safety check, resource diagnostics, updated static regression and independent QPE CI concurrency.
- 8 — this checkpoint: expanded source regression and repeatable device validation procedure.

## Design decision
Use the existing shell daemon and one app-UID :engine process rather than moving app-permission-specific UI, database and battery operations into shell UID. The main React Native process is disposable. The engine contains the native overlay, battery engine, FPS checkpoint/history writer and Frame Engine heartbeat service. The shell backend retains collection/graphics control and both existing safety leases (15s FPS, 20s FI/SR). No new privileged daemon, OOM adjustment, LMKD/ZRAM modification or restart watchdog.

An app-UID foreground process remains killable. This design targets main UI death, not immunity of the native engine itself. If the engine dies, existing lease expiry, sticky service recovery where allowed and durable history/journal mechanisms remain; continuous overlay or recording through engine death is not guaranteed. Android explicit stop/force-stop semantics must be respected.

## Audit and CI evidence
A source-level audit was performed after the functional checkpoints. Eleven direct checks on the phase-7 tree passed: three native service assignments, RN startup guard, private provider/UID boundary, dispatch coverage, battery singleton ownership, history writer/ack ordering, bounded RPC, typed result, no React Promise dependency in the runtime, invalidated UI proof and monitor-active safety guard. These are structural checks, not runtime or build proof.

GitHub Actions run 49069817833 failed because a legacy structural test asserted the old Promise signature. Phase 7 updated the assertion to QpeResult, preserving the tested checkpoint behavior. Run 49070042852 subsequently passed graph/UI tests and bootstrap syntax at the time of this report; Android build and tests were still running. The initial runs were cancelled by the original branch concurrency policy, not successful builds. Phase 7 changes the policy to separate QPE commits. Check the current commit-specific Actions result before installing or merging.

## Device acceptance procedure (not performed here)
Use an independent Shizuku shell, not QTools' own terminal. Install only a successfully built test APK; upgrade/restart the authorized shell daemon using that APK if required by its existing identity checks. Save the first snapshot before starting stress testing.

1. Enable FI/SR for a configured game, battery monitoring, FPS/hardware recording and overlay. Verify notification controls, active state and visible overlay. Record process identities, battery session and FPS recording IDs.
2. Start a heavy game. Capture baseline snapshot with the main dashboard process present, then capture again after a confirmed LOW_MEMORY exit of com.qtools.originos. Do not reopen QTools between snapshots. A real low-memory exit must be distinguished from a cached/frozen state. Force-stop is a separate test, not a substitute.
3. Pass only if the original :engine and shell daemon process identities survive, overlay remains visible, FI/SR request and physical output remain as configured, and battery/FPS/hardware sample sequences show no UI-death-attributable gap. A daemon PID alone is not evidence that recording or interpolation continued.
4. Reopen QTools; verify the same session IDs/state, no duplicate loops, no duplicate history entries, controls stop the original sessions, and original vendor settings are restored. Check overlay position, gestures, recording controls, exports, imports, history, app library and game mode.
5. Separately exercise Shizuku-only and Domain paths, provider switch, app process freeze, UI recents swipe, screen lock/off, heat pause/resume, explicit stop, force-stop, permission revocation, engine death and daemon death/restart. No unauthorized restart; record any unavoidable interruption.
6. Compare baseline and candidate in at least three matched 60-minute gaming runs plus a 3-hour soak and overnight battery monitoring. Measure combined UI + engine + daemon PSS/SwapPSS/RSS, Shizuku overhead separately, CPU time including child processes, power, temperature, FPS and 1% low; track sample coverage and ANRs. The app's resource screen exposes individual PSS/cumulative CPU, not system-wide CPU utilization. Use device-side snapshots and a consistent game/graphics/brightness/temperature setup.
7. Proposed targets from the plan: shell daemon RSS <=40 MiB, native engine RSS budget <=50 MiB, combined <=90 MiB after UI reclamation, idle CPU <=0.5% of one core, active CPU/power no measurable increase, mean FPS regression <=1%, 1% low <=2%. These are acceptance targets, not observed measurements. A single combined engine may need a revised budget after measurement.

## Release gate
Do not merge until the exact candidate CI run passes, the APK is verified and the device matrix passes. No claim of zero errors or all feature continuity without those results. If a regression is found, revert the affected checkpoint on the feature branch, retain explicit stop and journal recovery, and retest. No main-branch merge or production signing was performed.
