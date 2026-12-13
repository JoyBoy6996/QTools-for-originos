# QPE phase 7 — resource and concurrency audit

- Separate bounded serial control lane from two bounded read workers to avoid reordering mutations or starving controls with dashboard reads. Workers time out when idle; queued UI commands are dropped when the bridge is invalidated. Only explicit activation requests carry the UI Binder.
- Send strings directly over IPC, not as JSON-escaped strings inside JSON. Preserve Boolean/null results. Large history replies remain bounded. No sampling intervals, accuracy definitions or FI/SR repair cadence are altered.
- The RAM tool's active-monitor safety check now queries the actual native process, so a main-UI process cannot mistakenly permit Quick Boost during an FPS session. BatteryEngine rejects accidental construction outside the native process.
- UI diagnostic rows distinguish UI, native engine and Domain PSS and CPU. Counters remain cumulative and exclude child processes.
- Retain separate CI concurrency per QPE commit so future audits are not cancelled by the next phase. Previous phase 4–6 CI failed on an old static signature assertion; updated to the new QpeResult contract without dropping the checkpoint assertion.

Remaining: real Android compile, permission/provider transitions, IPC large response behavior and resource benchmarks. No claim of reduced PSS, CPU or power yet. Shared telemetry and frame safety loops remain as in the baseline; no new watchdog or privilege changes.
