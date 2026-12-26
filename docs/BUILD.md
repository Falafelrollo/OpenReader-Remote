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

Increment versionCode and versionName in android/AndroidManifest.xml, run tests, and commit and synchronize the private Git checkout. After verifying origin/main on GitHub, run:

```powershell
py -3 publish_update.py
```

The script rebuilds and signs a clean Git revision matching local origin/main, then atomically publishes its version, commit SHA, hash and APK in local private state. The bridge exposes these through its existing authenticated Tailscale HTTPS connection. No GitHub token, private user data or signing password is shipped. A phone checks for a newer version when opening the player and can manually check for updates. Android requires the user's confirmation to install, and may first ask to allow installs from this source. Updates cannot downgrade the app or replace it with an APK signed by a different key. Publishing is an explicit release step, not an automatic installation of every Git commit. Once the project is public, GitHub Releases can replace the private distribution channel.