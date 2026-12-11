# Frame Engine — experimental foundation

Development branch: frame-res. Experimental tool implementation is wired on frame-res. Android CI and physical tests are still required; no actual enhancement is claimed. Existing FPS sampling is unchanged.

## Decisions
- Manually added user apps/games, per-app FG/SR and FPS presets; system apps excluded.
- SolCube mode 3 with FI and GPU settings is the default experimental request. Native mode 106 is initially restricted to the observed BGMI 72→144 request.
- Presets: 30→60, 30→90, 30→120, 45→90, 60→90, 60→120, 72→144. Only 45→90 and 60→120 are SolCube presets. None guarantees actual output.
- Optional adjustable thermal protection, enabled by default (45°C pause / 42°C resume). Missing temperature pauses when protection is enabled.
- SR follows the selected foreground profile, but its vendor keys are global.
- Resume after reboot once the selected privilege provider is authorized; recover outstanding owned settings before resuming.

## Source and observations
Reference: [SolCube SysSettings.java](https://github.com/HerrKaizer/SolCube/blob/8f575cf6bebcc83d1825979faa1c6840ad51c46d/app/src/main/java/dev/suite/shell/SysSettings.java), [FI](https://github.com/HerrKaizer/SolCube/blob/8f575cf6bebcc83d1825979faa1c6840ad51c46d/app/src/main/java/dev/suite/shell/FiUserService.java), [SR](https://github.com/HerrKaizer/SolCube/blob/8f575cf6bebcc83d1825979faa1c6840ad51c46d/app/src/main/java/dev/suite/shell/SrUserService.java). Independently implemented request encoding and transaction policy; no upstream source copied verbatim.

Device I2405, Android/OriginOS 17, firmware PD2453EF_EX_A_17.2.11.5.W30, SM8735: settings put and content update silently failed; content insert changed and restored animation scale. Alto's Adventure mode 3 60→120 FI/GPU readback matched 10/10 samples; BGMI mode 106 72→144 FI matched 30/30. Original values restored in both tests. Native BGMI FG+SR uses SR=1; SolCube SR uses SR=2, VSR=1 and is not yet manually tested. QTools reports app-layer FPS, not necessarily generated display frames. Actual interpolation and SR remain unverified; arbitrary non-game apps have not yet been tested.

## Foundation
FrameEngineSettings implements provider GET/INSERT with shell attribution and the verified content insert fallback; restoring an absent row uses content delete. Fixed key enum only. Reflection signatures and Binder access need device testing. Every mutation in FrameEngineTransaction is checked by readback, with a journal interface written before changes. Recovery preserves external modifications and keeps the journal when restoration fails. It is best-effort compare-before-write, not an atomic provider CAS. The shell controller now uses a durable owner-bound journal and a shared file lock in a mode-0700 shell-owned directory. Cleanup is attempted on app switches, lock, heat, stop, lease expiry and normal provider teardown. A killed shell process may leave a journal for the next authorized session. Do not delete that journal while a request may remain.

## Runtime and device acceptance

- Add apps manually; the picker excludes system apps, updated system apps, home launchers and QTools. The shell rechecks third-party enabled package status and exact process name/start time.
- One app foreground profile at a time. Screen lock/off pauses requests. The owner profile is required; ambiguous foreground/PID data fail closed.
- App foreground service uses a 20-second shell lease, normally renewed every four seconds. Selected provider only; shared lock prevents competing controllers. Boot receiver restores desired state and waits for authorization (does not auto-grant or auto-start a daemon). Android/OEM background restrictions may require opening QTools after reboot.
- Bounded retries after a reset, no override of an externally changed active value. No automatic modification of vendor allowlists, refresh rate or game render caps. SR follows the selected foreground app but the switches are global; no per-surface guarantee.
- Thermal protection is optional; the default 45°C pause and 42°C resume are not validated hardware safety limits. Adjustable pause 38–45°C, resume 30°C to below pause. Sensor failure pauses when protection is enabled.
- Status and historical request readbacks are not measured output FPS. Normal app foreground polling and Binder readbacks are approximately one second plus command duration; idle targets and CLI fallback use slower polling. No promised CPU/battery overhead.
- Android 12+ required. First build keeps the existing beta version and signing scheme. Upgrade/restart the selected daemon from the new APK before enabling Frame Engine. No production signing requested.

Device acceptance checklist: confirm UI, add apps, configure presets, start/stop with Shizuku, repeat with QTools Domain, confirm provider handoff and lock/lease, test foreground switching and unconfigured apps, actual 60→120 physical output, native BGMI mode 106, non-game apps, SR, combined features, experimental ratios, thermal threshold behavior, screen lock, disable, reboot recovery after authorization, interrupted service/force-stop and restoration of absent settings. Record observed values and visual evidence separately. Do not infer enhancement from readback alone.

## Integration review
The integrated build at 4b3b8c85be2ecf3b9b3818c5257f1b9cd46310ac passed TypeScript checks, Kotlin regressions, APK assembly and signature/content verification in [CI run 48739029950](https://github.com/JoyBoy6996/QTools-for-originos/actions/runs/48739029950). Subsequent review found the Tools card was registered but omitted from the displayed category list. The category fix adds a regression check for exact one-to-one card/category membership. The follow-up commit requires its own CI result; no hardware validation is implied.

## SolCube reset reconciliation (control panel feedback)
Device screenshot confirmed Binder writes of all four Alto FG/SR settings. The existing three-strike policy treated ordinary inactive resets as failures. Ported SolCube's periodic reconciliation algorithm (FI 500 ms target; GPU and SR 5 s target; CLI fallback slower). Successful inactive resets are reapplied without consuming the failure budget, while rejected writes remain bounded and foreign active requests are preserved. Retain existing target through explicitly observed System UI; keep foreground scoping for ordinary app switches, unlike SolCube's process-lifetime selection. No upstream Java files copied (repository has no identified license). Diagnostics expose repair count and last failure. Actual control-panel behavior and physical output still require device verification.

## UI redesign
User-facing title: Frame Interpolation & Super Resolution (FI & SR). Separate application, thermal, and diagnostics routes. Typed native partial edits apply against latest persisted config under the runtime lock. Enabled with no profiles is allowed; the controller restores owned settings when the selected profile disappears. Existing stored backend identifiers remain compatible; selecting BGMI 72→144 uses the observed native mode internally, other presets use the default. Device presets are labels, not proven hardware capability. Source attribution remains here. Thermal controls use accessible tap-to-adjust tracks with step buttons. Diagnostics are selectable and copyable. Physical and CI verification required.

## Stale GPU request recovery
Device report: gpu_memc_frame_rate remained com.noodlecake.altosadventure_0_4126_1_30_60_120 after PID 4126 disappeared and FI became 0:-1:0:0:0. On the next eligible FI activation, reclaim only recognized process-bound GPU requests with an inactive FI baseline and a kernel ESRCH result from signal zero; never treat permission denial, a live/recycled PID or unknown format as stale. Recheck before writing. The journal records the neutral GPU off baseline rather than resurrecting the stale request on Stop. Live conflicts remain protected. Working reference 72a6ed4; UI redesign preserved. This does not establish which component originally left the stale request.

## Custom FI presets
Per-profile custom selector (10–144 integer FPS, target > source) with explicit Apply, live multiplier, configured-request readout and persisted custom selection. Existing seven built-in buttons are unchanged; a custom value matching a built-in stays labeled Custom until a built-in is explicitly selected. Legacy profiles without `custom` remain built-in. Native parsing rejects fractional/coerced/overflow inputs, validates the same range for generated settings, journal readback and orphan detection, and keeps native 106 restricted to BGMI 72→144. Custom combinations are unverified firmware requests, not actual frame measurements. Restore settings before downgrading to builds that predate custom presets. The 30 field in GPU request remains the upstream constant, not inferred from source FPS. Regression coverage includes all 9,045 ordered integer pairs and the exact stale-request recovery flow with custom ratios.
