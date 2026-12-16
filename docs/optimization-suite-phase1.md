# Optimization Suite — RAM foundation (partial)

Based on cdb6c9d. Device evidence: I2405 API 37; shell UID 2000. /proc/meminfo and /proc/vmstat readable; raw ZRAM and PSI denied. Android memory factor read 30 ms; meminfo OOM dump read 1.89 s. Reuse the existing process dump for ZRAM; do not use inconsistent OEM Used/Lost RAM totals. Missing values are null. Counter values are cumulative, not rates.

RAM Monitor retains the authenticated Domain ram.processes and ram.boost operations. Explicitly selected Shizuku uses a caller-checked fixed AIDL service; no fallback after an uncertain mutation. Existing foreground, owner, FPS and privilege gates retained. No new daemon or boot service.

Scope in this foundation: read-only swap/ZRAM/memory factor/counter diagnostics and selected-provider transport; existing Quick Boost. Smart/Deep Boost policy, protected list, selection, history, quick action and tile remain unimplemented. No claim of CI or physical transport validation. Device acceptance must test both providers, denied data, memory dump duration, disconnection, concurrent FPS start, and Quick Boost regression. No mutation experiments with protected apps.
