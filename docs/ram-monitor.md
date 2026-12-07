# RAM Monitor (tool 8)

RAM summary uses the public ActivityManager.MemoryInfo API and does not require shell access. The selected QTools Daemon or Shizuku provider enumerates detectable processes with a bounded ps command. A separate bounded dumpsys meminfo --oom read supplies PSS only when the output identifies the same PID and process name; Android versions with RSS sections are handled separately. Missing PSS falls back to labelled RSS. An app's aggregate never mixes PSS and RSS. Package labels and icons use package-manager metadata; ambiguous shared UIDs and isolated or inaccessible processes remain separate.

The visible screen reads summary every second and requests processes every five seconds without overlapping work. Polling stops on blur/background. Process inspection and boost are disabled while FPS monitoring is active. Process reads may be incomplete on restricted OEM builds. RSS includes shared memory, so sums are estimates and need not match the device's total used memory.

Quick Boost is user-confirmed and sends only the typed ram.boost operation, whose only mutation is am kill-all. Android determines eligible cached/background processes; this is not a whitelist, package force-stop, kernel cache drop, or storage cleanup. Other profiles' cached apps may be affected even when the owner profile is active. Available-memory before/after readings are observations, not proof of causality. No automatic retry or background boost. Old daemon instances must be stopped and reactivated after installing the new APK.

## References

- https://developer.android.com/reference/android/app/ActivityManager.MemoryInfo
- https://developer.android.com/tools/dumpsys
- https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/am/ActivityManagerService.java
- https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/am/ActivityManagerShellCommand.java
- https://github.com/MaheshSharan/FrameX-Android/blob/main/app/src/main/java/com/framex/app/ui/screens/performance/PerformanceUtils.kt (reference for the Android command, independent implementation)

## Device acceptance checks

1. Install the CI APK. Reactivate the daemon if necessary. Open Tools > RAM Monitor.
2. With provider disconnected, confirm total and available RAM still display and process list/boost are unavailable.
3. Connect QTools Daemon, compare PID/name and RSS with adb shell ps -A -o PID,UID,RSS,NAME. Verify displayed PSS against adb shell dumpsys meminfo --oom where supported.
4. Search by app name, package and PID; expand app entries and verify grouped totals. Missing fields must show Unavailable.
5. Cancel the boost confirmation: no command should run. Confirm a boost: before/after readings and refreshed process list should appear, even if available RAM did not increase.
6. Verify foreground-only polling, no concurrent boost, provider switching protection, and blocking while FPS monitoring runs. Repeat with Shizuku selected if available.
7. Smoke-test the previous seven tools and device rotation/background-resume.
