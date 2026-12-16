# System Tweaks

Eight manual, rootless controls: BOOST+, Enhanced Touch (manual high-rate mode), clock seconds, status bar icons, rotation suggestions, animation scales, full brightness and screen timeout. Existing Ultra Monster prank is unchanged. No new service is scheduled, no boot reapply, no polling.

Uses selected Domain or Shizuku provider, owner profile only. Requests are typed and bounded. Backups are private, firmware/user scoped, written before mutation and cleared only after verified restoration. External edits are not overwritten. Unsupported vendor settings are refused. A successful readback does not establish hardware behavior.

Validation: run the existing Android workflow (TypeScript, Kotlin unit tests, release builds). On the reference phone test each feature independently with both providers, verify visible behavior and restoration, compare performance/temperature independently, and exercise disconnect, process death and reboot. If vendor keys are missing, leave them unchanged. No physical device verification is implied by the source.

## Compatibility notes

All vendor keys must exist and have compatible original formats. If the firmware ignores a confirmed setting, restore the original; do not repeatedly reapply. If another app changes a backed-up setting, the current value is preserved and the journal is retained for manual recovery. System Tweaks does not change stay-on-while-plugged-in, auto-rotation, the frame-engine touch-rate key, or the Ultra Monster prank. The 12 active keys include separate system and secure power-save rows. The retired touch key is retained only for explicit restoration of existing backups. The standalone touch tool is removed. Its stored settings journals remain accessible only through explicit recovery; no automatic migration or reset occurs.

## Device feedback fixes

The legacy touch-profile recovery path prefers the typed SettingsProvider Binder INSERT, then content insert, then settings put. Standard controls start with settings put. Every retry requires a fresh unchanged baseline; a lost readback or unexpected value stops the chain. SettingsProvider reflection is best effort and device support remains unverified. Null-like SystemUI rows are preserved as listed text, separate from absent rows; the shell listing does not prove internal database null representation. No vendor profile is created when its baseline is missing. The connection display uses independent verified provider status; failed writes trigger a single settings refresh and expose diagnostic details. A failed edit restores its pre-operation configuration and retains a previous successful backup.

## Enhanced Touch

The single manual ON/OFF control requests the firmware-validated Vivo touchscreen high-rate mode using the existing System Tweaks privilege channel. On I2405 firmware PD2453EF_EX_A_17.2.11.5.W30, shell transaction 16 returned capability 1 and transaction 17 accepted mode 1 and mode 0 with service-property readback. The exact fingerprint and interface descriptor are checked. There is no timer, background polling, boot reapply or automatic reset on provider shutdown. Turn OFF using the original provider; a saved recovery marker survives upgrades and disconnects. A reported game or uncertain/external state blocks mutation. OriginOS may override the request. The external testing app reported 186 and 441 samples per second in an initial before/after comparison; physical panel frequency and latency remain unverified. No Super Touch registration or touch tuning features remain. Legacy journals are retained solely for explicit restoration with expected-value checks and readback. Existing Android CI and device validation are required for the revised integration.
