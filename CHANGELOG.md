# Changelog

## 2.86 (development preview)
- PC bridge update status now tolerates Windows manager file replacement races and distinguishes temporarily unreadable state from a missing manager. The phone retries read-only status briefly before reporting the manager unavailable, and never repeats an uncertain update request. Update the PC bridge to 2.86; no Windows manager reinstall is required.

## 2.85 (development preview)
- Speed up downloaded-book playback and Read-along. Verified local audio text avoids redundant saved-page file probes; Read-along uses a smaller initial window from the exact selected render before contacting the PC. Local audio preloading can overlap auto-skip text lookup without bypassing the skip decision. Partial/legacy downloads retain offline text fallback and normal continuous pagination. No PC bridge update required (2.84).

## 2.84 (development preview)
- Selective refresh supports the fork's new contextual dialogue No. pronunciation rule and source-timing repair, alongside the earlier apostrophe rule. Correction cache revisions remain separate, with old verified audio retained until replacements are ready. Compatible with both v1 and v2 Desktop previews; update Android and PC bridge before switching Desktop.

## 2.83 (development preview)
- Optional PC Desktop auto-reopen on active phone downloads, refresh or streaming. Windows tray manager 2.10 lets you choose the executable (including a fork) or disable recovery. Passive status polls never start Desktop, and duplicate launches or repeated crash loops are guarded. Requires PC bridge 2.83 and the optional new manager for configuring the policy.

## 2.82 (development preview)
- Background downloads stay connected while a PC render or chapter export is genuinely queued. Active renders still time out if progress stops. The phone displays the queue wait and records safe, specific stall diagnostics. Update the PC bridge to 2.82 for this fix.

## 2.81 (development preview)
- Existing enabled note-label rules can skip a complete, explicitly bracketed multi-sentence note across adjacent sentences. A bounded lookahead verifies the closing bracket; unclear boundaries and trailing story text are preserved. PC bridge v2.77 remains sufficient.

## 2.80 (development preview)
- Selective pronunciation refresh can run while listening to the same book. The active sentence, lookahead and in-flight playback loads are deferred, other affected clips are corrected first, and the queue automatically revisits deferred clips when playback advances or parks. Existing decoder bytes, timing, reading progress and pause/resume remain intact. No PC bridge update required (2.77).

## 2.79 (development preview)
- Compatible PC forks automatically check pronunciation before normal downloads, and prepare corrected PC clips only for affected missing sentences in the requested range. Existing phone audio and reading progress are not modified; use Refresh affected audio for already-saved clips. Older PC/official Desktop builds fall back to ordinary downloads. No PC bridge update required.
- Recheck cancellation and current-book playback before saving the final explicit refresh correction and completing the queue.

## 2.78 (development preview)
- Selective pronunciation refresh runs in the existing persistent background download queue, with scan and correction percentages, foreground notifications, pause/resume and batch scheduling. Existing PC bridge 2.77 is sufficient; reading other books remains available.

## 2.77 (development preview)
- Optional selective pronunciation refresh for local English Kokoro on compatible Desktop builds. Scan selected books for affected sentences, regenerate only those clips and retain existing good phone audio and the original Desktop library. Requires PC bridge 2.77 and a compatible Desktop fork or future upstream version.
- Test bridge mode uses isolated pairing, state and loopback port 8771. Correction requests have explicit timeouts and retryable errors; no change to ordinary playback timeouts.

## 2.76 (development preview)
- Swipe left on Player to open Options, or right on Options to return to Player. Only the main screens support this gesture; Read-along, Remote, vertical scrolling, sliders and system back gestures are unchanged.
- Restore current-book focus when opening Library: select the book's virtual folder (or root if unfiled), scroll to the current book, and avoid snapping away during storage status updates. Explicit folder browsing and search remain independent. No PC bridge update required.

## 2.75 (development preview)
- Open already saved audio directly at the intended sentence, even in online mode, without waiting for the PC to prepare the book. Verify the starting audio record instead of enumerating the entire book, stop background library verification when closing the Library, and use smaller local preview/skip-text windows. Missing or damaged starting audio uses normal PC preparation; explicit offline mode stays local. No bridge update required.

## 2.74 (development preview)
- Launch updates in the Android system installer's own task, rather than the reader task. Manual installation of the same v2.73 APK successfully opened the reader, isolating the issue to the in-app installer flow. The playback checkpoint, verified APK and explicit package install confirmation are unchanged. This behavior applies to updates initiated from v2.74 onward. Physical test of the next in-app update pending. No bridge update required.

## 2.73 (development preview)
- Android launcher compatibility attempt for the installer Open button: use the default launcher activity mode and defer release notes/initial settings until the reader window has focus. The existing launcher component and saved data stay unchanged. Minimal diagnostic entries record activity creation, resume, intent delivery and window focus to distinguish a system launch failure from an app startup issue. No bridge update required; physical installer test pending.

## 2.72 (development preview)
- Finish a book in sleep mode without remaining stuck at minimum brightness or a reduced speed. Saved Library scans and offline/floating text reads avoid the shared playback cache lock; new records store an independently verified text header while existing saved audio remains readable. Library completion summaries expire and are rechecked to detect later file damage.
- When changing a pairing key or PC address, explicitly choose whether it is the same PC and keep its existing saved audio/queue after verifying its known persistent bridge identity, or keep separate storage. For older bridges, update to 2.72 and open Options online before changing credentials to establish the identity. No files are moved or deleted. The PC bridge now bounds concurrent connections and times out inactive sockets. Update the PC bridge to 2.72 for that hardening. Added synthetic regression CI without signing credentials.

## 2.71 (development preview)
- Clarify the optional sleep speed setting: subtract 0.2 from the selected speed, not a multiplier. Playback behavior is unchanged.

## 2.70 (development preview)
- Optional sleep-mode slowdown: Zzz reduces the selected normal playback speed by 0.2x (minimum 0.5x), shows the effective rate, and restores normal speed on exit. Long-press Zzz to disable the slowdown; it is enabled by default. Normal speed is preserved and the sleep countdown/brightness behavior is unchanged. No bridge update required.

## 2.69 (development preview)
- Zzz sleep mode uses the readerÃ¢â‚¬â„¢s minimum usable window brightness while enabled (1% request, device-adjusted), then restores the selected normal brightness or system default when disabled. Saved appearance and global system brightness are unchanged. No new permission or bridge update required.

## 2.68 (development preview)
- Persist verified Library audio coverage per paired PC, storage volume, book and render across app restarts and APK updates. Unchanged render directories reuse a compact private index rather than reopening and hashing every sentence; changed or unknown books are checked progressively. Actual audio playback and explicit Verify / repair still validate the records. The first update with this index requires a one-time scan. No bridge update required.

## 2.67 (development preview)
- Sleep timer duration picker now steps through 5, 10, 15, Ã¢â‚¬Â¦ 120 minutes. Existing unusual saved durations are rounded to the closest five-minute value. No playback behavior or bridge change.

## 2.66 (development preview)
- Replace Sleep on screen lock with a small Zzz button in Player and Read along. Tap to toggle sleep mode; hold to choose 1Ã¢â‚¬â€œ120 minutes. Audio continues while the screen is off until the countdown expires. Unlocking resets the countdown and resumes only timer-paused playback. Manual pause suspends auto-resume, and Keep screen on is temporarily bypassed while Zzz is enabled. No new permission or bridge update required.

## 2.65 (development preview)
- Two optional screen modes in Options: Keep screen on while the player, reader or floating reader is visible; or Sleep on screen lock using AndroidÃ¢â‚¬â„¢s normal screen timeout. Lock-paused narration resumes only after unlock, not on screen-on while the keyguard is still showing. Manual pauses, stops, seeks, changes of book or lost audio focus cancel auto-resume. No bridge update or new permission required.

## 2.64 (development preview)
- Optional floating Read along: live sentence and spoken-word highlighting over other apps, adjustable translucent background, drag to move, hold to return to the full reader, pause/resume and close controls. Uses existing phone playback and saved text, hides on the lock screen, and does not inspect other apps. No bridge update required.

## 2.63 (development preview)
- Download queues wait through temporary PC outages with progressively slower retries rather than pausing after eight quick HTTP errors. Restarted sessions reconnect and reuse verified saved audio; permanent render, authorization and storage errors retain bounded or terminal handling. Switching Offline mode ON remembers a download paused by that switch, and switching OFF resumes it automatically. User-paused downloads stay paused. No bridge update required.

## 2.62 (development preview)
- Offline mode is a direct themed ON/OFF switch in Options, instead of a nested menu. Switch while listening: the current decoder, buffered audio, speed, word timing and reading position stay intact. Returning online reuses saved audio and connects to the PC at the first missing sentence. Active downloads still require pausing the transfer, but playback does not have to pause. No bridge update required.

## 2.61 (development preview)
- When the PC connection is unavailable, Library opens the saved books instead of showing an HTTPS error. Phone playback falls back to saved audio automatically, including after a lost heartbeat, and tries the PC again at the first unsaved sentence. Explicit Offline mode still never connects to the PC. Your queued downloads and listening mode are not changed by temporary fallback.
- Offline mode has explicit ON/OFF wording and a visible switch in Options. Old online requests cannot display stale errors after a mode change; offline Library work does not wait behind those requests. Missing saved information has a local-storage explanation, and switching modes can pause playback without losing its position. No bridge update required.

## 2.60 (development preview)
- Queued downloads retry transient connection failures and the temporary OpenReader book-preparing response when advancing to the next book. Explicit pause, invalid render identity and permanent errors are still respected. Download start, retries, completed counts and queue handoffs now appear in Playback diagnostics without book names or connection secrets.
- Library immediately reuses last verified saved-audio status in the current app process; new or invalidated entries show a neutral checking icon until verified. The visible books are checked first and refreshed progressively instead of waiting for the whole library. No bridge update required.

## 2.59 (development preview)
- Phone-only Library folders: create, rename, delete organizational folders, assign single books or searchable multi-book selections, and move books back to the main Library. The last folder is remembered across restarts and updates. Parts are naturally sorted in each folder, with root search across all books and per-folder search. Folder changes never move or delete books, audio, reading positions, bookmarks or download queues. No bridge update required.

## 2.58 (development preview)
- The Library card style now carries through chapters, bookmarks, voice, skip-rule, download, storage, desktop Remote and appearance selection lists. Separate rounded rows use the chosen theme, with clear selected states and native radio/check controls; existing selection and queue ordering remain intact. No bridge update required.

## 2.57 (development preview)
- Library styling now matches the documentation preview: individual rounded book cards, inset search field, clear current-book highlight and centered download/queue indicators. Long titles remain readable and all selection, read progress, storage management, search and download behavior is preserved. No bridge update required.

## 2.56 (development preview)
- New adaptive book-and-audio launcher icon with a teal background, high-contrast waveform and Android themed-icon support. Fits the launcher's chosen icon shape; no bridge update required.

## 2.55 (development preview)
- Library supports paginated PC books and search, separate phone reading and verified download progress, and explicit storage management per saved book or voice version. Older saved renders stay until explicitly removed. Hold a book or use its stored icon to manage space; removal preserves reading progress, bookmarks and PC originals.
- Rename and delete local phone bookmarks with confirmation; desktop bookmarks remain read-only and offline uses phone bookmarks only.
- Finished books retain their completion state, offer a next-book action and suggest an unambiguous numbered next part if present. Desktop Remote matches the compact Player style and landscape layout, with a single contextual play/pause button and no PC calls in offline mode.
- Update the bridge to v2.55 for paginated Library and PC search. Previous v2.54 reliability protections remain included.

## 2.54 (development preview)
- Background transfers hold a short renewable lease so bridge upgrades and same-book voice changes wait until transfers are idle. Expired phone transfers release only local relay state, leaving OpenReader rendering intact.
- Completed but incomplete or malformed exports report an actionable error. A watchdog detects genuine no-progress rendering and chapter assembly without penalizing jobs whose progress advances.
- Enabling Offline mode offers to pause an active download, waits for it to stop, and keeps saved audio and queue entries. PC Remote and bridge updates are unavailable offline; voice changes and pairing changes respect active transfers. The tray manager and phone update dialog explain download conflicts. Update the PC bridge to v2.54 for server-side guards.

## 2.53 (development preview)
- Offline playback retains real reading checkpoints even beside gaps in saved audio; newly saved books start at the first available actual chapter rather than treating the intro as a saved position.
- Library saved percentages count checksum-verified audio, not just filenames. Explicit repeat downloads verify completion markers and repair damaged records in place while reusing valid audio. Temporary offline decoder failures no longer delete valid saved records. No bridge update required.

## 2.52 (development preview)
- Active book downloads and unpaused queues attempt automatic recovery after an APK update, reusing already stored sentences and the current PC render. If Android blocks background startup, opening the app retries recovery. Explicitly paused queues stay paused. No bridge update required.

## 2.51 (development preview)
- The current-sentence preview now scrolls within its fixed-height card as the highlighted word reaches later lines. Each new sentence starts at the top; rotation, seeks and pauses use the actual audio position. Portrait and landscape both supported. No bridge update required.

## 2.50 (development preview)
- The landscape Player uses a compact two-column layout: book, current sentence and progress on the left, playback, speed and library shortcuts on the right. Portrait retains its existing layout. Rotation keeps the same playback state.
- The current sentence card highlights the spoken word using exact audio timing whenever Word highlight is enabled, in both orientations. No PC bridge update required.

## 2.49 (development preview)
- Library > Queue books allows multi-selecting books to render and download in selection order, one whole book at a time. Queue state is stored per paired PC and destination and survives closing or updating the app. Existing downloads and saved audio are reused; the queue pauses on errors, storage limits or user pause, with resume and removal controls. No PC bridge update required.

## 2.48 (development preview)
- Library now offers a separate download icon on every book, a live percentage of its locally stored audio, and a stored-phone icon when all its sentences are saved. Download or resume a whole book without opening it or interrupting the current book; tap active progress for details and Pause. Coverage is scoped to the selected storage location and cached book/voice render.

## 2.47 (development preview)
- Full-book downloads run an independent OpenReader audiobook render while normal phone playback continues. Complete export chapters are split losslessly at verified exact MP3 frame boundaries with canonical word timing and stored in the same private phone cache. Pause transfer without cancelling PC rendering; resume reuses saved audio.
- Opt in to automatic whole-book rendering and downloading when starting online playback in Options > Saved audio & offline mode. No automatic download is enabled by default; one active transfer at a time, storage limits still apply. Chapter-only downloads remain separate, bounded playback-session downloads.
- PC bridge update popup automatically checks once when opened; Install appears only for a freshly confirmed newer update, otherwise Done. No automatic installation. PC bridge 2.47 required for concurrent full-book downloads.

## 2.46 (development preview)
- Download the current chapter, any selected chapter or the whole selected book in Options, with approximate storage estimates, a foreground progress notification and pause/resume. Existing saved segments are reused; a partial download stays available. Playback takes priority over downloads, which wait for playback to pause rather than replacing its session.
- Select internal or removable SD-card app-specific storage, with limits up to 128 GB. Previously saved audio remains at its original location and can be accessed by switching back. Offline mode starts at an available saved sentence when the previous position is not saved. Bridge 2.46 required for explicit downloads.

## 2.45 (development preview)
- The PC bridge update popup now changes Install to an enabled Done button once the manager confirms completion. Tapping Done closes the popup; an unconfirmed or failed installation never appears completed.

## 2.44 (development preview)
- Store successfully streamed audio, its matching text and optional word timing on the phone, partitioned by PC, book and render identity. Default 1 GB storage budget, adjustable in Options > Saved audio & offline mode. At the limit saving stops rather than deleting existing audio. Clear stored audio only on request.
- Offline mode opens the saved library, cached chapter lists and text, and plays saved segments without connecting to the PC. Stops at missing audio. Explicit whole-book or chapter download is not part of this release; PC bridge 2.44 is required for new saves.

## 2.43 (development preview)
- Center each icon-and-label group vertically in the Library, Chapters, Bookmarks, Player, Remote and Options buttons, with equal top/bottom spacing. Keep existing colors, labels, touch targets and playback controls.

## 2.42 (development preview)
- Connect the player refresh loop to the live sentence preview so it follows the actual current audio sentence. Opening Library now highlights and scrolls to the selected book, matching the chapter picker; selecting the current book leaves playback running.

## 2.41 (development preview)
- Redesigned phone player: clean title, current-sentence preview with Read along, progress bar, circular play/pause, compact speed adjustment, high-contrast theme-aware icons, flat navigation and overflow menu. Preview follows the audible sentence with a bounded background text cache; playback remains independent.

## 2.40 (development preview)
- Crisp RSVP word colors: neutral white/black, signal yellow, electric cyan and bright green, plus independent focus-letter colors and optional pure black/white word backgrounds. Bold focus letter with colored guide marks, readable contrast across all themes and live preview. Existing scrolling reader colors remain unchanged.

## 2.39 (development preview)
- In silent RSVP, replace previous/next sentence controls with minus/plus buttons for 25 WPM speed changes; tap the WPM display for direct speed selection. Read along and audiobook transport remain unchanged.
- Separate Options > RSVP text appearance: adjustable 24-72 sp size, reading color and intensity, with a live focus-point preview and independent saved preferences. Preserve the existing RSVP look on migration.

## 2.38 (development preview)
- Fix Read along failing to open on Android due to an unsupported desktop-Java regex flag in RSVP initialization. Use a Unicode code-point word splitter and initialize the optional RSVP view only on entry; normal audio and saved progress are unchanged.

## 2.37 (development preview)
- Silent RSVP mode in Read along, with a fixed recognition point, theme-aware reading text, adjustable 150-1200 WPM, pause/resume, previous/next sentence and shared chapters/bookmarks. Stop audio when entering RSVP, retain the current word when timing is available and save private per-PC/book progress locally. Returning to Read along/audio keeps the current sentence; audio starts at that sentence, so no unread words are skipped. Existing auto-skip rules apply. No bridge update required.

## 2.36 (development preview)
- Four softer themes (Candlelight amber, Forest moss, Dusty rose and Soft slate), including matching native dialogs. Choose one of seven reading text colors independently and adjust text intensity with a live preview and a readable contrast floor. Saved preferences survive updates; default appearance and playback stay unchanged.

## 2.35 (development preview)
- Refine spoken-word highlighting with a softly theme-tinted active sentence, subtle outline and rounded accent-colored word marker, instead of a harsh inverted rectangle. Word text stays legible, with no change to wrapping or timing. The Appearance preview shows the same style.

## 2.34 (development preview)
- Optional Highlight spoken word switch in Appearance. Real Kokoro word timings accompany each exact numbered audio segment; the phone uses current decoder media position at any playback speed, including pause/resume and skipping. Missing, invalid or mismatched timing data falls back to sentence highlighting without blocking audio.
- Requires PC bridge v2.34 for word timings; older bridges still play normally. Windows manager 2.3 includes the updated bridge for fresh installs.
- Long-press standalone decorative separators, such as ...... or ***, to suggest the opt-in #separator auto-skip rule. Normal sentences and numeric text remain unchanged.

## 2.33 (development preview)
- Continuous read-along scrolling loads earlier and later text automatically near the edges, with a bounded 400-sentence cache and deduplicated pages. Keep the visible sentence and scroll offset as new text arrives; the Earlier/Later buttons are removed. Following audio still jumps to the actual audible sentence, and manual browsing never moves playback until a sentence is tapped.

## 2.32 (development preview)
- Give the reading area a small gap above its navigation buttons and a subtle theme-matched bottom fade only when text continues below the viewport. The fade does not intercept scrolling or text taps.
- Replace Previous, Play/Pause and Next labels with theme-colored media-control icons in Player, Read along and Remote. Accessible descriptions and long-press tooltips identify each action.

## 2.31 (development preview)
- Choose Natural scrolling or Current sentence at top in Options > Appearance, or long-press the Following audio/Browse text button in Read along. Top mode pins the current audible sentence to the top, leaves upcoming text below, and allows manual browsing normally. The preference is saved; rotation and returning to the app use the selected mode.

## 2.30 (development preview)
- Options > Appearance now includes an app-only brightness slider (1Ã¢â‚¬â€œ100%) with live preview and System default. Brightness applies to the app and Read along without changing Android system brightness or restarting playback.
- Keep playing while an app update downloads. After verification, save the actual listening sentence locally, pause playback and open the installer automatically. The checkpoint is scoped to the updated app version, paired PC and book.

## 2.29 (development preview)
- Options > Appearance: five coordinated themes (original mint, midnight blue, dusk violet, warm paper and OLED charcoal), rounded or subtle corners, and adjustable read-along text size with a live preview and default reset. Themes include native dialogs, player, remote and reader. Appearance changes preserve the current book without restarting audio playback.
- Remove the full filename header from Read along in portrait and landscape to maximize reading space. The sentence position remains visible.

## 2.28 (development preview)
- Launch the phone player directly from the existing launcher component and media notification instead of forwarding through a temporary activity. Intended to fix Android installer Open after updating; existing player preferences are preserved.

## 2.27 (development preview)
- Tap the Now listening book card to open Read along at the current position. The existing Read along button remains available.

## 2.26 (development preview)
- Auto-skip standalone numbered markers such as #123: long-press one to suggest the reusable #number rule, or add it manually in Options. Other text and chapter titles remain unchanged.

## 2.25 (development preview)
- Improve contrast of the playback speed +/- buttons and inactive bottom tabs; remove native elevation shadows from app controls while preserving tap feedback.

## 2.24 (development preview)
- Add bookmark is now inside the Bookmarks popup, including when there are no saved bookmarks. Chapters and Bookmarks are available directly in the read-along screen.
- The chapter picker scrolls to the chapter containing the current playback sentence and highlights it. Selecting a chapter or bookmark returns read-along to the selected playback position.

## 2.23 (development preview)
- Windows manager 2.2 (separate manager-only release): Start bridge offers a confirmed migration from the verified old v2.18 wizard after phone playback becomes idle, rather than asking users to stop it manually. Unrecognized listeners are never stopped.
- Fix a possible playback stall: the PC bridge now reads exactly the audio frames of the requested sentence rather than waiting for bytes from the next sentence. Validated with synthetic boundary tests and newly generated local Kokoro audio.
- The Windows manager offers a permission-aware authorization popup on startup and after bridge updates only when a required grant is missing. Authorize now opens the explicit OpenReader consent page; Later preserves existing playback and suppresses repeated prompts for the same missing permissions.
- Android What's New, Changelog and Options show authorization warnings when needed. The manager upgrade itself leaves the running bridge untouched.

## 2.22 (development preview)
- In-app changelog under Options, with release notes and PC bridge requirements shown after an app update.
- Windows setup now includes a persistent tray bridge manager, preserving private connection credentials and existing reading positions. New managed installations can use phone-initiated signed GitHub bridge updates, with idle-only maintenance and rollback.
- Select a local Kokoro narration voice per book on the phone. The official document voice endpoint requires an explicitly renewed documents:write grant; existing playback authorization still works.
- Existing installations need a one-time migration to the manager before PC bridge updates are available. APK updates remain independent of the PC.

## 2.21 (development preview)
- Consistent dark rounded dialogs with mint actions throughout the app, while preserving native accessible dialog controls.
- Long-press read-along text to confirm an editable, literal sentence-start auto-skip rule, such as TL note: or Editor:.
- Rules are private and work across books during phone playback, even when the screen is locked. Manage, disable or delete rules in Options. Missing text does not cause a silent skip or indefinite playback stall.
- Matched text remains visible with strikethrough; rules match individual sentence segments, not unlabeled continuation sentences.

## 2.20 (development preview)
- Phone-first navigation: Player, Remote and Options tabs, with one play/pause button and compact speed controls.
- Move connection, narration volume, background playback, updates and diagnostics to Options. Keep secondary resume/stop actions in a playback menu.
- Remember the last phone-selected book across launches; switching tabs leaves playback running.

## 2.19 (development preview)
- Start new books at their first actual chapter instead of introductory pages or volume covers, while retaining saved phone positions and later desktop positions.

## 2.18 (development preview)
- Download the signed Android APK from GitHub Releases. Update checks and downloads no longer require a paired PC or Tailscale.
- Existing private-bridge updates can install this transition release without uninstalling.

## 2.17 (development preview)
- Read-along sentence taps and Next reuse the same four-segment lookahead for buffered forward seeks.

## 2.16
- Clear log button in playback diagnostics; automatic rolling retention keeps recent complete log entries within 12,000 characters.

## 2.15
- Buffer up to four upcoming numbered audio segments and reuse them when skipping forward.
- Recover stalled audio downloads and decoder preparation independently, with explicit timeout diagnostics.

## 2.14
- Automatically resume when Android restores temporary audio focus, retaining buffered audio.
- Manual pause, stop and permanent audio focus loss cancel automatic resume; explicit Resume controls.

## 2.13
- Default narration boost +12 dB (preserves previously saved selections); slider spans 0 to +18 dB.

## 2.12
- Show the installed version on the update button and shorten the update-check timeout.
- First test release for the phone-initiated updater.

## 2.11
- Phone-initiated private update checks, verified downloads and Android install confirmation.
- Explicit signed APK publishing from a clean synchronized Git revision; no GitHub credentials on phone.

## 2.10
- User-controlled Android background battery exemption shortcut and current exemption state.
- Shorter heartbeat timeout and logging of extended audio-buffer waits and service lifecycle.

## 2.9
- Automatic recovery when the native audio decoder stops progressing.
- Retry missing audio segments, and local playback diagnostics.

## 2.8
- CPU and Wi-Fi locks during active playback and buffering, released on pause/stop.

## 2.7
- Landscape read-along layout, preserving the reader across rotation.

## 2.5Ã¢â‚¬â€œ2.6
- Independently numbered MP3 segments and audible-segment read-along alignment.
- Keep the paused native decoder and buffered audio; reconnect in the background.

## 2.0Ã¢â‚¬â€œ2.4
- Direct phone audio streaming, foreground notification controls, pause/resume checkpointing, app-specific volume boost, read-along, local bookmarks, speed-aware synchronization.

## 1.x
- Initial private Android remote for desktop playback and library navigation.