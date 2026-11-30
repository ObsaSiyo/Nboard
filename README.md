# Nboard

Nothing-inspired Android keyboard (Android 8+). Independent fork; not affiliated with Nothing.

**[Download signed APK v1.6.0-fork.4](https://github.com/ObsaSiyo/Nboard/releases/download/v1.6.0-fork.4/Nboard-v1.6.0-fork.4.apk)** · [SHA-256](https://github.com/ObsaSiyo/Nboard/releases/download/v1.6.0-fork.4/SHA256SUMS) · [All releases](https://github.com/ObsaSiyo/Nboard/releases)

Install the APK, enable Nboard in Android keyboard settings, and select it. The package ID is `com.nboard.ime`. Switching from an upstream or differently signed APK requires uninstalling it first, which clears its local data.

## Features

- French/English AZERTY and QWERTY; local correction, prediction, swipe typing, handwriting, dictation, and translation.
- Android password-manager inline autofill, clipboard, emoji, GIFs, stickers, and optional AI providers.
- [OpenPencil design system](design-system/README.md): editable components, tokens, and keyboard variants. [Preview](design-system/patterns.png).

Some tools need downloaded models, provider keys, or a compatible editor. Swipe typing and dictation are experimental. AI sends prompts to the selected provider; ML Kit collects [diagnostic metadata](https://developers.google.com/ml-kit/android-data-disclosure).

## Build

JDK 21 and Android SDK required. Run `./gradlew :app:assembleDebug`; APK: `app/build/outputs/apk/debug/app-debug.apk`.

Maintainers: [release workflow](.github/workflows/release.yml) builds and verifies signed APKs from `v*-fork.*` tags. Back up the signing key and configure repository secrets `NBOARD_RELEASE_KEYSTORE_BASE64`, `NBOARD_RELEASE_STORE_PASSWORD`, `NBOARD_RELEASE_KEY_PASSWORD`, and `NBOARD_RELEASE_KEY_ALIAS` before tagging.

## Credits and license

[Obsa-Siyo](https://github.com/ObsaSiyo) maintains this fork; [@MathieuDvv](https://github.com/MathieuDvv) created Nboard. [AGPL-3.0](LICENSE) · [Contributing](CONTRIBUTING.md).
