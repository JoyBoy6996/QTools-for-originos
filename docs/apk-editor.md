# QTools Advanced APK Editor (BETA, tool 9)

Offline standalone APK editing: import storage or installed apps, metadata, label, launcher PNG, versions, experimental package renaming, permissions, structured existing binary XML attributes, plain strings and scalar colors by configuration, file browser/extraction, permitted asset add/delete/replace and raster drawable replacement, undo/redo, local Android Keystore or imported PKCS#12 signing, aligned rebuild and verification, SAF export, sharing and Android installer handoff. No DEX/Smali changes, root or shell privileges.

## Sources
- https://github.com/REAndroid/ARSCLib/tree/V1.4.0 and https://central.sonatype.com/artifact/io.github.reandroid/ARSCLib/1.4.0
- https://github.com/MuntashirAkon/apksig-android/tree/4.4.0 (JitPack, restricted group)
- Both dependencies Apache-2.0; license assets included.
- https://developer.android.com/tools/zipalign
- https://developer.android.com/studio/publish/app-signing

## Scope and known limits
Three private projects, 256 MiB compressed APK, 512 MiB expanded, 16 MiB individual binary resource and attachment limit, 64 MiB attachment quota, 80 edits per project. Reject split-dependent imports, ZIP64, multi-disk, encryption, unsafe names and ambiguous structures. No arbitrary XML recompilation, styled/complex resources, full component creation/deletion, split merging or code rewriting. Package rename rejects shared UID/providers; hardcoded identifiers remain. Native ELF alignment is not modified. The older signer might fail 16 KiB ZIP alignment verification: reject rather than export. Re-signing cannot reproduce an unavailable original signing key. Android installer enforcement stays intact. Parsing is in-process, not a malicious-file sandbox. Cancellation is cooperative; a storage provider can leave partial export on failure. Generated keys are device/app-install specific. Custom credentials are not stored in projects, although managed runtime strings cannot be securely erased.

## Acceptance checklist before stable release
1. CI dependency resolution, TypeScript, Kotlin tests and standalone APK build.
2. Import standalone and reject malformed/split-dependent archives. Compare original hash before and after.
3. Edit label/version/permissions, localized string/color, existing component and layout attributes, icon and image, and supported assets; confirm undo/redo and project recovery.
4. Sign using generated key and imported PKCS#12 (bad password, multiple aliases, missing URI). Independently run SDK apksigner verify --verbose and zipalign -c -P 16 -v 4.
5. Export/share/install, verify Android blocks mismatched signing keys, and smoke-test the modified fixture. Test native-lib APKs separately.
6. Test cancellation, disk full, repeated taps, picker cancel, app rotation, process death, oversized malformed input and existing eight tools.
7. Run with both privilege providers disconnected.

Static review is not physical-device verification. See audit notes for the review and fixes.

## Static audit pass 1 (archive, resource, signing)
Reviewed pinned upstream API signatures, ZIP local/central metadata and descriptors, edit journal and output publication. Added descriptor checks, split-required metadata handling, long-version guard, large scalar protection, resource table storage, SHA-256 code preservation, conditional v1 signing, output hash on export, and atomic verification marker. JitPack artifact resolution and AndroidKeyStore signing still require CI/device validation.

## Static audit pass 2 (integration, lifecycle, UI)
Reviewed React Native navigation and bridge registration, generated Gradle wiring, picker request isolation, worker completion ordering, cancellation, credential lifetime, output handoff, and prior-tool boundaries. Added image previews, 64-bit version-code display (read only), draft-build guard, credential clearing on blur, file/directory collision protection, output certificate recovery, Android version readback and additional regression tests (including synthetic modern APK signing with a test-only PKCS#12 key). The exact archive policy blob 46586f59453af440858dd704edcaec56675ae13b compiled and passed nine independent local JVM test groups: unsafe names, bounded copies, descriptors, missing manifest, CRC tampering, header mismatch, alignment, DEX hash changes and truncated archives. Full Android dependency resolution, the newly added library integration tests and device acceptance tests remain pending; no claim of zero errors or complete malicious-input coverage.

Final compatibility review: version display uses exact decimal arithmetic rather than requiring BigInt support; focus changes discard stale operation results and the UI provides explicit project/workspace refresh.
