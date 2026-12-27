# Installation and setup

## Recommended: Windows setup wizard

Download [OpenReader-Remote-Setup.exe](https://github.com/Falafelrollo/OpenReader-Remote/releases/download/v2.18/OpenReader-Remote-Setup.exe) for Windows 10/11 x64. It includes the official Python embeddable runtime; no Python or Git install is required. The executable is unsigned, so Windows may show a SmartScreen warning. Only run the version from the project release after verifying its checksum. Open the wizard and follow its five numbered steps. Install OpenReader Desktop and Tailscale from their official sites if missing. Approve the OpenReader connected app in your browser and approve Tailscale administrative access only to enable private Serve. If a conflicting HTTPS route or Funnel is configured, the wizard refuses to replace it. Copy the private URL and pairing key into the Android app. Both devices must be signed into the same Tailscale tailnet.

The wizard installs bridge files under your local Windows user profile, preserves previously saved credentials, and cannot stop a bridge that it did not start. If you choose **Start at sign-in**, the bridge starts automatically after your Windows user signs in; this does not launch OpenReader Desktop or recover before sign-in. Keep OpenReader and Tailscale running. Use **Disable startup** to remove only the wizard entry.

## Manual prerequisites (without the wizard)
- Windows PC with OpenReader Desktop installed and running, a local Kokoro voice downloaded, and at least one book you can play.
- Python 3.10+ installed on Windows. The bridge uses the Python standard library.
- Android 8 or later; secondary-device compatibility is not yet fully tested.
- Tailscale on both devices, connected to the same private tailnet.

## 1. Authorize the Windows bridge
Open the project folder. Double-click **Setup OpenReader Remote.cmd**, or run `python bridge.py authorize` from that folder. Approve the OpenReader Remote connected app in OpenReader. It requires reader read/control, document read, audio generation and offline access (refresh token). It does not need document write or administrator rights.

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
Download OpenReader-Remote.apk from [GitHub Releases](https://github.com/Falafelrollo/OpenReader-Remote/releases/latest), or build your own APK using the [build guide](BUILD.md). Transfer the signed APK to your phone and allow installation from the trusted file source if Android asks. Do not uninstall a compatible earlier build when updating: the package and signing certificate must match for an in-place update.

Open the app and enter the private HTTPS address and pairing key in Connection settings. Connect Tailscale on the phone and test the connection. In the default **Player** tab, choose a book, then tap **Play**. The **Remote** tab controls desktop playback separately. The narration is generated on the PC and plays on the phone. For app updates, open **Options** and tap **Check for app updates**. Downloads come directly from GitHub, without requiring the PC or Tailscale. Android asks before installing.

## Auto-skip comments
Long-press a sentence in **Read along** and confirm an editable prefix such as TL note: or Editor:. Rules match the start of a sentence, not mentions inside the text. Case, initial opening brackets, and whitespace around a colon are ignored. Rules apply across books on this phone, including locked-screen playback. Manage them under **Options > Auto-skip rules**. Unlabeled continuation sentences are not inferred to be comments. Nothing is removed from the book.

## 4. Screen lock and remote use
Allow background battery usage for both OpenReader Remote and Tailscale. On Samsung, add them to Never sleeping apps in battery/background usage settings. Use Allow background playback in **Options** to check Android battery optimization exemption. Lock the screen and verify continued playback; lock-screen reliability is still under active development. Verify mobile data works with Wi-Fi off and Tailscale connected.

The PC must remain awake. Monitor power-off alone is fine, but sleep, shutdown, or a reboot stops the current setup. Fully unattended startup/recovery is not yet implemented.

## Disable and revoke
Stop the bridge and run `tailscale serve --https=443 off` (or **Disable Private Connection.cmd**). Revoke the OpenReader connected app in its settings. To invalidate a phone's pairing key, stop playback, run `python bridge.py rotate`, restart the bridge if necessary and re-enter the new key on authorized phones.