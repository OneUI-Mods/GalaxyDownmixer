# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | **繁體中文** | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

當 Apple Music 播放 Dolby Atmos 並輸出 12 聲道 PCM 時，將其下混為立體聲的 OneUI Mods Vector 模組。一般立體聲播放會原樣通過。

## 開發背景

原專案作者希望讓立體聲設備也能發揮 Apple Music Dolby Atmos 版本中各聲道的資訊與動態表現。智慧型手機的空間音訊常透過頭部相關傳輸函數（HRTF）與殘響塑造聽感；原專案繞過這類處理，改以矩陣運算將 7.1.4 聲道合成為左右立體聲，並於執行 One UI 7 的 Galaxy S21 上驗證。詳見[原專案開發背景（日語）](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴)。

OneUI Mods Vector 版延續相同理念，透過 Vector 在 Apple Music 內部合成解碼器輸出的 PCM。LFE（低頻效果聲道）會經過專用低通濾波器，轉換後的音軌在 Android 12L 以上也會排除於系統空間化之外。

## 安裝方式

1. 從 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest) 安裝已簽章 APK。
2. 在 Vector 中啟用 Galaxy Downmixer，並將 Apple Music 加入作用域。
3. 開啟 Galaxy Downmixer 啟用轉換，接著在 Apple Music 播放支援 Dolby Atmos 的曲目。

v0.3.0 及更早版本使用不同的套件 ID。移轉時請先解除安裝舊版，再安裝最新版並於 Vector 中重新勾選 Apple Music。

## 音訊控制

- 轉換相容的 12 聲道 PCM 時，顯示 12 聲道輸入與 2 聲道輸出的 Peak 與 RMS 電平表。
- 下混前可個別靜音輸入聲道。
- 支援 Equalizer APO 格式的共用 PEQ、左右獨立 PEQ 及左右輸出聲道互換。
- 依輸出裝置類型或特定連線裝置自動切換預設檔。

等化與電平表僅套用於本模組於 Apple Music 內下混的音訊，不影響系統全域音訊。詳細用法請參閱[音訊控制說明（日語）](audio-controls.md)。

## 支援語言

應用程式介面與 README 均支援 **10 種語言**：

- 日語、英語、韓語、簡體中文、繁體中文、俄語、葡萄牙語（巴西）、印尼語、土耳其語、西班牙語

預設跟隨系統語言，並支援 Android 13 以上系統的**應用程式語言**設定（`localeConfig`），可在系統設定中個別切換應用程式顯示語言。

## 外觀

整體採用 Material 3 動態配色。在支援的裝置上，設定畫面的 **Material You** 開關預設開啟，會依桌布色彩調整主題；關閉或裝置不支援時則使用標準藍色主題。

## 相容環境

- 需要執行 Android 12（`minSdk 31`）以上的 `arm64-v8a` 裝置與支援 libxposed API 102 的 Vector（目標 Android 17 / `targetSdk 37`）。不限制機型、One UI 版本或組建編號。
- `AppleDexResolver` 透過 DexKit 動態定位 Apple Music 的音訊處理方法，並在重用快取前進行驗證；執行期亦會比對音訊組態，僅在解碼器提供相容 12 聲道 PCM 時進行轉換，無法確認相容性時則照常播放。
- 已驗證環境與詳細資訊請參閱[相容性驗證紀錄（日語）](compatibility.md)。

發行版 APK 僅針對 `arm64-v8a`，透過 `localeFilters` 僅保留支援的 10 種語言資源（`en`、`ja`、`ko`、`zh-rCN`、`zh-rTW`、`ru`、`pt-rBR`、`in`、`tr`、`es`），並以 R8 縮減程式碼與資源，減少 APK 體積與 Vector 載入至 Apple Music 程序內的 DEX 記憶體占用。

## 崩潰保護

`CrashGuard` 會排除正常的程序結束，並在偵測到 Apple Music 連續崩潰時自動暫停 Hook。可在設定的 **崩潰保護** 卡片確認狀態；若要恢復 Hook，請點擊 **重設崩潰保護** 後重新啟動 Apple Music。

## 熱更新

在已簽章的公開發行版本之間更新時，Vector 可在 Apple Music 內部熱重載模組程式碼。轉換處理進行中會暫緩更新；停止播放後可在應用程式中點擊 **在 Apple Music 內重新載入** 重試。若 Apple Music 仍占用音訊串流，重新開啟 Apple Music 即可載入新版。

## 致謝與授權

音訊處理參考自 nanbeimerco 的 [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer)。Vector 版原始碼依 [Apache License 2.0](../LICENSE) 釋出；包含 DexKit 原生元件在內的第三方函式庫授權資訊請參閱 [NOTICE](../NOTICE)。

在設定的 **開放原始碼授權** 中，可透過全螢幕清單一次搜尋應用程式本體與所有開源函式庫，開啟項目即可閱讀完整授權條款並點擊複製。

## 支持開發

如果這個專案對你有幫助，歡迎透過 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的開發工作。

[![支持開發](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
