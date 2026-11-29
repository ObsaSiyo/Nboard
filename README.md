# Nboard

![Source version](https://img.shields.io/badge/source%20version-1.5.1-C52228)
![Android](https://img.shields.io/badge/android-8.0%2B%20(API%2026)-grey)
![License](https://img.shields.io/badge/license-AGPL--3.0-lightgrey)

<p align="center">
  <img src="app/src/main/res/drawable/ic_nboard_red.png" alt="Nboard red logo" width="96" height="96" />
</p>

<p align="center">
  Nothing-inspired Android keyboard. Monochrome keys, restrained accents, local typing intelligence, and optional tools.
</p>

<p align="center">
  <a href="https://github.com/ObsaSiyo/Nboard/releases">Fork releases</a>
  ·
  <a href="#build-locally">Build the APK</a>
  ·
  <a href="#package-and-installation">Package &amp; installation</a>
  ·
  <a href="#features">Features</a>
  ·
  <a href="#contributing--feedback">Contributing</a>
</p>

## About

Nboard pairs a minimal keyboard with a separate, editable design system. It is inspired by Nothing's visual language, not an official Nothing OS keyboard; it works on Android 8.0 and later.

## Project status

This fork includes the keyboard, functional Kotlin feature modules, and the [OpenPencil design system](design-system/README.md). Some integrations need a compatible host editor, installed on-device models, or provider credentials. Nothing-device-specific behaviour has not been verified on physical Nothing hardware.

## Design previews

![Static Light and Dark keyboard and tool patterns](design-system/patterns.png)

[Explore components, tokens, and editable variants](design-system/README.md). These previews are **design specimens**, not screenshots of the Android app.

## Features

- AZERTY and QWERTY layouts with classic and Gboard variants
- Smart shift behavior (auto-capitalize, one-shot shift, caps lock)
- Smart typing assists (auto-space after sentence punctuation, auto-capitalize after punctuation, return to letters after `number + space`)
- Local autocorrect + prediction (French / English / Both / Disabled) with dictionary + n-gram scoring and on-device learning
- Long-press variants for letters and punctuation (`!`, `?`, `;`, accents)
- Gboard punctuation row improvements (`','`, `'.'`, and `'`) with adaptive left punctuation key (`/` in URL fields, `@` in email fields)
- Optional number row toggle in settings
- Spacebar trackpad: hold and drag in two dimensions; add a second finger on Space to select
- Left/right one-handed layouts, editing controls, and optional key sounds
- Text replacements, double-space periods, smart punctuation, and learned-dictionary reset
- Local phrase completions learned from repeated typing (not a generative model)
- Downloadable multilingual handwriting, local photo text scanning, and imported image stickers
- Configurable key haptics (`Off`, `System`, `Light`, `Medium`, `Strong`) and press animations
- Two quick language profiles with custom names, a dedicated configuration page, per-profile special keys, and a configurable language-switch key
- Clipboard history with pin/delete + recent chip for text/images
- Emoji browser + search mode
- Inline credential suggestions from your selected password manager on Android 11+, without storing passwords in Nboard
- AI tools through Gemini, Anthropic, or preset/custom OpenAI-compatible providers (Summarize, Fix Grammar, Expand, free prompt with selected-text context support, language preserved by default)
- Contextual action icon based on input field type
- Theme options: `System`, `Wallpaper colours` (Android 12+), `Light`, `Dark`, `AMOLED Black`; older Android versions use the System palette for Wallpaper colours.
- Font options: `Geist` (default), `Inter`, `Roboto`; Geist and the display-only DotGothic16 use the SIL Open Font License 1.1 (license notices and source links in `app/src/main/assets/font_licenses/`).
- Configurable side mode keys (AI / Clipboard / Emoji / Language / Apostrophe) on classic layouts
- Language and apostrophe actions for configurable side keys
- Gboard tool key behavior with press-and-hold quick access for AI / Clipboard / Emoji / Language / Apostrophe

## Beta Features

- Swipe Typing *(experimental)*
- On-device dictation with English/French punctuation and spoken editing commands; Android 12+ and an installed system speech model required *(experimental)*
- Word prediction *(experimental)*

These features are currently in beta and may have occasional issues.

## Local typing tools

Open **Typing tools, shortcuts and privacy** in Nboard settings for text replacements, typing assists, sound, one-handed layout, dictation language, and dictionary reset.

Tap **Tools** in the keyboard's compact icon row to open the labeled tools grid. **Edit**, **Translate**, and **Dictate** also have direct icon shortcuts; long-press an icon to see its label. **Layout** offers full-width, left-hand, and right-hand typing.

- **Handwrite:** choose a language, explicitly download its model, draw, tap **Recognize**, then choose a candidate. Models can be deleted; ink is never saved.
- **Scan:** choose or photograph an image, select its script, review recognized text, and return to the original editor. Tap **Insert scanned text** to insert. Latin, Chinese, Japanese, Korean, and Devanagari OCR models are bundled and work locally.
- **Stickers:** import an image, confirm **Use sticker** to save it in a local library, then tap it to insert into a compatible rich-content editor. Unsupported editors show an error instead of copying the image to the clipboard.
- **Dictate:** enable on-device dictation and microphone permission in typing settings. **Voice model** requests a system language download on Android 13+; availability depends on the device. There is no cloud speech fallback. Partial speech appears in the keyboard; only finalized text is inserted.
- English commands include “new line”, “comma”, “heart emoji”, “select phrase hello”, “delete phrase hello”, “delete last word”, “undo”, “redo”, and “stop dictation”. Phrase edits require an exact suffix at the cursor and no active selection. French commands include “nouvelle ligne”, “virgule”, “sélectionne bonjour”, “supprime bonjour”, “annuler”, and “arrête la dictée”. Editing commands are disabled in private/no-learning editors; undo/redo depend on the host app.

- **Completion:** learned phrase previews never change the document until **Accept completion**. Cooperating editors can advertise `com.nboard.ime.inline_completion.v1` in `EditorInfo.extras` and handle `com.nboard.ime.INLINE_COMPLETION_PREVIEW` (`suffix`, `session`, `selectionStart`, `selectionEnd`); clear the preview on text, selection, or focus changes. Other apps use the keyboard preview.
- **Languages:** explicitly install Latin word lists, CC-CEDICT for Pinyin conversion, or JMdict for Japanese romaji/kana conversion. Choose a candidate to insert it; models and custom source URLs are managed in the panel. These conversion dictionaries are separate from the existing French/English autocorrection engine.
- **Translate:** choose languages, explicitly download local translation models over Wi-Fi, translate, review, then insert. Downloaded models can be deleted.
- **GIFs:** configure your own GIPHY Android API key, then explicitly search or browse trending results. GIPHY receives those requests and your network address, never surrounding editor text. Rich-content editors receive a streaming GIF URI; Nboard does not persist GIF files or result URLs.
- **Create sticker:** use local avatars or emoji combinations, remove a subject's background after explicitly installing Google's on-device subject model, or configure an HTTPS OpenAI-compatible image-generation endpoint, model, and key. Import source photos through **Stickers → Import sticker**, then select them in the creator. Remote generation sends only the submitted prompt and may incur provider charges. Review, save locally, or insert into a compatible editor.
- **Size & position:** float, drag, resize, or dock the keyboard. Tools temporarily expand the floating surface; closing them restores its saved size. Docking restores the one-handed layout.
- **Sync dictionary:** enter a WebDAV file URL, credentials, and a separate encryption passphrase of at least 12 characters. Manual sync encrypts learned words, word pairs/triples, and text replacements before upload. Conflicts require a local/remote choice. The passphrase is not saved; losing it prevents decrypting the remote copy.
- **Codes:** explicitly paste a code or labeled verification message, review detected numeric codes, then choose one. No SMS or notification access is requested. Provider-supplied codes can also use Android's existing inline autofill surface.

Provider keys and saved WebDAV credentials are encrypted with Android Keystore and excluded from backup. New feature logic uses immutable Kotlin state, pure reducers, sealed actions/effects, function-valued ports, and stateless Compose screens. Android lifecycle, storage, editor access, and SDK adapters are connected in `KeyboardFeatureComposition.kt`; existing keyboard Views remain in place.

These are Android equivalents, not full iPhone parity: Apple models, Memoji/Genmoji, and iCloud are not included. System-wide in-editor ghost text requires host cooperation. Handwriting, speech, translation, and subject-model availability depends on the device and installed models. No comparison establishes better accuracy than Apple or Google.

## Design system

The [editable OpenPencil library](design-system/README.md) contains Light, Dark, and AMOLED palettes, 41 component families, and keyboard and feature-module variants. `design-system/map.css` resolves **Tokens → Aliases → Map** roles; Android Views and Compose use matching colour, type, spacing, and action roles. Wallpaper colours resolve at runtime from Android 12+ system neutrals and accents, so they are not represented by a fixed OpenPencil swatch.

Geist is the default interface font; DotGothic16 is for short brand headings only. Keys use 10dp corners, controls 12dp, and action targets are at least 48dp. Reduced-motion settings settle keyboard animations immediately; system keyboard haptics remain the default. These are Nboard design choices, not Nothing OS certification.

Validate the saved design library and fixed-palette contrast ratios with `node design-system/validate.mjs`. See [font licences and provenance](app/src/main/assets/font_licenses/sources.txt).

## Layout Pack Import (XML)

Nboard now supports importing custom keyboard layout packs from a local XML file in settings:

- Open `Settings` → `Layout packs`
- Tap `Import file`
- Select an XML file from storage

Expected XML shape:

```xml
<layout-pack id="community.qwerty.classic" name="Community QWERTY" bottomStyle="classic" qwertyLike="true">
  <row1>q w e r t y u i o p</row1>
  <row2>a s d f g h j k l</row2>
  <row3>z x c v b n m , '</row3>
  <variants>
    <key value="a">á à â ä</key>
    <key value="e">é è ê ë</key>
    <key value="'">’ ` ´</key>
  </variants>
</layout-pack>
```

- `bottomStyle`: `classic` or `gboard`
- `qwertyLike`: `true` or `false` (controls row shaping behavior)
- `variants` (optional): custom long-press options per key
- Variant format: `<key value="base">option1 option2 ...</key>`

Reference file: [`Community Layouts/layout_template.xml`](Community Layouts/layout_template.xml)

In the `Community Layouts/` folder, you will also find layouts contributed by the community (e.g., Arabic, German), as well as AI-generated layouts provided as examples (e.g., Hindi Inscript, Pinyin QWERTY).

## How Autocorrect and Prediction Work

### Autocorrect (local, on-device)

- Nboard loads French and English frequency dictionaries from local assets.
- When a typed word is unknown, it generates close candidates (1 edit away): deletion, swap, replacement, insertion.
- It ranks candidates by frequency first, then keeps the closest/shortest match.
- In bilingual mode, the previous word gives a lightweight language hint (French or English) to prioritize suggestions.
- A trie + in-memory cache are used to keep lookup speed fast while typing.

### Word prediction (local, on-device)

- Nboard uses unigram frequencies (single-word popularity) and bigram frequencies (next-word pairs).
- If there is a previous word, bigram candidates are preferred.
- If there is no strong previous-word match, it falls back to top unigram matches.
- In bilingual mode, French and English candidates are merged with simple frequency-based ranking.
- The prediction bar returns up to 3 suggestions.

## Language Support and APK Size

Nboard currently focuses on **French** and **English**.

- **French** is first-class because I am French, the app is used by French users, and it supports **AZERTY** workflows.
- **English** is included because it is the most widely used language and improves everyday compatibility.

The app is bigger now mainly because of new local dictionary assets used by autocorrect and prediction:

- `app/src/main/assets/dictionaries/english_50k.txt`
- `app/src/main/assets/dictionaries/french_50k.txt`
- `app/src/main/assets/dictionaries/english_bigrams.txt`
- `app/src/main/assets/dictionaries/french_bigrams.txt`

These files increase APK size, but they keep correction/prediction fast and on-device (no network call required for core typing intelligence).

Bundled OCR models also increase APK size. Handwriting language models use additional storage only after an explicit download.

## Contributors and support

- [Obsa-Siyo (@ObsaSiyo)](https://github.com/ObsaSiyo) — fork maintainer and current design/feature development.
- [@MathieuDvv](https://github.com/MathieuDvv) — original Nboard creator and upstream maintainer.

[Support the original creator on Ko-fi](https://ko-fi.com/dotslimy).

## Package and installation

The Android application ID is `com.nboard.ime` (`:app` module, source version `1.5.1`, Android 8.0 / API 26 minimum). [Fork releases](https://github.com/ObsaSiyo/Nboard/releases) are the place for fork APKs **when published**. There is currently no published fork release or APK asset; the [upstream v1.5.1 APK](https://github.com/MathieuDvv/Nboard/releases/tag/v1.5.1) does **not** include this fork's changes. No GitHub Packages publishing workflow is configured for this Android app.

To install this fork now, [build the debug APK locally](#build-locally), then run:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Enable **Nboard** in Android keyboard settings and select it as the current keyboard. If an existing Nboard install uses a different signing key, Android may require uninstalling it first; uninstalling clears app-local data.

## Build Locally

### Requirements

- Android Studio or Android SDK + JDK 17
- `adb` available in PATH
- Android 8.0+ target device/emulator (API 26+)

### Build

```bash
./gradlew assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Install the locally built debug APK with the command in [Package and installation](#package-and-installation).

## Project Structure

- `app/src/main/java/com/nboard/ime/NboardImeService.kt` — IME lifecycle + composition root
- `app/src/main/java/com/nboard/ime/NboardImeTextInput.kt` — key commit/delete pipeline, shift logic, smart typing integration
- `app/src/main/java/com/nboard/ime/NboardImeAutoCorrection.kt` — dictionary/variant correction flow
- `app/src/main/java/com/nboard/ime/NboardImeEmojiPrediction.kt` — emoji + prediction row rendering
- `app/src/main/java/com/nboard/ime/NboardImeBottomModes.kt` — bottom mode state and UI transitions
- `app/src/main/java/com/nboard/ime/NboardImeVoice.kt` — voice capture and transcript commit flow
- `app/src/main/java/com/nboard/ime/NboardImeClipboard.kt` — clipboard UI/history interactions
- `app/src/main/java/com/nboard/ime/AutoCorrect.kt` and `app/src/main/java/com/nboard/ime/BigramPredictor.kt` — local typing intelligence engines
- `app/src/main/java/com/nboard/ime/MainActivity.kt` — settings app
- `app/src/main/java/com/nboard/ime/OnboardingActivity.kt` — onboarding flow

## Developer Guide

Architecture and contributor onboarding are documented in [`DEVELOPER_GUIDE.md`](DEVELOPER_GUIDE.md).

## AI Provider Setup (Optional)

Nboard supports Gemini, Anthropic, and HTTPS OpenAI-compatible chat-completions providers. Choose the provider in `Settings` → `AI settings`.

For Gemini, choose a supported model and paste your Gemini API key in the app. Local builds may also provide a fallback key:

1. Copy `local.properties.example` to `local.properties`
2. Add your Gemini key:

```properties
GEMINI_API_KEY=YOUR_API_KEY_HERE
```

You can also set/update the key directly from the app settings.

For Anthropic, choose a Claude model and paste an Anthropic API key.

For an OpenAI-compatible provider:

- choose an endpoint preset for OpenAI, DeepSeek, Kimi, Groq, or OpenRouter;
- optionally adjust the preset model identifier;
- paste the API key issued by that service.

Choose `Custom` to enter a different HTTPS base URL and model identifier.

Nboard sends requests to `<base URL>/chat/completions`.

## Privacy & Security

### Credential autofill

Choose an autofill/password-manager service in Android settings and enable its inline suggestions if required. On Android 11 or newer, compatible login fields show the provider's suggestions above Nboard's keys. Tap a suggestion to fill; provider authentication remains in the password manager.

Nboard preserves provider ordering, supports a scrollable suggestion strip, and discards old suggestions when the field or keyboard session changes. Matching accounts to apps/sites still depends on Android, the target app, and your provider. Older Android versions and providers without inline support keep Android's normal autofill menu.

### Sensitive input and storage

- Password fields disable correction, word prediction, swipe, voice, and learning.
- Editors requesting no personalized learning do not update the learned dictionary.
- Clipboard entries marked sensitive are not previewed or saved in history.
- API keys, learned text, text replacements, clipboard history, and imported stickers are excluded from backup and device transfer.
- Before the first unlock after reboot, a basic QWERTY keyboard supports letters, numbers, and symbols without opening saved settings or sensitive storage.

- AI features require internet access and send prompt text to the provider selected in settings.
- Clipboard history is stored locally on device.
- Nboard adds no analytics of its own. The ML Kit SDK used for handwriting/OCR collects diagnostic and usage metadata, including device/app information, identifiers, input/output sizes, and configured handwriting languages; see [Google's data disclosure](https://developers.google.com/ml-kit/android-data-disclosure). Recognition of images and ink runs on-device.
- Nboard is open source, so behavior is fully auditable.

## Roadmap

For this fork, use [pull requests](https://github.com/ObsaSiyo/Nboard/pulls) to propose features or follow [releases](https://github.com/ObsaSiyo/Nboard/releases) for published updates. GIF search is already included.

## Contributing & Feedback

- Contribution guidelines: [`CONTRIBUTING.md`](CONTRIBUTING.md)
- For bug fixes and feature PRs, read the scope and acceptance rules before starting work.
- Fork-specific bug reports: GitHub Issues are currently disabled on this fork; use a [pull request](https://github.com/ObsaSiyo/Nboard/pulls) or contact [@ObsaSiyo](https://github.com/ObsaSiyo).
- Feedback from real typing usage is very useful and helps prioritize improvements.

## Troubleshooting

- **Keyboard doesn't appear**
  - Open Android settings.
  - Go to keyboard/input method settings.
  - Enable **Nboard** and set it as active keyboard.
  - Re-open the target app input field.
- **AI features not working**
  - Confirm internet connection is available.
  - Verify the selected provider, model, URL, and API key.
  - Check the provider's quota or billing limits.
- **Swipe typing not working**
  - Swipe Typing is still beta.
  - Make sure it is enabled in settings.
  - Install a newer fork APK when one is published, or [build the current source](#build-locally).
- **App crashes**
  - For fork-specific problems, contact [@ObsaSiyo](https://github.com/ObsaSiyo); GitHub Issues are currently disabled on the fork.

## Notes

- Behavior depends on host app editor support.
- Image paste support depends on target input accepting rich content.
- Design is heavily inspired by Nothing and its aesthetic.

## License

Licensed under **AGPL-3.0** — see [`LICENSE`](LICENSE).

Commercial use is permitted under AGPL-3.0; alternative licensing requires permission from the relevant copyright holders.
