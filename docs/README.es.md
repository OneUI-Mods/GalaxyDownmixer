# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | **Español**

Un módulo Vector de OneUI Mods que realiza downmix a estéreo cuando la reproducción Dolby Atmos de Apple Music genera PCM de 12 canales. La reproducción estéreo normal pasa sin cambios.

## Antecedentes

El proyecto original buscaba preservar la información de cada canal y la dinámica de las pistas Dolby Atmos de Apple Music en equipos estéreo. El audio espacial de los smartphones suele utilizar funciones de transferencia relacionadas con la cabeza (HRTF) y reverberación; el proyecto original evitó esos efectos mezclando 7.1.4 canales en estéreo izquierdo y derecho mediante una matriz, y lo probó en un Galaxy S21 con One UI 7. Consulta los [antecedentes del proyecto original (en japonés)](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴).

La edición OneUI Mods Vector sigue el mismo enfoque, mezclando el PCM decodificado dentro de Apple Music mediante Vector. El canal LFE pasa por un filtro paso bajo dedicado y las pistas convertidas se excluyen de la espacialización del sistema en Android 12L y posteriores.

## Instalación

1. Instala el APK firmado desde [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) o [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest).
2. Activa Galaxy Downmixer en Vector y añade Apple Music a su alcance.
3. Abre Galaxy Downmixer, activa el downmix y reproduce una pista Dolby Atmos en Apple Music.

Las versiones hasta v0.3.0 inclusive utilizan un ID de paquete distinto. Si actualizas desde una de ellas, desinstálala antes de instalar la última versión y vuelve a seleccionar Apple Music en Vector.

## Controles de audio

- Muestra medidores Peak y RMS de 12 canales de entrada y 2 canales de salida mientras se procesa PCM de 12 canales compatible.
- Permite silenciar canales de entrada individuales antes del downmix.
- Admite PEQ común y PEQ izquierdo/derecho independiente en formato Equalizer APO, así como intercambio de canales de salida izquierdo y derecho.
- Cambia de ajuste preestablecido automáticamente según el tipo de dispositivo de salida o el dispositivo concreto conectado.

La ecualización y los medidores se aplican únicamente al audio convertido por este módulo dentro de Apple Music, no al audio global del sistema. Consulta los detalles de uso en las [notas de controles de audio (en japonés)](audio-controls.md).

## Idiomas compatibles

Tanto la interfaz de la aplicación como el README admiten **10 idiomas**:

- Japonés, inglés, coreano, chino simplificado, chino tradicional, ruso, portugués (Brasil), indonesio, turco y español

De forma predeterminada sigue el idioma del sistema y es compatible con los ajustes de **Idiomas de las aplicaciones** de Android 13+ (`localeConfig`) en los Ajustes del sistema.

## Apariencia

La aplicación utiliza Material 3 Dynamic Color en toda su interfaz. En dispositivos compatibles, el interruptor **Material You** viene activado de forma predeterminada y adapta los colores al fondo de pantalla; si se desactiva o el dispositivo no es compatible, utiliza el tema azul estándar.

## Requisitos

- Requiere un dispositivo `arm64-v8a` con Android 12 (`minSdk 31`) o posterior y Vector compatible con libxposed API 102 (destino Android 17 / `targetSdk 37`). No hay restricciones por modelo de dispositivo, versión de One UI o número de compilación.
- `AppleDexResolver` emplea DexKit para localizar dinámicamente el método de procesamiento de audio de Apple Music y valida los resultados en caché antes de reutilizarlos. En tiempo de ejecución también comprueba la configuración de audio y realiza downmix solo cuando el decodificador entrega PCM de 12 canales compatible; en caso contrario, Apple Music reproduce con normalidad.
- Consulta las [notas de compatibilidad (en japonés)](compatibility.md) para ver los entornos verificados y más detalles.

Los APK de lanzamiento apuntan exclusivamente a `arm64-v8a`, conservan solo los 10 idiomas compatibles (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`) mediante `localeFilters` y utilizan reducción de código y recursos con R8 para disminuir el tamaño del APK y la memoria DEX que Vector carga en el proceso de Apple Music.

## Protección contra cierres

`CrashGuard` ignora las finalizaciones normales de proceso y pausa automáticamente los hooks si Apple Music se cierra repetidamente. Puedes ver el estado en la tarjeta **Protección contra cierres** de los ajustes; para reanudar los hooks, toca **Restablecer protección contra cierres** y reinicia Apple Music.

## Recarga en caliente

Al actualizar entre versiones públicas firmadas, Vector puede recargar el módulo en caliente dentro de Apple Music. La recarga se pospone mientras el downmix está activo; al detener la reproducción puedes reintentarla mediante **Recargar en Apple Music** en la app. Si Apple Music mantiene abierto el flujo de audio, vuelve a abrir Apple Music para cargar la nueva versión.

## Créditos y licencia

El procesamiento de audio está inspirado en [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer) de nanbeimerco. El código fuente de la edición Vector se distribuye bajo [Apache License 2.0](../LICENSE). Consulta [NOTICE](../NOTICE) para ver la información de licencias de terceros, incluidos los componentes nativos de DexKit.

En los ajustes, **Licencias de código abierto** muestra la app y sus bibliotecas de código abierto en una lista a pantalla completa con búsqueda, donde puedes leer el texto completo y copiarlo al portapapeles.

## Apoya el desarrollo

Si este proyecto te resulta útil, puedes apoyar mi trabajo a través de [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoya el desarrollo](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
