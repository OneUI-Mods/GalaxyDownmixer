# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

**日本語** | [English](README.en.md) | [한국어](docs/README.ko.md) | [简体中文](docs/README.zh-CN.md) | [繁體中文](docs/README.zh-TW.md) | [Русский](docs/README.ru.md) | [Português (Brasil)](docs/README.pt-BR.md) | [Bahasa Indonesia](docs/README.id.md) | [Türkçe](docs/README.tr.md) | [Español](docs/README.es.md)

Apple Music の Dolby Atmos 再生で 12ch PCM が出力される場合に、ステレオへ変換する OneUI Mods の Vector モジュールです。通常のステレオ再生はそのまま通ります。

## 開発の背景

元プロジェクトの作者は、Apple Music の Dolby Atmos 版に含まれる各チャンネルの情報やダイナミクスを、ステレオ機器でも生かすことを目指しました。スマートフォンの空間オーディオは、頭部伝達関数（HRTF）や残響によって聴こえ方を作ります。元プロジェクトではこうした処理を介さず、7.1.4ch をマトリクス演算で左右に合成する手法を採り、Galaxy S21 の One UI 7 で検証していました。[元プロジェクトの開発背景](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴)

OneUI Mods 版でもこの考え方を採用しています。Vector を使い、Apple Music がデコーダーから受け取った PCM をアプリ内で合成します。LFE（低域効果チャンネル）は専用のローパスフィルターを通し、変換後のトラックは Android 12L 以降で空間化の対象から外します。

## インストール

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) または [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest) から署名済み APK をインストールします。
2. Vector で Galaxy Downmixer を有効にし、Apple Music に適用します。
3. Galaxy Downmixer を開いて変換をオンにし、Apple Music で Dolby Atmos 対応曲を再生します。

v0.3.0 以前はパッケージ ID が異なります。移行時は旧版をアンインストールしてから最新版をインストールし、Vector で Apple Music を選び直してください。

## 音声コントロール

- 対応する 12ch PCM を変換中は、入力 12ch と出力 2ch の Peak・RMS メーターを表示します。
- ダウンミックス前に入力チャンネルを個別にミュートできます。
- Equalizer APO 形式の共通 PEQ と左右独立 PEQ、左右の出力入れ替えに対応します。
- 出力機器の種類や接続した機器ごとにプリセットを自動で切り替えます。

補正とメーターの対象は、このモジュールが Apple Music でダウンミックスした音声です。端末全体の音声に適用する機能はありません。詳細な使い方は[音声コントロールの記録](docs/audio-controls.md)を参照してください。

## 対応言語

アプリ UI と README は以下の **全 10 言語** に対応しています。

- 日本語、English、한국어、简体中文、繁體中文、Русский、Português (Brasil)、Bahasa Indonesia、Türkçe、Español

初期設定ではシステムの言語に従います。Android 13 以降の OS 設定（**アプリごとの言語** / `localeConfig`）に対応しており、端末の設定からアプリの表示言語を個別に切り替えられます。

## 外観

アプリ全体で Material 3 のダイナミックカラーを採用しています。対応端末では設定画面の **Material You** スイッチが初期設定でオンになり、壁紙の色に合わせてテーマカラーが変わります。オフにした場合や非対応端末では、標準のブルーテーマを使用します。

## 対応環境

- Android 12（`minSdk 31`）以降の `arm64-v8a` 端末と、libxposed API 102 に対応した Vector が必要です。ターゲットは Android 17（`targetSdk 37`）です。機種名、One UI のバージョン、ビルド番号で制限しません。
- `AppleDexResolver` は DexKit で Apple Music の音声処理メソッドを動的に特定し、キャッシュした結果も再利用前に検証します。実行時にも音声構成を照合し、デコーダーが対応する 12ch PCM を渡す場合にのみ変換します。互換性を確認できない経路では通常どおり再生します。
- 検証済みの環境や詳細は[互換性の検証記録](docs/compatibility.md)を参照してください。

リリース APK は `arm64-v8a` 専用です。`localeFilters` で言語リソースを対応する 10 言語（`en`、`ja`、`ko`、`zh-rCN`、`zh-rTW`、`ru`、`pt-rBR`、`in`、`tr`、`es`）に絞り、R8 によるコード圧縮とリソース縮小を行うことで、APK サイズと Apple Music プロセス内で Vector が読み込む DEX のメモリ使用量を削減しています。

## クラッシュ保護

`CrashGuard` は、通常のプロセス終了を除外しつつ Apple Music の連続クラッシュを検知すると、フックを自動で一時停止します。設定画面の「クラッシュ保護」カードで状態を確認できます。フックを再開するには、「保護状態をリセット」をタップしてから Apple Music を再起動してください。

## ホット更新

署名済みの公開版同士の更新時、Vector が Apple Music 内でコードを再読み込みできます。変換処理を使っている間は更新を保留します。再生終了後にアプリの「Apple Music 内で再読み込み」から再試行できます。Apple Music が音声ストリームを保持している場合は、Apple Music を開き直すと新版を読み込みます。

## クレジットとライセンス

音声処理の参考元は、nanbeimerco の [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer) です。Vector 版のソースは [Apache License 2.0](LICENSE) で公開しています。DexKit のネイティブ部分を含む依存ライブラリのライセンス情報は [NOTICE](NOTICE) を参照してください。

設定の「オープンソースライセンス」では、アプリ本体とオープンソースライブラリをフルスクリーンの一覧でまとめて検索できます。各項目の詳細画面でライセンス全文を確認でき、「コピー」をタップすると全文がクリップボードに保存されます。

## 開発を応援する

このプロジェクトが役に立ったら、[GitHub Sponsors](https://github.com/sponsors/ryuya0124) で開発を応援していただけるとうれしいです。

[![開発を応援する](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
