# HD's Classic Media Player for LSPosed

Restore the old Media Player from Android 13 on a modern Android device (tested for Android 17).

## Install

1. Install a Vector/LSPosed-compatible framework on your device. (I like [Vector](https://github.com/JingMatrix/Vector))
2. Download and install the [latest release](https://github.com/heladeradr/classic-media-player/releases/latest)
3. In your LSPosed manager, enable the module and tick its scope: **System UI** and **Settings**.
4. Reboot (or restart System UI and Settings).
5. Open **Settings**, then go to **Sound & vibration**, **Media** and then **Customize media player**. You will find a new page.

## Usage

On our new page, you can find three big buttons:

* **Classic**: Restores the media player to how it looked in Android 13
* **Custom**: Lets you mix and match features to your liking (recommended)
* **New**: Uses the new media player, disabling the module

Album art tinting in Custom has three options: **Clear** (Android 13), **Dynamic** (Android 13 colours with adaptive tint opacity based on brightness and detail behind the text), and **Dark** (Android 17). Dynamic also has richer turbulence when enabled.

The only thing you can't toggle is my squiggly bar end cap fix, that makes the end cap of the squiggly line round. I see no reason to turn that off. And the font. And the new swipe transition. Feel free to write a PR (??)

## OK, but what's YOUR setup?

I turn the square play button off, use Comfortable spacing, Dynamic album art tinting, turbulence: always, full-width cards enabled, and page dots disabled. Feel free to use your OWN configuration.

## Compatibility

This was developed against my Pixel 8 (shiba) running Android 17, build `CP4A.261205.008.B2` (Dec 2026 patch). It should work on most AOSP-based ROMs. It is unlikely to work on deeper customization layers like OneUI or OxygenOS. If your device isn't compatible, nothing should happen. Device reports are welcome on the Issue tab (please include your build fingerprint and screenshots).

If System UI starts 3 times within 10 minutes without staying up for 3, the module switches itself off (safe mode) until you install a version with a new version code. If only some features work, check Module status on the settings page.

## Can I use LSPatch?

If you're rooted, maybe¿¿ (why tho). If you're not rooted, **no**.

## How it works

It just patches the modern player to make it look like the old one, and it adds the turbulence thing back by copy-pasting the shader from Android 13. 

## Build from source

No Gradle, just one PowerShell script (Windows). You need:

* JDK 17 or newer
* Android SDK with build-tools `36.0.0` and platform `android-36`
* Python on your `PATH`
* `ANDROID_HOME` pointing at the SDK

```powershell
git clone https://github.com/heladeradr/classic-media-player
cd classic-media-player
.\build.ps1
```

This runs the unit tests and writes `out\HDs-Classic-Media-Player.apk`.

The first build creates a signing key in `keystore\`. Keep it if you want to update your own builds in place. A self-built APK won't install over the official release (different key), so uninstall that first.

**Signing key:** on first run `build.ps1` creates `keystore\release.keystore` (git-ignored, never commit it). Android only installs updates signed with the same key, so back it up. APKs signed with a different key must be uninstalled first.

## Did you use AI to make this? Can I use AI to contribute?

I used AI to make this. I will accept AI contributions as long as I like what you did.

## License

Apache-2.0 (see NOTICE.md)
