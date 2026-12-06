# QStats for OriginOS

Rootless Android game frame monitoring using Shizuku and SurfaceFlinger. Target: iQOO Neo 10 / OriginOS 7.

Phase 1: React Native diagnostic UI, Kotlin Shizuku integration, cloud debug APK builds. Raw presentation timestamps are the planned primary FPS source. GPU utilization is unavailable where permission is denied.

Device validation is required before claiming compatibility.

## Phase 2 — native live sampler

Development and builds use the main branch. Choose a package manually, start live monitoring, switch to the game within eight seconds, then return to stop and inspect the session. The Shizuku UserService samples SurfaceFlinger every 200 ms plus command processing time; the JS UI polls snapshots only while active. Phase 1 diagnostics remain available. Build standalone ARM64 APKs through Actions; TypeScript and Kotlin JVM tests gate artifact upload.

Metrics: current FPS is new valid presentation intervals divided by their elapsed presentation time. Zero means no new frames in a valid buffer, not necessarily an active-game freeze. Average uses observed complete intervals; min/max are sample FPS including zero. The 1% low is 1000 divided by the mean of the slowest 1% of up to 6000 recent frame times in ms (minimum 100 samples). The graph shows the last 120 intervals. Layer changes and missing buffer overlap break continuity; rollover recovery counts only valid intervals wholly within the new buffer, never interpolates the missing gap. Diagnostics separate overlap loss from layer/reset gaps and show maximum observed buffer size and latency-read duration. Manual mode does not perform foreground tracking; do not treat background idle samples as gameplay-only statistics. Persistent history is planned; see Phase 4 for the foreground service and overlay.

Verification: pure Kotlin engine and scheduler can be tested with simulated frame buffers; Android compilation, Shizuku transport, device background survival, long sessions and measured overhead require separate validation. Higher refresh support in unit tests is not device verification.

## Phase 3 — automatic foreground game tracking

Automatic mode is the default. QStats queries launchable apps and includes those Android identifies as games (CATEGORY_GAME or the legacy FLAG_IS_GAME). If a game is missing, search the installed app list and add it explicitly before starting monitoring. No broad package visibility, accessibility or usage-stats permission is requested. Manual package-based monitoring and the original capture diagnostic remain available.

Start automatic monitoring once, then open an included game. The privileged service polls resumed activities independently (750 ms delay plus command time), expires stale foreground observations and checks the observation again before accepting samples. Leaving an included game pauses frame collection while retaining its statistics. Returning to that game resumes with a fresh timestamp baseline. Switching to a different included game resets the displayed statistics and increments the game-switch count. The last measured rendering layer is retained for diagnostics. Historical per-game sessions are not yet persisted.

Surface selection uses exact package boundaries, prioritizes SurfaceView BLAST layers, filters wrapper metadata and animation leashes, and falls back to VRI layers. Detection is best-effort: vendor dump formats and slow foreground probes can cause delayed or unknown focus, polling cannot observe every short transition, and foreground activity does not prove active gameplay or screen visibility. Existing 63-frame buffer rollover and performance overhead limitations remain.

Validation on iQOO Neo 10: confirm game discovery or add missing games, start automatic mode, open Alto's Adventure, return home and verify pause, reopen Alto and verify accumulation resumes, then open Subway Surfers and verify target and statistics switch independently. Return to QStats and stop; disconnect Shizuku during another session to check the last checkpoint. Compare frame counts and observed time; verify manual fallback. Automated JVM tests cover parsing, stale observations, pause/resume, game switches, exact layer names and checkpoint states. Actual OriginOS foreground detection and APK installation must be verified separately.

## Phase 4 — native floating FPS overlay

Grant display-over-other-apps permission, choose compact/detailed and optional frame-time graph, then tap Enable overlay & start monitoring from the visible QStats dashboard. This arms automatic monitoring in one action; a running session is reused instead of duplicated. Android 13+ notification permission is requested for accessible stop/show/hide/unlock controls. Leaving the game clears the widget values while retaining the dashboard statistics. The user-started foreground service uses the specialUse type on Android 14+. It displays the latest checkpoint from the existing Shizuku sampler rather than creating another measurement pipeline.

Touch-through is the default. A single non-focusable overlay window uses Android's maximum obscuring opacity when locked. Unlock drag in QStats or via the notification, move the widget, then lock it again. Portrait and landscape positions are stored separately as normalized coordinates. Size, opacity, accent, detail and graph settings persist locally. The enabled overlay remains visible with empty placeholders while waiting for a game, outside the target game, during warmup or when observations are stale. It displays live metrics only for a matching foreground game with a fresh sample. The widget hides on screen lock/off, permission loss, disconnection or session stop. Hide overlay hides only the widget without stopping monitoring. Manual diagnostic mode retains its sampling behavior but uses foreground identity for overlay visibility. No accessibility service, screen capture, root or network access is needed for monitoring.

The overlay service shares app-process session ownership with the native module. Removing the QStats task or destroying its native module ends monitoring; it is not a boot service and does not automatically restart. Notification permission denial may hide notification controls, but dashboard controls remain. A game or OEM can suppress overlays; permission revocation or window creation failure should hide the widget without ending measurement. Touch-through is subject to Android and game input policy; no claim of universal compatibility.

On-device acceptance: grant permissions, tap Enable overlay, verify empty placeholders in QStats and on the launcher, run a game in automatic mode, confirm live values and compact/detailed/graph modes; drag unlocked, lock and verify taps/swipes through the widget; change size/opacity/color, rotate, return home, switch games, stop from notification, and disconnect Shizuku in a separate session. Check that no overlay remains and the last dashboard snapshot is retained. Repeat with the overlay disabled, with permission denied/revoked and with screen locked. Compare performance against Phase 3 without claiming low overhead before measurement.

Pure Kotlin checks cover visibility, sample freshness, foreground matching, alpha limits, bounded positioning and manual/automatic sampler regressions. Android window, notification, lifecycle and actual touch behavior require real-device testing.
