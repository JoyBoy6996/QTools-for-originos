# QStats for OriginOS

Rootless Android game frame monitoring using Shizuku and SurfaceFlinger. Target: iQOO Neo 10 / OriginOS 7.

Phase 1: React Native diagnostic UI, Kotlin Shizuku integration, cloud debug APK builds. Raw presentation timestamps are the planned primary FPS source. GPU utilization is unavailable where permission is denied.

Device validation is required before claiming compatibility.

## Phase 2 — native live sampler

Development and builds use the main branch. Choose a package manually, start live monitoring, switch to the game within eight seconds, then return to stop and inspect the session. The Shizuku UserService samples SurfaceFlinger every 200 ms plus command processing time; the JS UI polls snapshots only while active. Phase 1 diagnostics remain available. Build standalone ARM64 APKs through Actions; TypeScript and Kotlin JVM tests gate artifact upload.

Metrics: current FPS is new valid presentation intervals divided by their elapsed presentation time. Zero means no new frames in a valid buffer, not necessarily an active-game freeze. Average uses observed complete intervals; min/max are sample FPS including zero. The 1% low is 1000 divided by the mean of the slowest 1% of up to 6000 recent frame times in ms (minimum 100 samples). The graph shows the last 120 intervals. Layer changes and missing buffer overlap break continuity; rollover recovery counts only valid intervals wholly within the new buffer, never interpolates the missing gap. Diagnostics separate overlap loss from layer/reset gaps and show maximum observed buffer size and latency-read duration. Manual mode does not perform foreground tracking; do not treat background idle samples as gameplay-only statistics. Persistent history, foreground service and overlay are planned.

Verification: pure Kotlin engine and scheduler can be tested with simulated frame buffers; Android compilation, Shizuku transport, device background survival, long sessions and measured overhead require separate validation. Higher refresh support in unit tests is not device verification.

## Phase 3 — automatic foreground game tracking

Automatic mode is the default. QStats queries launchable apps and includes those Android identifies as games (CATEGORY_GAME or the legacy FLAG_IS_GAME). If a game is missing, search the installed app list and add it explicitly before starting monitoring. No broad package visibility, accessibility or usage-stats permission is requested. Manual package-based monitoring and the original capture diagnostic remain available.

Start automatic monitoring once, then open an included game. The privileged service polls resumed activities independently (750 ms delay plus command time), expires stale foreground observations and checks the observation again before accepting samples. Leaving an included game pauses frame collection while retaining its statistics. Returning to that game resumes with a fresh timestamp baseline. Switching to a different included game resets the displayed statistics and increments the game-switch count. The last measured rendering layer is retained for diagnostics. Historical per-game sessions are not yet persisted.

Surface selection uses exact package boundaries, prioritizes SurfaceView BLAST layers, filters wrapper metadata and animation leashes, and falls back to VRI layers. Detection is best-effort: vendor dump formats and slow foreground probes can cause delayed or unknown focus, polling cannot observe every short transition, and foreground activity does not prove active gameplay or screen visibility. Existing 63-frame buffer rollover and performance overhead limitations remain.

Validation on iQOO Neo 10: confirm game discovery or add missing games, start automatic mode, open Alto's Adventure, return home and verify pause, reopen Alto and verify accumulation resumes, then open Subway Surfers and verify target and statistics switch independently. Return to QStats and stop; disconnect Shizuku during another session to check the last checkpoint. Compare frame counts and observed time; verify manual fallback. Automated JVM tests cover parsing, stale observations, pause/resume, game switches, exact layer names and checkpoint states. Actual OriginOS foreground detection and APK installation must be verified separately.
