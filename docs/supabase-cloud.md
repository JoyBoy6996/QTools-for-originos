# QTools cloud integration

The Android app uses the existing visual session PDF exporter and a small UI-only native cloud module. Recording, FPS overlay, CoreSync, other tools, and local PNG/PDF/CSV/JSON exports are unchanged.

## Session links
- From a completed session, choose **Session actions → Share link** or **Export report → Share link**; confirm the disclosure. Nothing uploads on recording completion, report opening, or local exports.
- The share is a browser-readable visual PDF snapshot (including the note and device fields already shown in the report).
- Private local credentials (random UUID plus independent 256-bit revocation token) are saved before upload for safe retries. Sharing again checks for the existing link without uploading another PDF. Revoke from session actions; deletion also offers revoke-and-delete. An expired link is replaced only after another explicit Share action.
- Links are unlisted bearer capabilities, valid for 30 days, or until revoked. Anyone with the URL can read it; forwarded or previously saved PDFs cannot be recalled. Retain the original app data to revoke before expiry.
- Report cap: 2 MiB PDF, 120 MiB encoded report storage globally. Expired links are denied immediately; expired rows are removed on the next share operation. Larger sessions can still use local export.

## Releases
GitHub releases are the only release source. Publish signed arm64/universal APKs with conventional tags such as v0.1.71-beta or v0.1.71. Put an optional line `Version-Code: 12` in release notes for Android version-code comparison. The Settings row below About QTools checks when visited (24-hour local cache) and supports manual refresh. Stable apps ignore beta prereleases. Android handles APK signature validation on updates; GitHub SHA-256 is shown when available. The APK is opened in a browser, not silently installed or checksum-verified by QTools.

## Download statistics
The tracked download link redirects to a validated published GitHub APK asset. Supabase Table Editor → `qtools_download_stats` shows day, tag, asset, link requests, and last GitHub cumulative download count observed at redirect time. Link requests are not guaranteed completed downloads; GitHub direct downloads bypass the redirect, and APK forwards are not observable. GitHub remains the source for cumulative official asset-download counters. No automated counter polling or in-app dashboard.

## Backend
- Project: QTools; API endpoint in source is public, no secret keys shipped in the APK.
- Tables: `qtools_shared_reports`, `qtools_download_stats`, `qtools_rate_limits`. RLS on all, no client table grants or policies, service role alone reads/writes via Edge Function. No active users, installations, heartbeat, or telemetry.
- Edge Function `qtools-cloud` intentionally allows public report capability links and download redirects; mutation authorization uses non-public per-report revocation tokens. No raw network addresses stored; hourly-rotating keyed hashes are used only for abuse throttling, removed during subsequent requests. Global limits also bound abuse. No file path or URL is supplied by clients for redirects.
- Keep the database migration and Edge Function source together. No SDK dependencies added.
- A public endpoint is inherently abuseable; review database size and request quota in the Supabase dashboard. Expiration and revocation cannot remove already downloaded copies.

## Test
```sh
node --experimental-strip-types tests/cloud-update-model.test.mjs
node --experimental-strip-types tests/cloud-edge.test.mjs
```
The Android workflow also runs TypeScript checks, native tests, and all existing APK builds. Use a published release/newer version to test the update and actual official download.
