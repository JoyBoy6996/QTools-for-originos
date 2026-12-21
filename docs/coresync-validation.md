# CoreSync validation and recovery

CoreSync is a separate tool; BOOST+ / System Tweaks are unchanged. It supports
only the tested iQOO Neo 10 I2405 fingerprint and verified service/resource map.
Other devices and firmware are blocked until their mapping is independently
validated. An unsupported or inaccessible service identity also blocks activation.

## Session design

- 10–90 minutes in five-minute increments, default 30. Exactly one session.
- Low and Medium scale the tested per-resource floor relative to its tested cap,
  never increasing beyond the validated reference target. High uses the current
  permitted cap. A readable frequency table is used to select a supported step;
  otherwise the validated vendor interface may round. These are floor requests,
  not guaranteed physical clock speeds.
- The app never sends a raw handle, resource opcode, path or frequency to the
  provider. The provider derives values and persists a pending record before the
  finite native acquisition. CPU requests use integer MHz; bus requests use kHz.
- The provider journal is owner-shell-only under /data/local/tmp, shared by
  Domain and Shizuku, locked across processes and persisted with AtomicFile.
  After reinstall, a different app UID causes the old journal (history, handles,
  and compatibility) to be atomically replaced with a fresh empty journal.
  The currently installed app UID must match the requesting provider. A pending
  session or probe from the current boot requires a reboot before reset; no old
  handles are released. Run the compatibility check again after reset.
  A UI-side private marker also prevents provider switching until CoreSync status
  confirms idle. Profile/duration are immutable for the session.
- A stop requires the original provider, session ID, boot identity, fingerprint,
  service PID/start identity, valid stored handle and a 10-second margin before
  earliest possible expiry. No retry of ambiguous acquire/release responses.
- A predicted deadline is not proof of native expiry. We wait the full duration
  on the more conservative uptime clock plus 30 seconds, and check that
  observable raised floors have dropped below both requests and current caps.
  This is corroboration only; there is no verified handle-query API. Ambiguous
  results remain blocked until further status checks or a device reboot.
- CoreSync has no app-level thermal status gate for compatibility testing or
  activation and does not stop sessions automatically based on temperature.
  Native thermal protections and current frequency caps remain untouched.
  The provider worker reconciles session identity and native expiry only;
  it does not renew or reacquire locks. Stop manually if the phone becomes hot.
- History records recent 100 finished sessions plus the current session, with
  local device time, profile, selected duration, elapsed time, returned handle
  and outcome. Cached history is read-only offline. Reboot ends the previous
  session and marks elapsed time unknown. Historical handles are never released.

## Validation checklist on the device

The supplied shell logs demonstrate zero-duration acquisition/release of Low,
Medium and High, and a native ten-second High expiration. Long native duration
semantics, service identity reads and real-device behavior of the app are not yet
verified. Do not equate a compiled APK, positive returned handle or timer with
a proven FPS gain or proven long-duration expiration.

1. Read-only check service discovery, PID/start identity and four related_cpus
   groups (0 1, 2 3 4, 5 6, 7). If unsupported, collect the displayed reason;
   do not bypass the device gate.
2. Start with Low, shortest duration. Check history, requested floor readback,
   early stop, release and subsequent restoration. Use cooling, and stop if
   the phone gets unusually hot.
3. Verify native expiry on progressively longer supported timed sessions under
   supervised conditions. Check the readback after expected expiry before
   claiming the full slider range works. High pins the permitted floors and
   has only been tested briefly; validate long-duration thermal behavior before
   using it for sustained gameplay.
4. Verify provider disconnection, app close/reopen, update, reboot, lost or
   uncertain handle, stale stop gesture, duplicate start, expiry/stop race,
   clearing history while active, wall-clock change, screen-off and sleep.
   Do not intentionally kill the privileged process while a long High session
   is running. Use short Low sessions for lifecycle testing.
5. Confirm source/CI tests, then compare representative game recordings,
   battery drain and temperatures to a baseline; no performance promise.

If the service identity or expiry is uncertain, keep the interlock and reboot
rather than issuing a guessed/stale handle.
