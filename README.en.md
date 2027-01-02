# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

[日本語](README.md) | **English** | [한국어](docs/README.ko.md) | [简体中文](docs/README.zh-CN.md) | [繁體中文](docs/README.zh-TW.md) | [Русский](docs/README.ru.md) | [Português (Brasil)](docs/README.pt-BR.md) | [Bahasa Indonesia](docs/README.id.md) | [Türkçe](docs/README.tr.md) | [Español](docs/README.es.md)

A OneUI Mods Vector module that downmixes 12-channel PCM output from Apple Music Dolby Atmos playback to stereo. Regular stereo playback passes through unchanged.

## Background

The original project aimed to preserve the channel information and dynamics of Apple Music Dolby Atmos tracks on stereo systems. Smartphone spatial audio often uses head-related transfer functions (HRTFs) and reverb to shape the sound. The original project bypassed these effects by using a matrix to mix 7.1.4 channels into left and right stereo. Its author tested this approach on a Galaxy S21 running One UI 7. See the [original project background (Japanese)](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴).

The OneUI Mods Vector edition follows the same approach, mixing decoded PCM inside Apple Music via Vector. The LFE (low-frequency effects) channel passes through a dedicated low-pass filter, and converted tracks are excluded from system spatialization on Android 12L and later.

## Installation

1. Install the signed APK from [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) or [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest).
2. Enable Galaxy Downmixer in Vector and add Apple Music to its scope.
3. Open Galaxy Downmixer, enable downmixing, and play a Dolby Atmos track in Apple Music.

Versions up to and including v0.3.0 use a different package ID. If you’re upgrading from one of these versions, uninstall it before installing the latest release, then select Apple Music again in Vector.

## Audio controls

- Displays 12-channel input and 2-channel output Peak and RMS meters while compatible 12-channel PCM is being downmixed.
- Allows muting individual input channels before downmixing.
- Supports Equalizer APO format common PEQ, independent left/right PEQ, and left/right output channel swapping.
- Switches presets automatically by output device type or specific connected device.

Equalization and metering apply only to audio downmixed by this module inside Apple Music, not system-wide audio. See [audio controls notes (Japanese)](docs/audio-controls.md) for usage details.

## Supported languages

Both the app UI and README support **10 languages**:

- Japanese, English, Korean, Simplified Chinese, Traditional Chinese, Russian, Portuguese (Brazil), Indonesian, Turkish, and Spanish

The app follows your system language by default and supports Android 13+ per-app language settings (`localeConfig`) in system Settings.

## Appearance

The app uses Material 3 Dynamic Color throughout. On supported devices, the **Material You** switch in settings is on by default and matches the app’s colors to your wallpaper. The app uses the standard blue theme when the switch is off or the device doesn’t support dynamic color.

## Requirements

- Requires an `arm64-v8a` device running Android 12 (`minSdk 31`) or later and Vector with libxposed API 102 support. Targets Android 17 (`targetSdk 37`). There are no restrictions on device models, One UI versions, or build numbers.
- `AppleDexResolver` uses DexKit to locate Apple Music’s audio processing method dynamically and validates cached results before reusing them. The module also checks the audio configuration at runtime and downmixes only when the decoder delivers compatible 12-channel PCM. If compatibility can’t be verified, Apple Music falls back to normal playback.
- See [compatibility notes (Japanese)](docs/compatibility.md) for verified environments and details.

Release APKs target only `arm64-v8a`. They keep only the 10 supported locales (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`) via `localeFilters` and use R8 code shrinking and resource shrinking to reduce the APK size and the memory footprint of the DEX code that Vector loads into the Apple Music process.

## Crash protection

`CrashGuard` ignores benign process exits and automatically pauses hooks if Apple Music crashes repeatedly. Check the status on the **Crash protection** card in settings. To resume hooks, tap **Reset crash protection**, then restart Apple Music.

## Hot reload

When updating between signed public releases, Vector can hot-reload the module inside Apple Music. Reloading is deferred while downmixing is active. After playback stops, you can retry via **Reload in Apple Music** in the app. If Apple Music continues holding the audio stream, reopen Apple Music to load the updated version.

## Credits and license

Audio processing is inspired by nanbeimerco’s [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer). The Vector edition source code is licensed under [Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for third-party license information, including the native components of DexKit.

In settings, **Open-source licenses** shows the app and its open-source libraries in one searchable, full-screen list. Select an entry to read the full license text and tap **Copy** to copy it to the clipboard.

## Support development

If this project helps you, consider supporting my work on [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Support development](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
