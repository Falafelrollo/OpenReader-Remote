# Build and test

The Windows build currently uses a portable JDK 17, Android SDK platform 35 and Android build-tools 35.0.0. Python 3.10+ is required; the bridge has no third-party Python dependencies.

From PowerShell inside the checkout:
```powershell
py -3 prepare_toolchain.py
py -3 build_apk.py
py -3 -m unittest -v test_bridge test_phone_stream test_update_channel test_bridge_management test_background_audit test_library_pagination
py -3 run_android_tests.py
```
If your system uses python rather than py, substitute python for py -3.

The toolchain preparation script downloads JDK/Android SDK packages from the vendor sites and checks published checksums. Review downloads and applicable SDK terms before using them. The generated APK is named OpenReader Remote.apk in the repository root. It contains the project license and notice in META-INF. The build compiles Java, creates DEX, aligns and signs the result and verifies the signature.

The first build creates a local signing key and password under %LOCALAPPDATA%/OpenReaderRemote/signing. Keep that folder secure and back it up separately if you intend to install future updates over the same package. It must never be published. Different machines generating new signing keys cannot update one another's builds without re-signing with the same key.

The read-only GitHub Actions regression workflow runs automatically on branch pushes, pull requests and manual dispatch:

- Python bridge regression discovery and pure JVM tests on Linux (Python 3.10, 3.13, 3.14) and Windows (Python 3.13, the bundled bridge version), with JDK 17.
- Windows x64 setup compilation and isolated EXE self-tests, followed by separate clean-install, legacy v2.18 migration, and published v2.72 mismatched-installer repair fixtures on **fresh GitHub-hosted Windows runners only**.
- A complete Android APK build with the checksum-verified SDK/JDK and a newly generated, disposable CI signing key in the runner's temporary directory. The APK signature and package structure are verified; neither APK nor key is uploaded.

All jobs use read-only repository permissions and do not publish releases, access the maintainer's signing keys, configure a live PC, or read real books. They do not prove physical-device compatibility.

The Python tests exercise authorization/dispatch and numbered MP3 segmentation with synthetic delayed-tail, short-read, malformed-header, final-range and frame-rounding tests. They do not prove compatibility with a physical phone, Windows power transitions or every network condition. For physical testing, use a small authorized text file: playback, pause/resume, previous/next, speed, volume, read-along, bookmarks, screen rotation, screen lock and Wi-Fi-to-mobile-data transitions.

The SDK/JDK, compiled classes, installer downloads, signing material, APKs and test media are not checked in.

## Publish an in-app update

Increment versionCode and versionName in android/AndroidManifest.xml, run tests, and commit and synchronize the Git checkout. After verifying origin/main on GitHub, run:

```powershell
py -3 publish_update.py
```

Upload **both** generated files from android/build/release (OpenReader-Remote.apk and update.json) to a GitHub Release tagged v<versionName>, e.g. v2.18. Set it as latest. The manifest contains the package, version, byte length, hash and Git revision of the signed APK. Never upload the signing key, password or local user data. The release tag must match the built revision; do not replace a published APK at the same version.

A phone checks for a newer version when opening the player and can manually check for updates. No pairing, PC connection or GitHub token is required. Android requires the user's confirmation to install, and may first ask to allow installs from this source. Updates cannot downgrade the app or replace it with an APK signed by a different key.

For the one-time transition from v2.17's private bridge updater, run publish_update.py with --legacy-bridge. Older phones can install the transition release through their existing paired PC, and subsequent updates come from GitHub.

## Windows bridge setup and tray manager

Build on Windows x64 with .NET Framework 4.x and Python 3.10+:

```powershell
py -3 build_windows_setup.py --self-test
```

The builder generates the C# bridge version/code constants directly from the exact Python source bytes bundled into the EXE, so installer metadata cannot drift. The script downloads the official Python 3.13.16 64-bit embeddable ZIP, verifies its published SHA-256, bundles the three bridge modules, the project LICENSE and NOTICE, and the runtime (including its separate license), and compiles the WinForms manager and setup launcher, with the public bridge release signing certificate pinned. The self-test extracts into a temporary directory, generates isolated credentials, verifies the extracted runtime's version/code against its markers, tests authenticated loopback health and checks Tailscale route conflict handling using synthetic configuration. It does not configure the actual PC, modify existing credentials, authorize a real account or exercise a physical phone.

Output: android/build/windows-setup/OpenReader-Remote-Setup.exe. Upload the EXE and its SHA-256 to the project release when ready. The EXE does not contain private signing keys, OAuth tokens, pairing keys, book files, personal data or a fixed Tailscale hostname. The Android APK remains signed with its existing key. Windows EXE is unsigned.

## Publish an official bridge update

Increment BRIDGE_VERSION and BRIDGE_VERSION_CODE in bridge.py for an actual bridge change; use the corresponding Android release version when publishing a combined release. Commit and synchronize the source, then on the maintainer's Windows machine:

```powershell
py -3 publish_bridge_update.py
```

This creates OpenReader-Bridge.zip, bridge-channel.json, LICENSE and NOTICE under android/build/release. The ZIP contains only the three bridge source files. The channel file encloses a SHA-256 RSA-signed manifest specifying version, code, byte length, hash and matching release tag. The script signs using the existing local signing certificate, which must match the public certificate pinned in the manager. Do not copy the private key to GitHub or the installer.

Upload OpenReader-Bridge.zip, LICENSE and NOTICE to the matching v<version> release along with the APK and Windows setup EXE/checksum when applicable. The bridge ZIP deliberately retains its strict three-file layout for existing manager compatibility. Only after the versioned assets are verified, upload bridge-channel.json to the permanent bridge-channel release (not marked latest); replace that single envelope for subsequent bridge releases. The Android latest release remains separate. Never replace a versioned bridge ZIP after publication; bump the version instead. The manager rejects a modified or unsigned bundle and never executes arbitrary Git contents.

For manager-only releases, keep the current Android and bridge versions and publish the EXE/checksum on a separate tag (e.g. windows-manager-v2.2) with latest=false. Update the Getting started download link. Run windows/test_legacy_migration.ps1 and windows/test_setup_install.ps1 only on fresh disposable GitHub-hosted Windows runners; they refuse existing user state. The repair fixture starts from the exact checksum-pinned public v2.72 setup and tests preserved credentials, reading positions and a healthy replacement.
