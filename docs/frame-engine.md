# Frame Engine — experimental foundation

Development branch: frame-res. This commit is the first native foundation, not an exposed tool or a release. No existing FPS sampling, privilege provider, or Android UI is changed.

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
FrameEngineSettings implements provider GET/INSERT with shell attribution and the verified content insert fallback; restoring an absent row uses content delete. Fixed key enum only. Reflection signatures and Binder access need device testing. Every mutation in FrameEngineTransaction is checked by readback, with a journal interface written before changes. Recovery preserves external modifications and keeps the journal when restoration fails. It is best-effort compare-before-write, not an atomic provider CAS. No persistent retry or service is active yet.

## Next implementation milestones
1. Durable journal adapter in trusted storage; validate records, owner/user and provider lease, recover before new operations.
2. Shared foreground controller with installed enabled non-system app validation, PID start-time checks, bounded retry, screen lock handling, battery fallback and independent FG/SR transitions. No competing providers; no forced writes over native active requests.
3. Typed Shizuku and authenticated daemon operations, persistent lifecycle, explicit stop, reboot and provider recovery, no generic settings endpoint.
4. React Native tool entry, manual picker, profiles, diagnostic readbacks, clear experimental labeling and live request versus measured FPS distinction.
5. Run Android CI, then device tests for direct Binder route, fallback, SR, ordinary apps, thermal pause, kill/reboot/provider switch, cleanup and physical panel output.

Do not install this commit expecting a visible Frame Engine screen.
