# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | **Türkçe** | [Español](README.es.md)

Apple Music Dolby Atmos oynatımı 12 kanallı PCM çıkışı verdiğinde bunu stereoya dönüştüren OneUI Mods Vector modülüdür. Normal stereo oynatımı değiştirilmeden geçer.

## Geliştirme arka planı

Özgün proje, Apple Music Dolby Atmos parçalarındaki kanal bilgilerini ve dinamikleri stereo sistemlerde de korumayı amaçlamıştır. Akıllı telefon uzamsal sesi genellikle HRTF ve yankı efektleriyle sesi şekillendirir; özgün proje bu efektleri atlayarak 7.1.4 kanalı matris hesaplamasıyla sol ve sağ stereoya karıştırmış ve One UI 7 çalıştıran bir Galaxy S21 üzerinde doğrulamıştır. Bkz. [özgün proje arka planı (Japonca)](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴).

OneUI Mods Vector sürümü aynı yaklaşımı izleyerek kod çözücüden gelen PCM verisini Vector aracılığıyla doğrudan Apple Music içinde karıştırır. LFE (düşük frekans efektleri) kanalı özel bir alçak geçiren filtreden geçer ve dönüştürülen parçalar Android 12L ve sonrasında sistem uzamsallaştırmasının dışında tutulur.

## Kurulum

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) veya [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest) üzerinden imzalı APK’yı yükleyin.
2. Vector’da Galaxy Downmixer’ı etkinleştirin ve Apple Music’i kapsamına ekleyin.
3. Galaxy Downmixer’ı açıp dönüştürmeyi etkinleştirin ve Apple Music’te Dolby Atmos destekli bir parça çalın.

v0.3.0 ve önceki sürümler farklı bir paket kimliği kullanır. Bu sürümlerden yükseltiyorsanız önce eski sürümü kaldırın, ardından en son sürümü yükleyip Vector’da Apple Music’i tekrar seçin.

## Ses kontrolleri

- Uyumlu 12 kanallı PCM dönüştürülürken 12 kanallı giriş ve 2 kanallı çıkış Peak/RMS göstergelerini gösterir.
- Dönüştürmeden önce giriş kanallarını tek tek sessize almayı sağlar.
- Equalizer APO biçiminde ortak PEQ, bağımsız sol/sağ PEQ ve sol/sağ çıkış kanalı takasını destekler.
- Çıkış cihazı türüne veya bağlı belirli cihaza göre ön ayarları otomatik olarak değiştirir.

Ekolayzer ve göstergeler yalnızca bu modülün Apple Music içinde dönüştürdüğü sese uygulanır; sistem genelindeki sese uygulanmaz. Ayrıntılar için [ses kontrolleri notlarına (Japonca)](audio-controls.md) bakın.

## Desteklenen diller

Hem uygulama arayüzü hem de README **10 dili** destekler:

- Japonca, İngilizce, Korece, Basitleştirilmiş Çince, Geleneksel Çince, Rusça, Portekizce (Brezilya), Endonezce, Türkçe ve İspanyolca

Uygulama varsayılan olarak sistem dilini kullanır ve Android 13+ sistem Ayarları’ndaki **Uygulama dilleri** (`localeConfig`) özelliğini destekler.

## Görünüm

Uygulama genelinde Material 3 Dynamic Color kullanılır. Desteklenen cihazlarda ayarlardaki **Material You** anahtarı varsayılan olarak açıktır ve renkleri duvar kağıdınıza uyarlar; kapalıyken veya desteklenmeyen cihazlarda standart mavi tema kullanılır.

## Gereksinimler

- Android 12 (`minSdk 31`) veya üzeri çalışan `arm64-v8a` cihaz ve libxposed API 102 destekli Vector gerektirir (hedef Android 17 / `targetSdk 37`). Cihaz modeli, One UI sürümü veya derleme numarası kısıtlaması yoktur.
- `AppleDexResolver`, Apple Music’in ses işleme metodunu DexKit ile dinamik olarak bulur ve önbellekteki sonuçları yeniden kullanmadan önce doğrular. Çalışma zamanında ses yapılandırmasını da kontrol ederek yalnızca uyumlu 12 kanallı PCM geldiğinde dönüştürme yapar; aksi hâlde normal oynatıma geçer.
- Doğrulanmış ortamlar ve ayrıntılar için [uyumluluk notlarına (Japonca)](compatibility.md) bakın.

Yayın APK’ları yalnızca `arm64-v8a` hedefler, `localeFilters` ile yalnızca desteklenen 10 dili (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`) tutar ve R8 kod/kaynak küçültmesi kullanarak APK boyutunu ve Vector’un Apple Music sürecine yüklediği DEX bellek kullanımını azaltır.

## Çökme koruması

`CrashGuard`, normal süreç çıkışlarını hariç tutar ve Apple Music art arda çökerse kancaları otomatik olarak duraklatır. Durumu ayarlardaki **Çökme koruması** kartından görebilirsiniz; devam ettirmek için **Çökme korumasını sıfırla** seçeneğine dokunup Apple Music’i yeniden başlatın.

## Sıcak yeniden yükleme

İmzalı genel sürümler arasında güncelleme yaparken Vector, modülü Apple Music içinde sıcak olarak yeniden yükleyebilir. Dönüştürme etkinken yükleme ertelenir; oynatma durduktan sonra uygulamadaki **Apple Music içinde yeniden yükle** seçeneğiyle tekrar deneyebilirsiniz. Apple Music ses akışını tutmaya devam ederse yeni sürümü yüklemek için Apple Music’i yeniden açın.

## Katkı ve lisans

Ses işleme, nanbeimerco’nun [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer) projesinden esinlenmiştir. Vector sürümünün kaynak kodu [Apache License 2.0](../LICENSE) ile lisanslanmıştır. DexKit’in yerel bileşenleri dahil üçüncü taraf lisans bilgileri için [NOTICE](../NOTICE) dosyasına bakın.

Ayarlardaki **Açık kaynak lisansları** ekranı, uygulamayı ve açık kaynak kütüphanelerini aranabilir tek bir tam ekran listede sunar; tam lisans metnini okuyabilir ve panoya kopyalayabilirsiniz.

## Geliştirmeye destek olun

Bu projeyi yararlı bulduysanız çalışmalarıma [GitHub Sponsors](https://github.com/sponsors/ryuya0124) üzerinden destek olabilirsiniz.

[![Geliştirmeye destek olun](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
