# V1 APK size optimization
Baseline: V1 build #297, commit e608c9f, standalone ARM64 APK 36,942,136 bytes; pre-File Manager #275 28,993,416 bytes. The initial File Manager build #287 was 36,926,920 bytes. These are standalone APK sizes, not ZIP artifact sizes or installed storage.

## Phase 1 — local vectors
Replace all remaining Material Icons usage with local QTools vector paths. Remove material-icons-extended from the generated project. Keep screen layout, accessibility labels, selection and file operations.

## Phase 2 — runtime dependency audit
Retain activity-compose (ComponentActivity.setContent), material3 (native file controls), foundation (lists, layout, scrolling) and ui (vectors, density, modifiers). They are directly used; removing their declarations merely because they may also be transitive would not remove their resolved binaries and would create brittle dependencies. Keep the Compose BOM and compiler plugin for build compatibility. Retain Shizuku, APK editing and signing libraries. Capture the actual release runtime dependency tree in CI and reject any resolved extended icon artifact. No additional deletion is justified by source inspection.

## Phase 3 — conservative R8 code shrinking
Enable code shrinking in release builds. Use explicit plain/code size modes for same-source comparison. Preserve all QTools classes, shell/engine/AIDL entry points, Shizuku/hidden API classes, APK editor and signer packages, RN Java/JNI and linked native-view packages. Disable obfuscation and code optimization in this first pass; rely on library consumer rules for their own integration contracts. No blanket missing-class warning suppression. Reflection into Android system classes is not renamed. This deliberately prioritizes compatibility over maximal size reduction. Release build and device smoke tests remain required.

## Phase 4 — resource shrinking
Use full mode (code + resource shrinking) by default; plain and code modes remain available for measurements and rollback. Preserve drawable/mipmap/raw/string resources because JavaScript and native UI can resolve resource names indirectly. Manifest components and provider XML remain linked by their actual references. Do not remove assets, UAD data, upstream license files, JavaScript bundles or native libraries. Resource shrink is deliberately conservative and should be validated on both themes and all file actions.
