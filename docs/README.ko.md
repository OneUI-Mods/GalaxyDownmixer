# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

[日本語](../README.md) | [English](../README.en.md) | **한국어** | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

Apple Music의 Dolby Atmos 재생에서 12채널 PCM이 출력될 때 이를 스테레오로 다운믹스하는 OneUI Mods Vector 모듈입니다. 일반 스테레오 재생은 변경 없이 그대로 통과합니다.

## 개발 배경

원본 프로젝트는 Apple Music Dolby Atmos 음원의 각 채널 정보와 다이내믹스를 스테레오 기기에서도 온전히 살리는 것을 목표로 했습니다. 스마트폰의 공간 음향은 머리 전달 함수(HRTF)와 잔향 효과로 소리를 가공합니다. 원본 프로젝트는 이러한 효과를 거치지 않고 7.1.4채널을 행렬 연산으로 좌우 스테레오로 합성하는 방식을 채택해 Galaxy S21(One UI 7)에서 검증했습니다. 자세한 내용은 [원본 프로젝트 개발 배경(일본어)](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴)을 참고하세요.

OneUI Mods Vector 버전도 같은 접근 방식을 따르며, Vector를 통해 Apple Music이 디코더로부터 받은 PCM을 앱 내부에서 합성합니다. LFE(저역 효과 채널)는 전용 로우패스 필터를 거치며, 변환된 트랙은 Android 12L 이상에서 시스템 공간 음향 대상에서 제외됩니다.

## 설치 방법

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 또는 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)에서 서명된 APK를 설치합니다.
2. Vector에서 Galaxy Downmixer를 활성화하고 Apple Music을 적용 범위에 추가합니다.
3. Galaxy Downmixer를 열어 변환을 켜고 Apple Music에서 Dolby Atmos 지원 곡을 재생합니다.

v0.3.0 이하 버전은 패키지 ID가 다릅니다. 업그레이드 시 구버전을 먼저 제거한 뒤 최신 버전을 설치하고 Vector에서 Apple Music을 다시 선택하세요.

## 오디오 제어

- 호환되는 12채널 PCM을 변환하는 동안 입력 12채널과 출력 2채널의 Peak·RMS 미터를 표시합니다.
- 다운믹스 전에 각 입력 채널을 개별 음소거할 수 있습니다.
- Equalizer APO 형식의 공통 PEQ, 좌우 독립 PEQ 및 좌우 출력 채널 교체를 지원합니다.
- 출력 기기 유형이나 연결된 특정 기기에 따라 프리셋을 자동으로 전환합니다.

이퀄라이저와 미터는 Apple Music 내부에서 본 모듈이 다운믹스한 오디오에만 적용되며 기기 전체 오디오에는 적용되지 않습니다. 자세한 사용법은 [오디오 제어 기록(일본어)](audio-controls.md)을 참고하세요.

## 지원 언어

앱 UI와 README 모두 **10개 언어**를 지원합니다.

- 일본어, 영어, 한국어, 중국어 간체, 중국어 번체, 러시아어, 포르투갈어(브라질), 인도네시아어, 튀르키예어, 스페인어

기본값은 시스템 언어를 따르며 Android 13 이상 OS의 **앱별 언어** 설정(`localeConfig`)을 지원해 기기 설정에서 앱 표시 언어를 개별적으로 변경할 수 있습니다.

## 테마 및 외관

앱 전반에 Material 3 다이내믹 컬러를 적용했습니다. 지원 기기에서는 설정의 **Material You** 스위치가 기본으로 켜져 배경화면 색상에 맞춰 테마가 변경되며, 끄거나 미지원 기기에서는 기본 블루 테마를 사용합니다.

## 지원 환경

- Android 12(`minSdk 31`) 이상의 `arm64-v8a` 기기와 libxposed API 102를 지원하는 Vector가 필요합니다. 대상 버전은 Android 17(`targetSdk 37`)이며 기기 모델, One UI 버전, 빌드 번호에 따른 제한은 없습니다.
- `AppleDexResolver`는 DexKit으로 Apple Music의 오디오 처리 메서드를 동적으로 찾고 캐시 결과도 재사용 전에 검증합니다. 실행 중에도 오디오 구성을 대조해 디코더가 호환되는 12채널 PCM을 전달할 때만 변환하며, 호환성을 확인할 수 없으면 일반 재생으로 폴백합니다.
- 검증된 환경과 세부 내용은 [호환성 검증 기록(일본어)](compatibility.md)을 참고하세요.

릴리스 APK는 `arm64-v8a` 전용이며 `localeFilters`로 지원하는 10개 로캘(`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`)만 유지하고 R8 코드·리소스 축소를 적용해 APK 크기와 Apple Music 프로세스 내 DEX 메모리 사용량을 줄였습니다.

## 충돌 보호

`CrashGuard`는 정상적인 프로세스 종료를 제외하고 Apple Music의 연속 충돌이 감지되면 후킹을 자동으로 일시 중지합니다. 설정의 **충돌 보호** 카드에서 상태를 확인할 수 있으며, 후킹을 재개하려면 **보호 상태 재설정**을 탭한 뒤 Apple Music을 다시 시작하세요.

## 핫 리로드

서명된 공개 릴리스 간 업데이트 시 Vector가 Apple Music 내에서 모듈 코드를 다시 불러올 수 있습니다. 다운믹스가 활성화된 동안에는 리로드가 보류되며, 재생 종료 후 앱의 **Apple Music 내에서 다시 불러오기**로 재시도할 수 있습니다. Apple Music이 오디오 스트림을 유지하고 있다면 Apple Music을 다시 실행하면 새 버전이 로드됩니다.

## 크레딧 및 라이선스

오디오 처리는 nanbeimerco의 [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer)를 참고했습니다. Vector 버전 소스는 [Apache License 2.0](../LICENSE)로 공개되며, DexKit 네이티브 구성 요소를 포함한 의존 라이브러리 라이선스 정보는 [NOTICE](../NOTICE)를 참고하세요.

설정의 **오픈소스 라이선스**에서 앱 본체와 오픈소스 라이브러리를 전체 화면 목록으로 통합 검색하고, 상세 화면에서 전문을 열람·복사할 수 있습니다.

## 개발 후원하기

이 프로젝트가 도움이 되었다면 [GitHub Sponsors](https://github.com/sponsors/ryuya0124)를 통해 개발을 후원해 주세요.

[![개발 후원하기](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
