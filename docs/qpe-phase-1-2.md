# QPE phase 1–2 checkpoint — native ownership and Frame Engine

Source changes (device and Android build validation pending):
- One app-UID :engine process hosts the private same-UID state provider, Shizuku provider and Frame Engine service/boot receiver. The generated Application returns before React Native startup in this process. No new privileged daemon.
- Provider choice and Frame Engine preferences have a single process owner. Frame edits use compare-and-save to reject stale concurrent edits rather than overwrite a stop or newer edit.
- Existing FI/SR controller remains in the selected shell backend. The independent native foreground service continues its 4s heartbeat; the 20s lease, screen/owner/PID/thermal gates and restoration journal remain intact.
- Initial inspection incorrectly suspected a missing Frame Engine manifest declaration. Reinspection confirms it was already registered on the base; the new structural test checks actual insertion.
- Shizuku multiprocess binder distribution is enabled using its documented APIs; actual 13.1.5 behavior, provider handoff, app force-stop and device compatibility still need validation.
- This checkpoint does not yet isolate FPS, overlay or battery. A separate process can increase total RAM while the dashboard is open; measure combined PSS/SwapPSS.

Audit: checked source transformations for exact matches, retained existing shell authorization and bounded lease. No claim of build success or feature continuity until CI and device tests pass.
