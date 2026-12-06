# QStats for OriginOS

Rootless Android game frame monitoring using Shizuku and SurfaceFlinger. Target: iQOO Neo 10 / OriginOS 7.

Phase 1: React Native diagnostic UI, Kotlin Shizuku integration, cloud debug APK builds. Raw presentation timestamps are the planned primary FPS source. GPU utilization is unavailable where permission is denied.

Device validation is required before claiming compatibility.

## Phase 2 — native live sampler

Development and builds use the main branch. Choose a package manually, start live monitoring, switch to the game within eight seconds, then return to stop and inspect the session. The Shizuku UserService samples SurfaceFlinger every 200 ms plus command processing time; the JS UI polls snapshots only while active. Phase 1 diagnostics remain available. Build standalone ARM64 APKs through Actions; TypeScript and Kotlin JVM tests gate artifact upload.

Metrics: current FPS is new valid presentation intervals divided by their elapsed presentation time. Zero means no new frames in a valid buffer, not necessarily an active-game freeze. Average uses observed complete intervals; min/max are sample FPS including zero. The 1% low is 1000 divided by the mean of the slowest 1% of up to 6000 recent frame times in ms (minimum 100 samples). The graph shows the last 120 intervals. Layer changes and missing buffer overlap break continuity; rollover recovery counts only valid intervals wholly within the new buffer, never interpolates the missing gap. Diagnostics separate overlap loss from layer/reset gaps and show maximum observed buffer size and latency-read duration. No automatic foreground tracking, persistent session history, foreground service or overlay yet. Do not treat background idle samples as gameplay-only statistics.

Verification: pure Kotlin engine and scheduler can be tested with simulated frame buffers; Android compilation, Shizuku transport, device background survival, long sessions and measured overhead require separate validation. Higher refresh support in unit tests is not device verification.
