# Galaxy Downmixer

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyDownmixer/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyDownmixer/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyDownmixer?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest)

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | **Português (Brasil)** | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

Um módulo Vector da OneUI Mods que faz downmix para estéreo quando a reprodução Dolby Atmos do Apple Music produz PCM de 12 canais. A reprodução estéreo normal passa sem alterações.

## Contexto

O projeto original buscou preservar as informações de cada canal e a dinâmica das faixas Dolby Atmos do Apple Music em equipamentos estéreo. O áudio espacial de smartphones costuma usar funções de transferência relacionadas à cabeça (HRTF) e reverberação; o projeto original contornou esses efeitos usando uma matriz para misturar os canais 7.1.4 em estéreo esquerdo e direito, testado em um Galaxy S21 com One UI 7. Veja o [contexto do projeto original (em japonês)](https://github.com/nanbeimerco/Galaxy-Downmixer/blob/b13b954d304d5703901d94b0d4601612924f0ff2/README.md#開発の背景と特徴).

A edição OneUI Mods Vector segue a mesma abordagem, misturando o PCM decodificado dentro do próprio Apple Music via Vector. O canal LFE (efeitos de baixa frequência) passa por um filtro passa-baixas dedicado, e as faixas convertidas são excluídas da espacialização do sistema no Android 12L e superior.

## Instalação

1. Instale o APK assinado pelo [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) ou pelo [GitHub Releases](https://github.com/OneUI-Mods/GalaxyDownmixer/releases/latest).
2. Ative o Galaxy Downmixer no Vector e adicione o Apple Music ao seu escopo.
3. Abra o Galaxy Downmixer, ative o downmix e reproduza uma faixa em Dolby Atmos no Apple Music.

Versões até a v0.3.0 usam um ID de pacote diferente. Ao atualizar a partir delas, desinstale a versão antiga antes de instalar a mais recente e selecione o Apple Music novamente no Vector.

## Controles de áudio

- Exibe medidores Peak e RMS de 12 canais de entrada e 2 canais de saída durante o downmix de PCM de 12 canais compatível.
- Permite silenciar canais de entrada individualmente antes do downmix.
- Suporta PEQ comum e PEQ independente para esquerda/direita no formato Equalizer APO, além de inversão dos canais de saída esquerdo e direito.
- Alterna predefinições automaticamente conforme o tipo de dispositivo de saída ou o dispositivo conectado.

A equalização e os medidores aplicam-se apenas ao áudio processado por este módulo dentro do Apple Music, não ao áudio de todo o sistema. Veja detalhes de uso nas [notas de controles de áudio (em japonês)](audio-controls.md).

## Idiomas suportados

A interface do app e o README oferecem suporte a **10 idiomas**:

- Japonês, inglês, coreano, chinês simplificado, chinês tradicional, russo, português (Brasil), indonésio, turco e espanhol

O app segue o idioma do sistema por padrão e oferece suporte à configuração de **Idiomas do app** do Android 13+ (`localeConfig`) nas Configurações do sistema.

## Aparência

O app utiliza Material 3 Dynamic Color em toda a interface. Em dispositivos compatíveis, a opção **Material You** vem ativada por padrão e adapta as cores ao seu papel de parede; quando desativada ou sem suporte, usa o tema azul padrão.

## Requisitos

- Requer um dispositivo `arm64-v8a` com Android 12 (`minSdk 31`) ou superior e Vector com suporte à libxposed API 102 (destino Android 17 / `targetSdk 37`). Não há restrições por modelo, versão da One UI ou número de compilação.
- O `AppleDexResolver` usa o DexKit para localizar dinamicamente o método de processamento de áudio do Apple Music e valida resultados em cache antes de reutilizá-los. Em tempo de execução, o módulo também verifica a configuração de áudio e faz downmix apenas quando o decodificador fornece PCM de 12 canais compatível; caso contrário, o Apple Music reproduz normalmente.
- Consulte as [notas de compatibilidade (em japonês)](compatibility.md) para ambientes verificados e detalhes.

Os APKs de lançamento têm como alvo apenas `arm64-v8a`, mantêm somente os 10 idiomas suportados (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`) via `localeFilters` e utilizam redução de código e recursos com R8 para diminuir o tamanho do APK e a memória ocupada pelo DEX carregado no processo do Apple Music.

## Proteção contra falhas

O `CrashGuard` ignora encerramentos normais de processo e pausa os hooks automaticamente caso o Apple Music trave repetidamente. Veja o status no cartão **Proteção contra falhas** nas configurações; para retomar, toque em **Redefinir proteção contra falhas** e reinicie o Apple Music.

## Recarregamento a quente

Ao atualizar entre versões públicas assinadas, o Vector pode recarregar o módulo a quente dentro do Apple Music. O recarregamento é adiado enquanto o downmix estiver ativo; após parar a reprodução, você pode tentar novamente em **Recarregar no Apple Music** no app. Se o Apple Music mantiver o fluxo de áudio aberto, reabra o Apple Music para carregar a nova versão.

## Créditos e licença

O processamento de áudio é inspirado no [Galaxy-Downmixer](https://github.com/nanbeimerco/Galaxy-Downmixer) de nanbeimerco. O código-fonte da edição Vector está sob a [Apache License 2.0](../LICENSE). Veja [NOTICE](../NOTICE) para informações de licenças de terceiros, incluindo os componentes nativos do DexKit.

Nas configurações, **Licenças de código aberto** mostra o app e suas bibliotecas de código aberto em uma lista em tela cheia pesquisável, permitindo ler o texto completo e copiá-lo para a área de transferência.

## Apoie o desenvolvimento

Se este projeto é útil para você, considere apoiar meu trabalho pelo [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoie o desenvolvimento](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
