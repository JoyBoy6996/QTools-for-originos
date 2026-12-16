# System Tweaks

Seven manual, rootless settings controls: BOOST+, clock seconds, status bar icons, rotation suggestions, animation scales, full brightness and screen timeout. Existing Ultra Monster prank is unchanged. No new service is scheduled, no boot reapply, no polling.

Uses selected Domain or Shizuku provider, owner profile only. Requests are typed and bounded. Backups are private, firmware/user scoped, written before mutation and cleared only after verified restoration. External edits are not overwritten. Unsupported vendor settings are refused. A successful readback does not establish hardware behavior.

Validation: run the existing Android workflow (TypeScript, Kotlin unit tests, release builds). On the reference phone test each feature independently with both providers, verify visible behavior and restoration, compare performance/temperature independently, and exercise disconnect, process death and reboot. If vendor keys are missing, leave them unchanged. No physical device verification is implied by the source.

## Compatibility notes

All vendor keys must exist and have compatible original formats. If the firmware ignores a confirmed setting, restore the original; do not repeatedly reapply. If another app changes a backed-up setting, the current value is preserved and the journal is retained for manual recovery. System Tweaks does not change stay-on-while-plugged-in, auto-rotation, the frame-engine touch-rate key, or the Ultra Monster prank. The 12 active keys include separate system and secure power-save rows. The retired touch key is retained only for explicit restoration of existing backups. Touch controls now live in Touch Engine; no automatic migration or reset occurs.

## Device feedback fixes

The legacy touch-profile recovery path prefers the typed SettingsProvider Binder INSERT, then content insert, then settings put. Standard controls start with settings put. Every retry requires a fresh unchanged baseline; a lost readback or unexpected value stops the chain. SettingsProvider reflection is best effort and device support remains unverified. Null-like SystemUI rows are preserved as listed text, separate from absent rows; the shell listing does not prove internal database null representation. No vendor profile is created when its baseline is missing. The connection display uses independent verified provider status; failed writes trigger a single settings refresh and expose diagnostic details. A failed edit restores its pre-operation configuration and retains a previous successful backup.
