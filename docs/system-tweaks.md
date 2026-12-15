# System Tweaks

Eight manual, rootless settings controls: BOOST+, enhanced touch response, clock seconds, status bar icons, rotation suggestions, animation scales, full brightness and screen timeout. Existing Ultra Monster prank is unchanged. No new service is scheduled, no boot reapply, no polling.

Uses selected Domain or Shizuku provider, owner profile only. Requests are typed and bounded. Backups are private, firmware/user scoped, written before mutation and cleared only after verified restoration. External edits are not overwritten. Unsupported vendor settings are refused. A successful readback does not establish hardware behavior.

Validation: run the existing Android workflow (TypeScript, Kotlin unit tests, release builds). On the reference phone test each feature independently with both providers, verify visible behavior and restoration, compare performance/temperature and touch latency independently, and exercise disconnect, process death and reboot. If vendor keys are missing, leave them unchanged. No physical device verification is implied by the source.
