# Architecture and data

Android phone -> Tailscale private HTTPS Serve -> Windows loopback bridge -> OpenReader local API and Kokoro.

- bridge.py discovers the local OpenReader port, handles OAuth, validates the phone pairing key, and provides narrowly scoped HTTP endpoints.
- phone_stream.py prepares canonical reading segments, relays complete numbered MP3 segments, tracks playback cursors and provides bounded text windows for read-along. It rejects unsupported cloud narration providers.
- Android native Java UI provides desktop remote controls, a dedicated phone playback screen and a foreground media service. The phone buffers a current and next audio segment in memory. The audible segment ordinal drives read-along and resume. Audio focus, notification controls, volume/speed preferences, pause and screen-lock recovery are managed on the phone.
- Local phone bookmarks and encrypted connection settings remain on Android. The PC stores OAuth authorization, paired key and phone resume positions under %LOCALAPPDATA%/OpenReaderRemote, outside the checkout.
- The private bridge must stay running. The OpenReader API and worker ports are not exposed to the Internet. This project has no public hosting requirement.

The API integration is tied to the installed OpenReader version; future upstream changes may require updates. Existing direct desktop playback and independent phone playback are intentionally different modes.