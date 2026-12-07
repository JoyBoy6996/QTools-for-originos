# QTools v1.0.0 release checklist

Status: release candidate, not published.

## Candidate

- App ID: com.qtools.originos
- Android versionName: 1.0.0; versionCode: 2 (prior Build #189 used 1 / 1.0)
- ARM64, target/compile SDK from existing RN template
- Planned tag: v1.0.0
- Planned asset: QTools-v1.0.0-arm64.apk
- Build #189 passed; user confirmed device behavior. The overlay-only recording change and security patch require a new build and regression check.

## Security and distribution gates

Build #189 runtime audit: 20 flagged packages, including 1 high and 2 critical. CLI 18.0.0 / cli-server-api 18.0.0 are affected by GHSA-399j-vxmf-hjvr; bootstrap now selects CLI 18.0.1 and pins its dev dependency. Re-run audit to verify resolution. Metro 0.82.5 transitively resolves image-size 1.2.1 (GHSA-5p2g-fcmc-qvqq and GHSA-w3rx-r6r6-pgpr). This is a build-tool dependency; do not infer on-device exploitability from npm's runtime classification. Do not force an incompatible major upgrade or waive the high/critical gate. Evaluate a compatible fix, re-run full asset bundling, and check both runtime and full audit. Native dependency/license review remains separate.

License review: UAD license and notice and forcehz MIT attribution are retained. Review the exact Network Lock implementation versus referenced GPL-3.0 upstream code, RN/Android dependencies and their notices, and decide the project's own license before public distribution. Do not claim clearance based only on source comments.

## Maintainer-owned signing

Generate and back up a permanent private keystore locally, not in source or chat. In repository Settings > Secrets and variables > Actions, configure the existing QTOOLS_RELEASE_KEYSTORE_B64, QTOOLS_RELEASE_STORE_PASSWORD, QTOOLS_RELEASE_KEY_ALIAS and QTOOLS_RELEASE_KEY_PASSWORD secrets. Preserve the signing identity across releases. Confirm the certificate fingerprint independently. Do not reuse ephemeral CI debug keys.

After security and license review and physical-device acceptance, manually run the QTools Android test APK workflow with production_sign=true. Existing high/critical gate must pass. Download the production artifact; verify APK signing certificate and SHA256SUMS.txt. Test a fresh install and update with that same key. Publish a GitHub release with tag v1.0.0 on the exact verified commit, signed APK and checksum, and release notes. Do not publish the test artifact as the stable build. Never overwrite an existing release with a different binary under the same tag.

## Draft release notes (publish only after gates pass)

Initial stable QTools release: live hardware dashboard, system-wide FPS monitor with tap-to-record overlay and session reports, App Manager, ADB Shell, Games library, Network Lock, Force Refresh Rate, Game Mode Editor (Beta), Hidden Ultra Monster Mode (Exclusive), high-resolution app icon, Obsidian theme and About tab. Developed by JoyBoy; contributors Mahesh and Aditya. Requires compatible OriginOS firmware and Shizuku for privileged tools. Universal fork compatibility not certified.

## Telegram announcement draft (not posted)

QTools v1.0.0 Stable — Advanced rootless toolkit for OriginOS

Monitor FPS, record sessions using the floating overlay, inspect hardware, manage apps, use ADB Shell, and access supported Network Lock, Force Refresh Rate and Game Mode controls. Seven tools, no root required for supported features.

Download and verify the official ARM64 APK from the GitHub release page once published. Game Mode Editor remains Beta; firmware support varies.

Developed by JoyBoy | Contributors: Mahesh & Aditya
Support: https://t.me/iqoo_neo10
Donate: https://t.me/iqoo_neo10_channel/1235
