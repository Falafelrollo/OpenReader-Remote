# Installation and setup

## Recommended: Windows setup and tray manager

Download [OpenReader-Remote-Setup.exe](https://github.com/Falafelrollo/OpenReader-Remote/releases/download/v2.72/OpenReader-Remote-Setup.exe) for Windows 10/11 x64. It includes the official Python embeddable runtime; no Python or Git install is required. The executable is unsigned, so Windows may show a SmartScreen warning. Only run the version from the project release after verifying its checksum. Open the wizard and follow its five numbered steps. Install OpenReader Desktop and Tailscale from their official sites if missing. Approve the OpenReader connected app in your browser and approve Tailscale administrative access only to enable private Serve. If a conflicting HTTPS route or Funnel is configured, the wizard refuses to replace it. Copy the private URL and pairing key into the Android app. Both devices must be signed into the same Tailscale tailnet.

The manager installs versioned bridge files under your local Windows user profile, preserves previously saved credentials, and cannot stop a bridge that it did not start. Close its window to leave the manager in the system tray; use its tray icon to reopen it. If you choose **Start at sign-in**, the manager and bridge start automatically after your Windows user signs in; this does not launch OpenReader Desktop or recover before sign-in. Keep OpenReader and Tailscale running. Use **Disable startup** to remove only the manager entry.

### One-time migration from older bridge versions
Install the new Windows manager while the old bridge is still running. Pause listening on the phone, click **Start bridge** in the new manager and confirm **Migrate now** if it finds the verified old v2.18 wizard installation. It waits for the previous playback checkpoint to become idle, replaces only that verified old bridge, and starts the new managed bridge. For manually started or unrecognized listeners, stop the old bridge from its own terminal or wizard and click **Start bridge** again. Never run two listeners on port 8770. This preserves the existing pairing key, authorizations, private Tailscale URL and reading positions. Once the manager owns the bridge, phone-initiated bridge updates are available. The manager checks the stored OpenReader permissions on launch and after bridge updates. It prompts only when required permissions are missing; Authorize now opens the consent page, and Later keeps the existing grant. An old bridge remains usable for normal phone playback, but does not support these new controls.

### Updating the PC bridge from your phone
In the Android app, open **Options > PC bridge updates**. It checks automatically: Install appears only if a newer bridge is available. Confirm installation explicitly. Leave the Windows manager running in the tray. Pause playback and active downloads, and wait until their connections have closed. The manager verifies the publisher signature and the exact code bundle, installs into a separate version directory, restarts only its own bridge, verifies an authenticated local health check, and restores the previous version if startup fails. No GitHub token is required. The Windows manager EXE itself is a separate manual update: exit only the manager (the bridge keeps running), run the new setup EXE, and choose Install / check to update the tray manager. The installed bridge version and pairing remain untouched until you confirm a bridge update. No connection secrets are sent to GitHub.

## Manual prerequisites (without the wizard)
- Windows PC with OpenReader Desktop installed and running, a local Kokoro voice downloaded, and at least one book you can play.
- Python 3.10+ installed on Windows. The bridge uses the Python standard library.
- Android 8 or later; secondary-device compatibility is not yet fully tested.
- Tailscale on both devices, connected to the same private tailnet.

## 1. Authorize the Windows bridge
Open the project folder. Double-click **Setup OpenReader Remote.cmd**, or run `python bridge.py authorize` from that folder. Approve the OpenReader Remote connected app in OpenReader. It requires reader read/control, document read, document write for book-specific voice changes, audio generation and offline access (refresh token). The bridge exposes only the narrow voice-write endpoint, not arbitrary document writes. Earlier authorizations continue to support playback; explicitly renew authorization in the PC manager to enable voice changes. Administrator rights are not needed for OpenReader authorization.

OpenReader should remain open. Double-click **Start OpenReader Remote.cmd** (or run `python bridge.py serve`). The bridge listens on localhost port 8770; leave its terminal running. To check authorization, run `python bridge.py check`.

If using a nonstandard Python installation, set the OPENREADER_PYTHON environment variable to its executable; alternatively create a local-only .local-python.cmd containing a SET command for that variable. Do not commit machine-specific settings.

## 2. Enable the private connection
Double-click **Enable Private Connection.cmd**, or run from PowerShell:
```powershell
tailscale serve --bg 8770
tailscale serve status
```
Follow Tailscale's prompts if HTTPS or MagicDNS must be enabled. Copy the HTTPS address ending in .ts.net. Verify that Serve is private to your tailnet, not Funnel. Do not configure router port forwarding.

Double-click **Show Pairing Key.cmd**, or run `python bridge.py pair` to view your key on the PC. Keep it secret; do not paste it into issue reports.

## 3. Install and connect the Android app
Download the [latest signed OpenReader-Remote.apk](https://github.com/Falafelrollo/OpenReader-Remote/releases/latest/download/OpenReader-Remote.apk), or build your own APK using the [build guide](BUILD.md). Transfer the signed APK to your phone and allow installation from the trusted file source if Android asks. Do not uninstall a compatible earlier build when updating: the package and signing certificate must match for an in-place update.

Open the app, go to **Options > Connection settings**, enter the private HTTPS address and pairing key, and tap Save. Connect Tailscale on the phone and test the connection. In the default **Player** tab, open **Library**, choose a book, then tap **Play**. The **Remote** tab controls desktop playback separately. The narration is generated on the PC and plays on the phone. For app updates, open **Options** and tap **Check for app updates**. Downloads come directly from GitHub, without requiring the PC or Tailscale. Android asks before installing. After updating, the app shows release notes and checks whether the paired PC bridge needs an update for new features. The full changelog remains available in Options even when offline.

## Change a book's voice
Select a book in the phone player and open the voice selector. Choose a local Kokoro voice and confirm the change. It applies only to the selected book (also when opened on Desktop); the account-wide default and other books stay unchanged. The phone discards old buffered audio and prepares the same sentence with the new voice. It does not select paid or cloud providers. If authorization is missing, use the PC manager's Authorize step and approve the additional document-write scope.

## Auto-skip comments
Long-press a sentence in **Read along** and confirm an editable prefix such as TL note: or Editor:. Rules match the start of a sentence, not mentions inside the text. Case, initial opening brackets, and whitespace around a colon are ignored. Rules apply across books on this phone, including locked-screen playback. Manage them under **Options > Auto-skip rules**. Unlabeled continuation sentences are not inferred to be comments. Nothing is removed from the book.

## 4. Screen lock and remote use
Allow background battery usage for both OpenReader Remote and Tailscale. On Samsung, add them to Never sleeping apps in battery/background usage settings. Use Allow background playback in **Options** to check Android battery optimization exemption. Lock the screen and verify continued playback; lock-screen reliability is still under active development. Verify mobile data works with Wi-Fi off and Tailscale connected.

The PC must remain awake. Monitor power-off alone is fine, but sleep, shutdown, or a reboot stops the current setup. Fully unattended startup/recovery is not yet implemented.

## Disable and revoke
Stop the bridge and run `tailscale serve --https=443 off` (or **Disable Private Connection.cmd**). Revoke the OpenReader connected app in its settings. Before rotating a pairing key, update the PC bridge and Android app to 2.72 or newer and open Options on the phone online using the original pairing. This records the authenticated PC identity. To invalidate a phone's pairing key, stop playback, run `python bridge.py rotate`, restart the bridge if necessary and re-enter the new key on authorized phones. Choose Same PC only after verifying the saved identity. If the identity is unknown/mismatched, keep the old connection or pair separately; the app never moves or deletes existing audio during pairing changes.

## Saved audio and offline mode

With Android and PC bridge 2.44 or later, the phone automatically retains streamed segments with matching text and available word timing in private app storage. In Options > Saved audio & storage, manage the default 1 GB limit, turn automatic saving on/off, or clear saved data. When full, the app stops saving new audio rather than evicting old audio. Use the Offline mode switch directly in Options while listening. The current audio and buffers continue; if a download is running, the app offers to pause only the transfer first. Switching back online automatically resumes downloads paused by Offline mode and resumes PC streaming when the next unsaved sentence is needed. A manual pause stays paused. If the PC temporarily disconnects, an active download waits with increasing retry delays and resumes from saved progress. Open Library to pick a locally saved book, then Chapters or Read along to select a saved position. Offline mode stops at missing audio and does not access the PC. With bridge 2.46 or newer, switch online and open Options > Download chapters or book to select a chapter or the entire selected book. Confirm the storage estimate and start the download. Chapter-only downloads wait for playback to pause. With bridge 2.47 or newer, whole-book downloads use an independent OpenReader export render while phone playback continues; completed chapters are transferred losslessly into the same local segment storage. Enable Auto-download whole book in Saved audio to automatically initiate this when starting online playback. It is off by default. Pausing transfer leaves PC rendering running. Rendering and downloading may use substantial PC resources, data and storage; use Wi-Fi and set a reasonable storage budget. Partially saved sentences remain available; use Resume last download or reselect the range. The foreground notification shows progress and offers Pause. Use Wi-Fi for large downloads. Storage location allows internal or available removable SD-card app-specific directories; switching does not move previously saved files. Switch back to access them. The limit can be raised up to 128 GB if sufficient storage is available. To continue streaming, disable Offline mode. Changing the voice or document render identity cannot reuse mismatched audio. Locally stored recordings remain on the device and are removed if the app is uninstalled.

Tap the download icon on a Library row to download or resume a whole book without opening it. The percentage counts verified saved audio, and the stored phone icon appears only when the full render is saved. Use Queue books to select multiple downloads; they run sequentially. An unpaused queue attempts to recover after an app update, while an explicitly paused queue stays paused. A completed book's stored icon offers Verify / repair when online to recheck cached audio and fetch only missing or damaged segments.

Hold a book in Library and choose Manage saved audio to manage its saved versions and storage. Confirmed removal deletes only the selected book/voice files at the current storage location, keeping reading progress, bookmarks, other books, and PC originals. Library pagination and PC search require bridge 2.55 or later.

## Library folders

Tap **Manage** at the top of Library to create a phone-only virtual folder, select books to move, and, inside a folder, add books, rename or remove the folder. The searchable selection list supports Select shown and Clear selection; chosen books remain selected when you change the search. Hold a book to move it to a folder or manage its saved audio. Hold a folder for its management actions. Books are naturally sorted inside folders (Part 2 before Part 10), and the last opened folder is remembered across app restarts and updates. Root search finds books across folders; folder search filters that folder. Removing a folder returns its books to the main Library and never deletes audio, bookmarks, reading positions or PC originals. Folder membership is independent of internal/SD storage and available offline; offline views show only books available on the selected storage location. No bridge update is required.
