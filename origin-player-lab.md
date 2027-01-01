# Origin Player Lab (experimental)

This branch adds a local, manually triggered diagnostic screen in Tools. This is not an artwork unlock. It tests the regular QTools application-context connection, which is distinct from the failed standalone shell process binding.

## Test
1. Build the branch with the existing Android workflow (manual workflow dispatch is supported). Install the test APK using your normal signing/update process.
2. Start a song, briefly open Origin Player on the lock screen, then return to QTools while the song plays.
3. Open Tools > Origin Player Lab > Run test. Share the result manually if needed.
4. Repeat for stock Vivo Music, BitChord, and genuine Spotify if available. Turn off other players before each test.

The lab verifies the system package, exported enabled service, version 17.0.12.0 and the exact SHA-256 of the APK supplied for research, then validates the Binder descriptor. A mismatch intentionally prevents all transactions. No system settings are written, no playback calls are sent and no album URLs are fetched. No data is uploaded by this lab. It reads the currently reported package, artwork-reference availability, selected numeric playback information, global cover flags, and the header of a service-returned content URI only when its provider belongs to Vivo Music Widget Mix or the active player. The header read is capped at 2 MiB; no decoded bitmap, URI path, or song text is exported. HTTP and file URIs are not opened. Standard Android access restrictions are respected; media-session metadata key presence and bitmap dimensions are checked only if media content control was already granted. No additional permissions are requested. A source recheck detects package changes during the test (not track changes). Cancel or leave the screen to release the binding; a blocked in-flight Binder call cannot be forcibly cancelled, and the lab will not queue further tests until it returns.

Binding success does not bypass or remove the artwork whitelist. Any proposed future change must be researched and tested separately. Keep the stable branch unchanged.
