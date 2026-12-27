# وصل
مكالمات صوت وفيديو من موبايل لموبايل مباشرة، من غير حساب ولا رقم ولا سيرفر خاص بالتطبيق.

**[نزّل التطبيق لأندرويد](https://github.com/mustafa-stonx/wasl/releases/latest/download/wasl.apk)** (أندرويد 8 أو أحدث)

## How it works
- A phone's address is its public key. [iroh](https://github.com/n0-computer/iroh) finds the other phone and opens a direct, encrypted QUIC path through both routers.
- [WebRTC](https://webrtc.org) handles voice and video. Its packets go through that path (`net/Tunnel.kt`), so there is no STUN, TURN or signalling server.
- When two networks refuse a direct path, iroh passes the encrypted packets through one of its public relays. The relay cannot hear the call. The call screen always shows which path is in use.
- Only friends can ring: the first contact needs the secret inside an invite link.

## Credits and licence
The WebRTC part follows [Meshenger](https://github.com/meshenger-app/meshenger-android). GPL-3.0-or-later, see `LICENSE`. iroh: MIT/Apache-2.0. WebRTC build: [webrtc-sdk](https://github.com/webrtc-sdk/android).
