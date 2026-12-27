# Build and test

The Windows build currently uses a portable JDK 17, Android SDK platform 35 and Android build-tools 35.0.0. Python 3.10+ is required; the bridge has no third-party Python dependencies.

From PowerShell inside the checkout:
```powershell
py -3 prepare_toolchain.py
py -3 build_apk.py
py -3 -m unittest -v test_bridge test_phone_stream
```
If your system uses python rather than py, substitute python for py -3.

The toolchain preparation script downloads JDK/Android SDK packages from the vendor sites and checks published checksums. Review downloads and applicable SDK terms before using them. The generated APK is named OpenReader Remote.apk in the repository root. The build compiles Java, creates DEX, aligns and signs the result and verifies the signature.

The first build creates a local signing key and password under %LOCALAPPDATA%/OpenReaderRemote/signing. Keep that folder secure and back it up separately if you intend to install future updates over the same package. It must never be published. Different machines generating new signing keys cannot update one another's builds without re-signing with the same key.

The Python tests exercise authorization/dispatch and numbered MP3 segmentation with synthetic data. They do not prove compatibility with a physical phone, Windows power transitions or every network condition. For physical testing, use a small authorized text file: playback, pause/resume, previous/next, speed, volume, read-along, bookmarks, screen rotation, screen lock and Wi-Fi-to-mobile-data transitions.

The SDK/JDK, compiled classes, installer downloads, signing material, APKs and test media are not checked in.

## Publish an in-app update

Increment versionCode and versionName in android/AndroidManifest.xml, run tests, and commit and synchronize the Git checkout. After verifying origin/main on GitHub, run:

\`\`\`powershell
py -3 publish_update.py
\`\`\`

Upload **both** generated files from android/build/release (OpenReader-Remote.apk and update.json) to a GitHub Release tagged v<versionName>, e.g. v2.18. Set it as latest. The manifest contains the package, version, byte length, hash and Git revision of the signed APK. Never upload the signing key, password or local user data. The release tag must match the built revision; do not replace a published APK at the same version.

A phone checks for a newer version when opening the player and can manually check for updates. No pairing, PC connection or GitHub token is required. Android requires the user's confirmation to install, and may first ask to allow installs from this source. Updates cannot downgrade the app or replace it with an APK signed by a different key.

For the one-time transition from v2.17's private bridge updater, run publish_update.py with --legacy-bridge. Older phones can install the transition release through their existing paired PC, and subsequent updates come from GitHub.
