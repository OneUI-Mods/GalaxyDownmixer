# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | **简体中文** | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

当 Apple Music 播放 Dolby Atmos 曲目并输出 12 声道 PCM 时，将其下混为立体声的 OneUI Mods Vector 模块。普通立体声播放将原样透传。

## 开发背景

原项目旨在让立体声设备也能充分利用 Apple Music Dolby Atmos 版本中的各声道信息与动态范围。智能手机自带的空间音频通常借助头部相关传输函数（HRTF）和混响来塑造听感；原项目绕过这些处理，采用矩阵运算将 7.1.4 声道合成至左右立体声，并在运行 One UI 7 的 Galaxy S21 上进行了验证。详见[原项目开发背景（日语）](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴)。

OneUI Mods Vector 版沿用了这一思路，通过 Vector 在 Apple Music 内部对解码器输出的 PCM 进行混合。LFE（低频效果声道）会经过专用低通滤波器，转换后的音轨在 Android 12L 及以上版本中也会被排除在系统空间化之外。

## 安装步骤

1. 从 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest) 安装已签名 APK。
2. 在 Vector 中启用 Galaxy Downmixer，并将 Apple Music 加入其作用域。
3. 打开 Galaxy Downmixer 开启下混，然后在 Apple Music 中播放支持 Dolby Atmos 的曲目。

v0.3.0 及更早版本使用不同的包名。升级时请先卸载旧版，再安装最新版并在 Vector 中重新勾选 Apple Music。

## 音频控制

- 下混兼容的 12 声道 PCM 时，实时显示 12 声道输入与 2 声道输出的 Peak 和 RMS 电平表。
- 支持在下混前单独静音各个输入声道。
- 支持 Equalizer APO 格式的通用 PEQ、左右独立 PEQ 以及左右输出声道互换。
- 可按输出设备类型或具体连接设备自动切换预设。

均衡与电平表仅作用于本模块在 Apple Music 内下混的音频，不会影响系统全局音频。详细用法请参阅[音频控制说明（日语）](audio-controls.md)。

## 支持语言

应用界面与 README 均支持 **10 种语言**：

- 日语、英语、韩语、简体中文、繁体中文、俄语、葡萄牙语（巴西）、印度尼西亚语、土耳其语、西班牙语

默认跟随系统语言，并支持 Android 13 及以上系统的**应用语言**设置（`localeConfig`），可在系统设置中单独切换应用显示语言。

## 外观

应用全面采用 Material 3 动态取色。在支持的设备上，设置中的 **Material You** 开关默认开启，主题配色随壁纸变化；关闭或设备不支持时使用标准蓝色主题。

## 环境要求

- 需要运行 Android 12（`minSdk 31`）及以上的 `arm64-v8a` 设备以及支持 libxposed API 102 的 Vector（目标 Android 17 / `targetSdk 37`）。不限制机型、One UI 版本或构建版本号。
- `AppleDexResolver` 通过 DexKit 动态定位 Apple Music 的音频处理方法，并在复用缓存前执行校验；运行时也会核对音频配置，仅在解码器输出兼容的 12 声道 PCM 时执行转换，无法确认兼容性时自动回退为正常播放。
- 已验证环境与详情请参阅[兼容性验证记录（日语）](compatibility.md)。

发布版 APK 仅面向 `arm64-v8a`，通过 `localeFilters` 仅保留支持的 10 种语言资源（`en`、`ja`、`ko`、`zh-rCN`、`zh-rTW`、`ru`、`pt-rBR`、`in`、`tr`、`es`），并启用 R8 代码与资源缩减，从而减小 APK 体积并降低 Vector 在 Apple Music 进程中加载 DEX 的内存占用。

## 崩溃保护

`CrashGuard` 会过滤正常的进程退出，在检测到 Apple Music 连续崩溃时自动暂停 Hook。你可以在设置的 **崩溃保护** 卡片中查看状态；如需恢复 Hook，请点击 **重置崩溃保护** 后重启 Apple Music。

## 热更新

在已签名的公开发布版本之间更新时，Vector 可在 Apple Music 内部热重载模块代码。正在执行下混时重载会被推迟，停止播放后可在应用中点击 **在 Apple Music 内重新加载** 重试；若 Apple Music 仍占用音频流，重新打开 Apple Music 即可加载新版本。

## 致谢与许可证

音频处理参考自 nanbeimerco 的 [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer)。Vector 版源代码基于 [Apache License 2.0](../LICENSE) 发布；包括 DexKit 原生组件在内的第三方库许可信息请参阅 [NOTICE](../NOTICE)。

在设置的 **开源许可证** 中，可通过全屏列表统一搜索应用本体与所有开源库，进入详情即可查看完整许可文本并一键复制。

## 支持开发

如果这个项目对你有帮助，欢迎通过 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的开发工作。

[![支持开发](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
