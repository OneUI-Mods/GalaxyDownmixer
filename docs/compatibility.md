# 互換性の検証

| 環境 | 検証したこと |
| --- | --- |
| Galaxy S26 Ultra・One UI 9・Android 17・BZK6 | 0.1.0試験版でApple Music 7.0.3の実再生を観測。Dolby E-AC-3 JOCデコーダーは12ch、AudioTrackは48 kHz・PCM16・2ch。変換後のトラックでシステムのSpatializerを迂回したことを確認。通常のステレオも再生できた。 |
| AOSP Android 12・15・16・17、arm64 | 0.2.0で実機取得のApple Music 7.0.3をDexKitで検索。16・24・32-bit PCMと高解像度変換のオン／オフ各組合せで、最終的な出力が2chになること、もとの構成にも戻せることを確認。実際の音声は再生していない。 |
| それ以外の機種とAndroidバージョン | 機種別の制限はない。実際の動作にはVectorと、Apple Musicからの対応する12ch PCMが必要。 |

## 国内版Galaxyのファームウェア照合

| 機種 | One UI 8.5 / Android 16 | One UI 9 / Android 17 |
| --- | --- | --- |
| Galaxy S24 Ultra (SM-S928Q) | `S928QOPS1DZH1` | `S928QOPU1EZK4` |
| Galaxy S25 Ultra (SM-S938Q) | `S938QOPS1CZH6` | `S938QOPU1DZJC` |
| Galaxy Z Fold7 (SM-F966Q) | `F966QOPS1BZH4` | `F966QOPU1CZJD` |
| Galaxy Z Flip7 (SM-F766Q) | `F766QOPS1BZH3` | `F766QOPU1CZJD` |
| Galaxy S26 Ultra (SM-S948Q) | `S948QOPS1AZHL` | `S948QOPS1BZK6`（12chを実機で観測） |

表の9本の純正ファームウェアを展開し、すべてでDolby E-AC-3 JOCの登録、48 kHz、チャンネル数上限16、arm64のCodec2デコーダーを確認しました。One UI 9の4機種は、実機確認済みのS26 Ultra BZK6とDolbyコア `libddp.so` のSHA-256が一致しました。Codec2のラッパーはS25 UltraとFold7で一致し、S24 Ultra、Flip7、S26 Ultraではそれぞれ異なります。One UI 8.5は機種により2種類のDolbyコアでした。

いずれも変換の前提となるDolbyの経路があります。ファームウェア上の上限は、実際に再生したときにApple Musicが12chを受け取ることの確認とは別です。表のS26 Ultra以外では、端末の出力先や設定まで含めた実再生をまだ確認していません。

Apple MusicのベースAPKとDEX入りのsplitを、音声構成メソッドの引数・戻り値とPCMプロセッサーのフィールド構造で検索します。一意に解決したあと、ホストのプロセッサーABI、フィールド型、12ch・2chのチャンネルマスクを照合します。試験には音声構成メソッドとチャンネルマスク取得メソッドの名称を変えた構成も含めています。大幅な構造変更や曖昧な一致では変換を適用しません。

Android 12L以降では、変換後のAudioTrackにAndroid標準の空間化を適用しない属性を指定します。Android 12では対応する属性APIがないため、PCM変換のみ行います。パススルー、トンネリング、カスタムチャンネルマップを使う再生は従来どおりです。

ホット更新は、旧版のPCMプロキシをApple Musicが参照している間、および音声構成の実行中に保留します。再読み込み時は同じApple Musicプロセス内のメソッドを再照合してVectorのフックを置き換えます。保留条件は単体試験で確認済みです。公開版でのVector実機ホット更新と、Galaxy S26 Ultra以外での実音再生は未検証です。
