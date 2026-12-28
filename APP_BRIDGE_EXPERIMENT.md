# App Bridge experiment

This branch contains a **discovery-only** experiment. It is not a Shizuku server or a replacement for the official manager. Existing Shizuku client and authenticated Domain operations are unchanged. It adds no public Binder, content provider, new Android permission, third-party execution or authorization.

From Access Domain → App Bridge, run an explicit local inspection. Candidates are classified by declared API permission, matching client authority, provider protection, enabled state, owner profile and unique UID. Results are not persisted or uploaded. Candidate does not imply a tested working client.

## Device validation checklist
- Compare normal Domain and Shizuku-client operation on the baseline and this branch.
- Verify the probe while Domain is offline, active, recovering and pending an update.
- Check standard client, missing/disabled provider, missing API declaration, shared UID and app uninstall/reinstall. Re-run inspection after changes; snapshots are never authorization.
- Repeat with official Shizuku installed, inactive and active. The inspection never delivers a binder.
- Verify UI navigation, repeated taps, large lists and invalid/missing native module responses.
- Compare FPS, CoreSync, Frame Engine, existing shell and file manager with baseline.
- Check banking-app launch normally; respect app restrictions and use no financial credentials or transactions in compatibility experiments.

## Not implemented / release blockers
External Binder delivery, actual Shizuku protocol server, client identity binding to signing history, explicit per-app consent, revocation, remote process lifecycle, UserService, conflict exclusion and end-to-end Android instrumentation. A future implementation must validate each server-side caller and fail closed, keep Domain credentials private, stop managed external sessions on revocation and provider shutdown, and test on a real device before enabling privileged access. Never impersonate the official manager or bypass banking-app checks.

The current branch intentionally exposes no new privileged API. CI must complete Android compilation before installing its test APK. No guarantee of banking compatibility.
