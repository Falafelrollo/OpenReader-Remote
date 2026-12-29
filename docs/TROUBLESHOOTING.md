# Troubleshooting

| Symptom | Check |
| --- | --- |
| Cannot connect | OpenReader and the bridge are running, Tailscale is connected on both devices, and the URL is the private HTTPS Serve address ending in .ts.net. |
| Invalid pairing key | Open Show Pairing Key.cmd on the PC; re-enter it on the phone. Never include the key in screenshots. |
| Authorization expired | Run Setup OpenReader Remote.cmd again and approve the connected app. |
| No audio | Select a supported local Kokoro voice in OpenReader and use the Player tab. Desktop remote playback is a separate mode. |
| Playback stalls when locked | Check background battery usage for both the companion and Tailscale. Use Allow background playback to open Android battery exemption settings; also allow Tailscale. The player attempts automatic recovery; open Playback diagnostics in Options and copy the log if the issue persists. |
| Bridge updates unavailable | Run the new Windows manager and let it own the bridge. Pause phone playback and active downloads while installing. The manager never kills a manually started or foreign bridge. |
| Cannot change voice | Renew authorization in the Windows manager to grant document-write permission. Only available local Kokoro voices are allowed. |
| Update will not install | Verify identical package name and signing certificate. Do not uninstall before considering that saved settings, bookmarks and local audio may be lost. |
| Installer Open button does not launch | Open OpenReader Remote from its normal app icon without uninstalling. Note whether the icon launches correctly, Android version and app version. |
| Audio missing after changing pairing | If rotating keys or changing the PC address, record its authenticated identity by updating the bridge to 2.72 and opening Options online before switching. Select Same PC only after it verifies. Different PC deliberately uses separate storage; older files are not deleted. |
| Offline playback stops at a sentence | That audio segment is missing or damaged. Switch online, resume the download or play the sentence again. The saved position is retained. |
| Download stops or storage is full | Check available space and the app's storage limit under Saved audio & storage. Temporary connection outages retry automatically; after a deliberate pause or storage error, resume the queued book when ready. Verified saved audio is reused. |
| PC is unavailable after restart | Keep the PC awake and reopen OpenReader and the bridge; automatic unattended boot is not yet implemented. |

When reporting problems, include app/Android/OpenReader versions, playback speed, Wi-Fi or cellular, whether the screen was locked, and visible error messages or the diagnostics log. Remove any personal addresses, book titles, private text or other identifying details before sharing. Do not share pairing keys, OAuth tokens, signed audio URLs or signing material.