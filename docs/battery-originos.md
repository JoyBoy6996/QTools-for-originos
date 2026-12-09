# Battery Monitor: OriginOS compatibility pass

## Evidence and decisions
- The full device dump was 378,783 lines; `--charged` returned 14,397 lines / 1,038,553 bytes. Only relevant summary, global component and UID records are retained. The real private dump is not committed. Synthetic format fixtures exercise the same grammar, including negative and clone-profile UIDs.
- The I2405 device exposes a 3,331 mAh Android accounting capacity. This is NOT measured full-charge capacity or SOH.
- I2405 profile uses published typical/rated equivalent 7000/6800 mAh, pack 3500/3400 mAh, nominal 26.95 Wh. Source: https://www.iqoo.com/in/products/neo10 . User must confirm reference basis before using a pack reference for learned health. No automatic wattage or current multiplier. Unknown models retain generic behavior.
- Sysfs capacity and Health HAL access failed on the test device. Missing measured health remains explicit.
- OS statistics since last charge are a snapshot distinct from QTools sessions; no invented timestamped historical graph. UID totals may include plugged-in activity; global rows are not added to their screen-state subsets. Screen-off sleep is elapsed minus uptime, not Android Doze.
- Unslop methodology: Damir Sokolovsky (@heydamir), https://github.com/heydamir/unslop, CC BY 4.0. Product direction: battery instrument; compact neutral surfaces; existing theme accent carries meaningful charts; typography and spacing follow existing design system; no decorative motion. Device screenshots still required.
- QTools shell already virtualized output. Tighten rendered chunk/byte limits and batch cadence, remove per-chunk selection (Copy console retained), add explicit user-confirmed direct file redirection for full battery dumps. No claim that every shell app crash is fixed.
- Native usage read only on explicit foreground view entry or refresh, cache 60 seconds per provider. No periodic background dumps or new dependencies.
- Main unchanged. Full build, installed-device daemon, real UI and battery-overhead verification required before merge.
