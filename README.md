# Galaxy Downmixer

Apple MusicのDolby Atmos再生で12ch PCMが出力される場合に、ステレオへ変換するOneUI ModsのVectorモジュールです。通常のステレオ再生はそのまま通ります。

## 開発の背景

元プロジェクトの作者は、Apple MusicのDolby Atmos版に含まれる各チャンネルの情報やダイナミクスを、ステレオ機器でも生かすことを目指しました。スマートフォンの空間オーディオは、頭部伝達関数（HRTF）や残響によって聴こえ方を作ります。元プロジェクトではこうした処理を介さず、7.1.4chをマトリクス演算で左右に合成する手法を採り、Galaxy S21のOne UI 7で検証していました。[元プロジェクトの開発背景](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴)

OneUI Mods版でもこの考え方を採用しています。Vectorを使い、Apple Musicがデコーダーから受け取ったPCMをアプリ内で合成します。LFE（低域効果チャンネル）は専用のローパスフィルターを通し、変換後のトラックはAndroid 12L以降で空間化の対象から外します。

## インストール

1. [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)から署名済みAPKをインストールします。
2. VectorでGalaxy Downmixerを有効にし、Apple Musicに適用します。
3. Galaxy Downmixerを開いて変換をオンにし、Apple MusicでDolby Atmos対応曲を再生します。

署名の異なる0.1.0の個人向け試験APKから移行するときは、試験版の削除後に公開版をインストールしてください。

## 音声コントロール（0.3.0試験版）

この機能を使う場合は[0.3.0プレリリース](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/tag/v0.3.0)を選んでください。

- 対応する12ch PCMを変換中は、入力12chと出力2chのPeak・RMSメーターを表示します。
- 入力チャンネルを個別にミュートできます。
- Equalizer APO形式の共通PEQと左右独立PEQ、左右の出力入れ替えに対応します。
- 出力機器の種類や接続した機器ごとにプリセットを切り替えます。

補正とメーターの対象は、このモジュールがApple Musicでダウンミックスした音声です。端末全体の音声に適用する機能はまだありません。使い方と試験範囲は[音声コントロールの記録](docs/audio-controls.md)を参照してください。

## 対応環境

- Android 12（API 31）以降と、libxposed API 102を利用できるVectorが必要です。機種名、One UIのバージョン、ビルド番号で制限しません。
- Apple Music側の音声構造をDexKitと実行時の照合で確認します。デコーダーが対応する12ch PCMを渡す場合に変換します。互換性を確認できない経路は通常の再生処理を使います。
- Galaxy S26 UltraのOne UI 9でApple Music 7.0.3の12ch→2chを試験版で実測しました。0.2.0ではAndroid 12・15・16・17のAOSP環境で同じApple Music APKの検出と変換を検証しました。詳細は[互換性の検証記録](docs/compatibility.md)にあります。

## ホット更新

公開版同士の更新時、VectorがApple Music内でコードを再読み込みできます。変換処理を使っている間は更新を保留します。再生終了後にアプリの「Apple Music内で再読み込み」から再試行できます。Apple Musicが音声処理を保持している場合は、Apple Musicを開き直すと新版を読み込みます。

## クレジットとライセンス

音声処理の参考元は、nanbeimercoの[Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer)です。Vector版のソースは[Apache License 2.0](LICENSE)で公開しています。DexKitのネイティブ部分を含む依存ライブラリのライセンスは[NOTICE](NOTICE)とアプリのライセンス画面に記載しています。
