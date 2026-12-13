# QPE phase 4–6 checkpoint — FPS, recording, overlay and UI decoupling

Source-level migration:
- The native :engine process now hosts FpsOverlayService and the existing QToolsRuntime monitor/recording loop. The shell collector and its 15-second renewal lease remain unchanged. The engine renews it independently of the UI; loss of the engine still triggers existing bounded cleanup/recovery.
- The native runtime remains the sole history/checkpoint writer and shares its existing overlay callbacks locally. Native UI bridge calls are allowlisted and return typed results through private same-UID IPC. Large results use file descriptors; UI-only picker, share, haptic and launch operations remain in the dashboard.
- Existing Shizuku/Domain provider activation paths require live foreground UI proof; process death or hiding the UI fails closed. Provider/graphics operations use one cross-process file lock, released by the OS on process death. Game library membership is read from the engine owner.
- UI reconnection reads the existing monitor checkpoint, settings and history rather than starting a second session. Existing recording detail acknowledgment remains after SQLite transaction commit.
- RAM diagnostics add native engine PSS and CPU time alongside main app and daemon data. The existing appCpuMs recording field now measures native engine CPU time.
- Existing overlay destruction and sticky recovery safeguards are retained. Android can still kill the engine; no promise of uninterrupted display after engine death or explicit force-stop.
- Battery and recording persistence intentionally remain app-UID operations to preserve public APIs, file permissions and existing database formats. No new privileged daemon or OOM manipulation.

Audit: checked dispatch mapping for existing monitor methods, same-UID boundary, activity-only operations, single history owner and preserved lease/transaction ordering. Full Android compile, UI regression, real process-death, simultaneous features and provider handoff tests remain required. This is an integrated development checkpoint, not a production release.
