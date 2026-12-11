# Performance backend optimization

Fixed balanced configuration; no new UI profiles. Existing adaptive sampler, frame statistics definitions, graphics controls, permissions, database schema and final flush remain unchanged.

- SurfaceFlinger latency/list and activity resumed-state dumps attempt bounded in-process Binder transport under shell UID, with CLI fallback. The direct route is experimental until tested on actual OriginOS. One failed direct transport retires that route for the service instance; no retry storm. Counters are per service lifetime, not independent session counts.
- Recording collects due hardware groups together through an allowlisted daemon or Shizuku batch operation, falls back to the old path for unsupported providers and merges direct-only metrics when needed. Android public API values remain available. An older daemon cannot use batching until restarted/upgraded.
- Foreground polling is still necessary: 1250 ms is a conservative fallback within the existing 2.5s freshness gate. A task-stack listener is NOT implemented; hidden API registration/permissions need device verification.
- Overlay/checkpoint update at 1s. CPU/GPU 1s, battery 2s, memory/storage/network 5s, display 2s. Thermal collection cache is unchanged. Sampling coverage and energy/network/disk counter gap bounds reflect the new cadence. Shizuku FPS and hardware service versions are bumped so stale code is not reused.
- Existing transactional incremental FPS pages and 5s durability interval retained. Repeated histogram snapshots are cached if no new frames arrive; the app checkpoint parses each full response once and reuses read-only data. Initial hardware discovery is staggered. Full telemetry summary is still serialized at checkpoints; separate asynchronous persistence and incremental telemetry schema are deferred to avoid introducing stop/recovery races without integration tests.
- Existing CPU time, collector timings and frame coverage counters are augmented by Binder/CLI read counts and previous history write duration. No graphics settings are changed.

## Validation gates
1. Verify direct-vs-CLI latency timestamps, source selection, fallback and timeout on both providers; no unsupported/denied output should masquerade as valid data.
2. Verify report metrics, missing-value provenance, battery integration and network totals; compare hardware batch against legacy snapshots.
3. Verify automatic/manual/system-wide foreground switches, lock, overlays, stale focus and recovery.
4. Verify overlay and timed/manual recording; ensure no sampling coverage regressions at 60/90/120/144 FPS.
5. Verify stop, disconnect, daemon restart, failed SQLite writes, old history and detail page acknowledgement ordering.
6. Verify counters and compare independent measurements for current vs optimized overlay and recording; track CPU including child processes, RSS/PSS, sample coverage, 1% low, power and thermal status.
7. Run repository unit tests and release build, then repeated 15-minute BGMI trials with matched settings and temperatures. Never claim device-level success from static review or CI alone.
