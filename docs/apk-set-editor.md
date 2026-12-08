# QTools APK Editor 2.0 — split sets and AntiSplit (BETA)

Access from Tools > APK Editor > Split APK Editor / AntiSplit. Existing standalone projects retain their original root and limits. The split workspace has independent private projects and a module-aware atomic edit journal. The two editors share a parser worker gate.

## Scope
- Import multiple APKs, installed base + split paths, and plain ZIP-based APKS/XAPK/APKM containers. No AAB, encrypted containers, or automatic bundletool variant selection. Multiple bases or repeated split names are rejected. Non-APK metadata is ignored with a count; OBB files are preserved and separately exportable, never automatically installed.
- Identify base, configuration and feature modules from their binary manifests. Check package, version (including major), names, known dependencies, cycles, required split types, APK archive structure/CRC and consistent verified certificate sets. Missing on-demand features and device-specific configuration completeness cannot always be inferred.
- Base name/icon/version-name edits; coordinated package and version-code edits; selected module permission declarations, supported existing scalar XML attributes, plain strings/colors, image preview/replacement, assets and extraction. Split identity/dependency attributes are protected. Experimental package renames cannot rewrite DEX/hardcoded identifiers; unsupported cases rejected.
- Rebuild each module and verify unchanged DEX/native hashes, resource identities, topology, common signer, alignment and Android base metadata. Publish only after all modules verify. Output hashes checked before export/share/install. Preserve split output by default; QTools .apks is a ZIP of signed APKs (not a bundletool TOC archive).
- AntiSplit uses ARSCLib 1.4.0 ApkBundle.mergeModules(true) and its manifest sanitizer. Restrict to configuration-only sets with a launcher-bearing base, uncomplicated config manifests, distinct archive paths and nonoverlapping resource configurations. Feature modules are supported in preserved output, not merged. Result contains only supplied device variants, not necessarily universal. Runtime compatibility is not guaranteed.
- Local or imported PKCS#12 key; same key for every output. Android PackageInstaller session uses existing confirmation/status receiver, with request-scoped continue/cancel. No signature bypass or automatic uninstall. Install only a complete verified output.

## Limits
128 APKs; 2 GiB total compressed APKs/container; 4 GiB expanded APK set; existing 256 MiB per APK, 128 MiB per entry and 16 MiB per binary resource/attachment limits retained until device profiling; 64 MiB resource-table merge budget, three split projects, 200 edits, 64 MiB attachment quota. Separate standalone project quota remains unchanged. Storage availability is checked, all input copies bounded, cancellation cooperative. Large or pathological resources can still fail in-process.

## Review passes
1. Archive and data integrity: generic container ZIP header/descriptor/CRC checks, fixed generated paths, bounded copies, split topology/certificates, no forced conflict resolution, code-content preservation, atomic publication and hash verification, shared parser gate, full-set metadata checks before journal commit, output recovery.
2. Integration and lifecycle: native bridge and navigation, per-module journal and permissions UI, image preview limits, stale picker request codes, credential cleanup, single worker, request-scoped installer actions, export/share and original workspace compatibility. Regression tests added for graph, importer, synthetic split signing/merge, UI model and route wiring.

## Local verification
Exact GitHub blobs for ApkSetGraph.kt (34e01eb649a84db8e1cd3473639354078381aa61), ApkSetModel.ts (3e1c532d33ae7ad80fdc2f7d01552061b31ce779) and apk-set-model.test.mjs (0eeb2ba65b2062d2cf75cc758f816aa5ffdaed0d) matched local copies. Kotlin 1.9/JVM: 18 independent dependency/identity cases passed. Node 22: model tests passed. Full Android compilation and synthetic library tests require CI. Physical device installation, generated Android Keystore key, real resource splits, feature module compatibility, ARM64 library alignment and OEM behavior need device tests.

## References
- https://github.com/REAndroid/ARSCLib/tree/V1.4.0
- https://github.com/REAndroid/ARSCLib/blob/V1.4.0/src/main/java/com/reandroid/apk/ApkBundle.java
- https://github.com/REAndroid/ARSCLib/blob/V1.4.0/src/main/java/com/reandroid/apk/AndroidManifestBlockSplitSanitizer.java
- https://developer.android.com/reference/android/content/pm/PackageInstaller
- https://developer.android.com/guide/app-bundle
