# OpenReader Remote

A native Android companion for OpenReader Desktop on Windows. Listen on your phone to locally generated Kokoro narration from your PC, even away from home, using a private Tailscale connection.

**Status:** public development preview, v2.56. Desktop and phone streaming have been exercised on real devices, but lock-screen reliability and other edge cases are still under testing. This is an independent companion, not an official OpenReader product.

## Features
- A phone-first Player tab, separate Desktop Remote and Options tabs. Play/pause, skip, speed and book navigation stay together.
- Browse your OpenReader library, select a book and navigate reading segments. Search the paginated Library, see separate phone reading progress and verified saved percentage, manage saved versions or a whole book by holding its name, and download independently of playback. Use Queue books to batch-select multiple books; they download in selection order, with a persistent pause/resume queue.
- Silent RSVP speed reading: switch from Read along, independently choose 150-1200 WPM with minus/plus controls, customize RSVP text size, crisp colors, focus letter and word background separately, preserve your per-book reading word locally and resume audio from the same sentence.
- Customize the app in Options > Appearance: nine themes, rounded or subtle controls, independently adjustable read-along text colors, intensity and size and app-only brightness with preview, natural or top-pinned audio following, and optional spoken-word highlighting (bridge v2.34+).
- Control playback on the PC or stream PC-generated audio directly to Android.
- Options > Saved audio & offline mode: retain streamed MP3 segments, text and optional word timing in app-private storage (bridge 2.44+), replay saved audio, and choose a storage limit. Offline playback stops at an unsaved sentence. Options > Download chapters or book (bridge 2.46+) explicitly preloads the current/selected chapter or whole selected book, with storage estimates, progress, pause/resume and reuse of saved audio. Bridge 2.47+ whole-book downloads render in the background while listening and save completed chapters; opt in to Auto-download whole book to start automatically on playback. Select internal or removable SD-card storage in Options; previous files are retained at their original location.
- Background media service, play/pause, automatic resume after temporary audio interruption, skip, narration speed, and app-only volume boost (0 to +18 dB, default +12 dB).
- Read-along highlighting (open by tapping the Now listening card), continuous text scrolling, tap-to-seek, current-chapter navigation and local phone bookmarks (add them from the Bookmarks popup).
- Long-press a sentence to confirm a reusable auto-skip prefix (e.g. TL note:) or standalone chapter-number marker (#number). Manage rules in Options; matching sentence segments are skipped during phone playback.
- Fresh books begin at the first actual chapter instead of introductory material. Existing phone and desktop reading positions remain available.
- Separate desktop and phone resume positions; private networking with authenticated requests.
- Local playback diagnostics with manual clearing and automatic oldest-entry retention.
- Phone-initiated checks for signed app updates from GitHub Releases, independent of the PC. Options includes the full offline changelog; after an app update, release notes explain bridge and authorization requirements.
- Windows tray manager with separately signed PC bridge updates, including phone-initiated checks, idle-only installation and rollback.
- Per-book local Kokoro voice selection from the phone; requires explicit OpenReader document-write authorization.

## Getting started

Windows 10/11 x64: download [OpenReader Remote Setup for Windows](https://github.com/Falafelrollo/OpenReader-Remote/releases/download/v2.55/OpenReader-Remote-Setup.exe). It bundles Python, guides authorization and private Tailscale Serve, and stays available in the Windows system tray for managing the PC bridge. Manager 2.8 can migrate a verified older wizard installation after you confirm and pause playback. The unsigned installer may prompt Windows SmartScreen; verify its source and checksum. Manual source setup remains available below.

1. Install and start [OpenReader Desktop](https://github.com/richardr1126/openreader). Download and select a local Kokoro voice.
2. Install [Tailscale](https://tailscale.com/download) on Windows and Android, then sign in to the same tailnet.
3. Download and run [OpenReader-Remote-Setup.exe (Windows x64)](https://github.com/Falafelrollo/OpenReader-Remote/releases/download/v2.55/OpenReader-Remote-Setup.exe), or install Python 3 and follow the manual bridge instructions. Enable private Tailscale Serve.
4. Download and install the [signed Android APK](https://github.com/Falafelrollo/OpenReader-Remote/releases/latest), enter the private Tailscale HTTPS URL and pairing key, and open the **Player** tab.

See [Installation and setup](docs/INSTALL.md) for all steps. See [Building and testing](docs/BUILD.md) to create the APK from source.

## Documentation
- [Installation and setup](docs/INSTALL.md)
- [Build and test guide](docs/BUILD.md)
- [Troubleshooting](docs/TROUBLESHOOTING.md)
- [Architecture and data](docs/ARCHITECTURE.md)
- [Security and privacy](SECURITY.md)
- [Changelog](CHANGELOG.md)

## Compatibility
Development has used OpenReader Desktop 5.7.2, Windows 10 and a Samsung Android phone. Android minimum SDK 26 (Android 8); actual compatibility with other devices and OpenReader versions is not yet established. Direct phone playback currently requires local Kokoro MP3 output. The bridge must remain running on the PC, together with OpenReader and Tailscale.

## Privacy
The bridge binds to loopback only. Tailscale Serve makes it available privately inside your tailnet; do not use Tailscale Funnel or configure public port forwarding. Credentials, books, generated audio, diagnostics, signing keys and SDK/build artifacts are excluded from source control. Use content you have permission to access.

## License
Free to download and test. No public source-code licensing decision has been made yet.