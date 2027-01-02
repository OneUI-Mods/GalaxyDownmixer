# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | **Bahasa Indonesia** | [Türkçe](README.tr.md) | [Español](README.es.md)

Modul Vector dari OneUI Mods yang melakukan downmix output PCM 12-kanal dari pemutaran Dolby Atmos Apple Music ke stereo. Pemutaran stereo biasa diteruskan tanpa perubahan.

## Latar belakang

Proyek asli bertujuan mempertahankan informasi kanal dan dinamika trek Dolby Atmos Apple Music pada perangkat stereo. Audio spasial ponsel biasanya menggunakan HRTF dan reverb; proyek asli melewati efek tersebut dengan mencampur kanal 7.1.4 ke stereo kiri dan kanan menggunakan perhitungan matriks, serta diuji pada Galaxy S21 dengan One UI 7. Lihat [latar belakang proyek asli (Bahasa Jepang)](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴).

Edisi OneUI Mods Vector mengikuti pendekatan yang sama dengan mencampur PCM hasil dekoder langsung di dalam Apple Music melalui Vector. Kanal LFE melewati filter low-pass khusus, dan trek hasil konversi dikecualikan dari spasialisasi sistem pada Android 12L ke atas.

## Pemasangan

1. Pasang APK bertanda tangan dari [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) atau [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest).
2. Aktifkan Galaxy Downmixer di Vector lalu tambahkan Apple Music ke cakupannya.
3. Buka Galaxy Downmixer, aktifkan downmix, lalu putar lagu Dolby Atmos di Apple Music.

Versi hingga v0.3.0 memakai ID paket berbeda. Saat meningkatkan dari versi tersebut, hapus pemasangan versi lama terlebih dahulu, lalu pasang rilis terbaru dan pilih ulang Apple Music di Vector.

## Kontrol audio

- Menampilkan meter Peak dan RMS 12-kanal input dan 2-kanal output saat PCM 12-kanal yang kompatibel sedang di-downmix.
- Mendukung pembisuan tiap kanal input secara terpisah sebelum downmix.
- Mendukung PEQ bersama dan PEQ kiri/kanan terpisah berformat Equalizer APO, serta penukaran kanal output kiri/kanan.
- Mengganti preset otomatis berdasarkan jenis perangkat output atau perangkat tertentu yang terhubung.

Ekualisasi dan meter hanya berlaku untuk audio yang di-downmix oleh modul ini di dalam Apple Music, bukan audio seluruh sistem. Lihat detail penggunaan di [catatan kontrol audio (Bahasa Jepang)](audio-controls.md).

## Bahasa yang didukung

UI aplikasi dan README mendukung **10 bahasa**:

- Jepang, Inggris, Korea, Tionghoa Sederhana, Tionghoa Tradisional, Rusia, Portugis (Brasil), Indonesia, Turki, dan Spanyol

Secara default aplikasi mengikuti bahasa sistem dan mendukung pengaturan **Bahasa aplikasi** per-aplikasi pada Android 13+ (`localeConfig`) di Pengaturan sistem.

## Tampilan

Aplikasi memakai Material 3 Dynamic Color secara menyeluruh. Pada perangkat yang mendukung, sakelar **Material You** di pengaturan aktif secara default mengikuti warna wallpaper; jika dimatikan atau tidak didukung, tema biru standar digunakan.

## Persyaratan

- Memerlukan perangkat `arm64-v8a` dengan Android 12 (`minSdk 31`) atau lebih baru serta Vector yang mendukung libxposed API 102 (target Android 17 / `targetSdk 37`). Tidak ada pembatasan model perangkat, versi One UI, atau nomor build.
- `AppleDexResolver` menggunakan DexKit untuk menemukan metode pemrosesan audio Apple Music secara dinamis dan memvalidasi hasil cache sebelum dipakai ulang. Saat berjalan, modul juga memeriksa konfigurasi audio dan hanya melakukan downmix jika dekoder mengirimkan PCM 12-kanal yang kompatibel; bila tidak, Apple Music kembali ke pemutaran normal.
- Lihat [catatan kompatibilitas (Bahasa Jepang)](compatibility.md) untuk lingkungan yang telah diverifikasi dan detailnya.

APK rilis hanya menargetkan `arm64-v8a`, hanya mempertahankan 10 bahasa yang didukung (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`) melalui `localeFilters`, serta memakai pengecilan kode dan sumber daya R8 untuk memperkecil ukuran APK dan penggunaan memori DEX yang dimuat Vector ke proses Apple Music.

## Perlindungan crash

`CrashGuard` mengabaikan keluar proses normal dan menjeda hook secara otomatis jika Apple Music crash berulang kali. Periksa status pada kartu **Perlindungan crash** di pengaturan; untuk melanjutkan hook, ketuk **Atur ulang perlindungan crash** lalu mulai ulang Apple Music.

## Muat ulang panas (Hot reload)

Saat memperbarui antar rilis publik bertanda tangan, Vector dapat memuat ulang modul secara panas di dalam Apple Music. Muat ulang ditunda selama downmix aktif; setelah pemutaran berhenti, Anda dapat mencoba lagi lewat **Muat ulang di Apple Music** dalam aplikasi. Jika Apple Music masih menahan aliran audio, buka ulang Apple Music untuk memuat versi baru.

## Kredit dan lisensi

Pemrosesan audio terinspirasi oleh [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer) karya nanbeimerco. Kode sumber edisi Vector dilisensikan di bawah [Apache License 2.0](../LICENSE). Lihat [NOTICE](../NOTICE) untuk informasi lisensi pihak ketiga termasuk komponen native DexKit.

Di pengaturan, **Lisensi sumber terbuka** menampilkan aplikasi beserta pustaka sumber terbukanya dalam satu daftar layar penuh yang dapat dicari, dibaca teks lengkapnya, dan disalin ke papan klip.

## Dukung pengembangan

Jika proyek ini bermanfaat bagi Anda, Anda bisa mendukung pengembangannya melalui [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Dukung pengembangan](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
