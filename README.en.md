# Galaxy Downmixer

[日本語](README.md) · English

A OneUI Mods Vector module that downmixes 12-channel PCM output from Apple Music Dolby Atmos playback to stereo. Regular stereo playback passes through unchanged.

## Background

The original project aimed to preserve the channel information and dynamics of Apple Music Dolby Atmos tracks on stereo listening gear without relying on smartphone spatial audio processing such as HRTF or reverb. Instead, it folds 7.1.4 channels into left and right stereo using matrix downmixing. See the [original project background (Japanese)](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴).

The OneUI Mods Vector edition follows the same approach, mixing decoded PCM inside Apple Music via Vector. The LFE (low-frequency effects) channel passes through a dedicated low-pass filter, and converted tracks are excluded from system spatialization on Android 12L and later.

## Installation

1. Install the signed APK from [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest).
2. Enable Galaxy Downmixer in Vector and add Apple Music to its scope.
3. Open Galaxy Downmixer, enable downmixing, and play a Dolby Atmos track in Apple Music.

When migrating from an older package ID (v0.3.0 or earlier, or the 0.1.0 test APK), uninstall the older app before installing the latest release and re-select Apple Music in Vector.

## Audio controls

- Displays 12-channel input and 2-channel output Peak and RMS meters while compatible 12-channel PCM is being downmixed.
- Allows muting individual input channels before downmixing.
- Supports Equalizer APO format common PEQ, independent left/right PEQ, and left/right output channel swapping.
- Switches presets automatically by output device type or specific connected device.

Equalization and metering apply only to audio downmixed by this module inside Apple Music, not system-wide audio. See [audio controls notes (Japanese)](docs/audio-controls.md) for usage details.

## Requirements

- Requires Android 12 (API 31) or later and Vector supporting libxposed API 102. Not locked to specific device models, One UI versions, or build numbers.
- Verifies Apple Music's audio pipeline using DexKit and runtime checks. Downmixing runs when the decoder delivers compatible 12-channel PCM; incompatible paths fall back to normal playback.
- See [compatibility notes (Japanese)](docs/compatibility.md) for verified environments and details.

## Hot reload

When updating between signed public releases, Vector can hot-reload the module inside Apple Music. Reloading is deferred while downmixing is active. After playback stops, you can retry via **Reload in Apple Music** in the app. If Apple Music continues holding the audio stream, reopen Apple Music to load the updated version.

## Credits and license

Audio processing is inspired by nanbeimerco's [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer). The Vector edition source code is licensed under [Apache License 2.0](LICENSE). Third-party notices, including DexKit native components, are listed in [NOTICE](NOTICE) and in the app's licenses screen.
