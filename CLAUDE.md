# وصل (wasl)
Direct voice/video calls between friends' Android phones. No server of ours. Kotlin + Compose, UI text in Egyptian Arabic.

- `Line.kt` friends, presence, incoming connections → `call/Calls.kt` one call from ring to end → `call/Media.kt` WebRTC. `net/Node.kt` iroh, `net/Tunnel.kt` WebRTC packets ↔ QUIC datagrams (WebRTC is told the friend is at 127.0.0.1).
- `LineService.kt` keeps the line open and is the only place that rings, routes sound and posts the call notification, by following `Calls.call`.
- Messages (`net/Wire.kt`): hello/hi/no, call/ring/accept/reject/busy/bye, cam, again/again-ok. Old versions must keep working: only add messages and fields.
- `docs/` is the invite page (GitHub Pages). The invite is after `#`.
- Build only on GitHub. A push with a new `versionName` (raise `versionCode` too) and `WHATSNEW.txt` becomes a release after `CallTest` passes on an emulator; phones offer the update by themselves.
- `keys/` (gitignored) signing key and password. Lost key = nobody can update.
