# Architecture and data

Android phone -> Tailscale private HTTPS Serve -> Windows loopback bridge -> OpenReader local API and Kokoro.

- bridge.py discovers the local OpenReader port, handles OAuth, validates the phone pairing key, and provides narrowly scoped HTTP endpoints.
- phone_stream.py prepares canonical reading segments, relays complete numbered MP3 segments by reading only the required whole frames, without waiting for the next segment, tracks playback cursors and provides bounded text windows for read-along. It rejects unsupported cloud narration providers.
- Android native Java UI uses phone-first Player, desktop Remote and Options tabs, alongside a foreground media service. The phone buffers a current and next audio segment in memory. The audible segment ordinal drives read-along and resume. Audio focus, notification controls, volume/speed preferences, pause and screen-lock recovery are managed on the phone.
- Local phone bookmarks and encrypted connection settings remain on Android. The PC stores OAuth authorization, paired key and phone resume positions under %LOCALAPPDATA%/OpenReaderRemote, outside the checkout.
- The Windows tray manager owns a versioned bridge process. Authenticated phone requests can enqueue an update check or confirm a verified version. The manager downloads only fixed GitHub release assets, verifies a signed channel manifest and bundle hash, requests an idle maintenance lock, starts and checks the replacement, or rolls back. Pairing/OAuth/positions stay outside version directories. The manager EXE itself is upgraded manually.
- Per-book voice changes are validated against the local Kokoro catalogue and use the official document voice API. The old playback session must close before a voice change; the phone prepares the same ordinal under the new voice.
- The private bridge must stay running. The OpenReader API and worker ports are not exposed to the Internet. This project has no public hosting requirement.

The API integration is tied to the installed OpenReader version; future upstream changes may require updates. Existing direct desktop playback and independent phone playback are intentionally different modes.