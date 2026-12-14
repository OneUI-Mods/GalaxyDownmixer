# Galaxy Downmixer

[日本語](README.md) · [English](README.en.md)

Apple MusicのDolby Atmos再生で12ch PCMが出力される場合に、ステレオへ変換するOneUI ModsのVectorモジュールです。通常のステレオ再生はそのまま通ります。

## 開発の背景

元プロジェクトの作者は、Apple MusicのDolby Atmos版に含まれる各チャンネルの情報やダイナミクスを、ステレオ機器でも生かすことを目指しました。スマートフォンの空間オーディオは、頭部伝達関数（HRTF）や残響によって聴こえ方を作ります。元プロジェクトではこうした処理を介さず、7.1.4chをマトリクス演算で左右に合成する手法を採り、Galaxy S21のOne UI 7で検証していました。[元プロジェクトの開発背景](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴)

OneUI Mods版でもこの考え方を採用しています。Vectorを使い、Apple Musicがデコーダーから受け取ったPCMをアプリ内で合成します。LFE（低域効果チャンネル）は専用のローパスフィルターを通し、変換後のトラックはAndroid 12L以降で空間化の対象から外します。

## インストール

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager)または[GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)から署名済みAPKをインストールします。
2. VectorでGalaxy Downmixerを有効にし、Apple Musicに適用します。
3. Galaxy Downmixerを開いて変換をオンにし、Apple MusicでDolby Atmos対応曲を再生します。

v0.3.0以前はパッケージIDが異なります。移行時は旧版をアンインストールしてから最新版をインストールし、VectorでApple Musicを選び直してください。

## 音声コントロール

- 対応する12ch PCMを変換中は、入力12chと出力2chのPeak・RMSメーターを表示します。
- ダウンミックス前に入力チャンネルを個別にミュートできます。
- Equalizer APO形式の共通PEQと左右独立PEQ、左右の出力入れ替えに対応します。
- 出力機器の種類や接続した機器ごとにプリセットを自動で切り替えます。

補正とメーターの対象は、このモジュールがApple Musicでダウンミックスした音声です。端末全体の音声に適用する機能はありません。詳細な使い方は[音声コントロールの記録](docs/audio-controls.md)を参照してください。

## 外観

アプリ全体でMaterial 3のダイナミックカラーを採用しています。対応端末では設定画面の **Material You** スイッチが初期設定でオンになり、壁紙の色に合わせてテーマカラーが変わります。オフにした場合や非対応端末では、標準のブルーテーマを使用します。

## 対応環境

- Android 12（API 31）以降の `arm64-v8a` 端末と、libxposed API 102に対応したVectorが必要です。機種名、One UIのバージョン、ビルド番号で制限しません。
- `AppleDexResolver` はDexKitでApple Musicの音声処理メソッドを動的に特定し、キャッシュした結果も再利用前に検証します。実行時にも音声構成を照合し、デコーダーが対応する12ch PCMを渡す場合にのみ変換します。互換性を確認できない経路では通常どおり再生します。
- 検証済みの環境や詳細は[互換性の検証記録](docs/compatibility.md)を参照してください。

v0.3.11のリリースAPK（`minSdk 31`、`targetSdk 37`）は `arm64-v8a` 専用です。言語リソースを英語と日本語に絞り、R8によるコード圧縮とリソース縮小を行うことで、APKサイズとApple Musicプロセス内でVectorが読み込むDEXのメモリ使用量を削減しています。

## クラッシュ保護

`CrashGuard` はApple Musicの連続クラッシュを検知すると、フックを自動で一時停止します。設定画面の「クラッシュ保護」カードで状態を確認できます。フックを再開するには、「保護状態をリセット」をタップしてからApple Musicを再起動してください。

## ホット更新

署名済みの公開版同士の更新時、VectorがApple Music内でコードを再読み込みできます。変換処理を使っている間は更新を保留します。再生終了後にアプリの「Apple Music内で再読み込み」から再試行できます。Apple Musicが音声ストリームを保持している場合は、Apple Musicを開き直すと新版を読み込みます。

## クレジットとライセンス

音声処理の参考元は、nanbeimercoの[Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer)です。Vector版のソースは[Apache License 2.0](LICENSE)で公開しています。DexKitのネイティブ部分を含む依存ライブラリのライセンス情報は[NOTICE](NOTICE)を参照してください。

設定の「オープンソースライセンス」では、アプリ本体とオープンソースライブラリをフルスクリーンの一覧でまとめて検索できます。各項目の詳細画面でライセンス全文を確認でき、「コピー」をタップすると全文がクリップボードに保存されます。
