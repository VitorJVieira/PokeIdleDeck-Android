# PokeIdle Deck — Android

Versão Android do PokeIdle Deck: várias contas do pokeidle.io no mesmo app, cada uma com o próprio
perfil (cookies e localStorage separados), como os perfis do WebView2 no Windows.

## O que tem

| Onde | O quê |
|---|---|
| Barra de contas (abaixo do título) | Toque para trocar de conta |
| Segurar o nome da conta | Renomear, recarregar, som, desligar/ligar, apagar os dados (entrar de novo), remover |
| **＋** | Nova conta |
| **⚡** | ULTRA em todas as contas (desliga animações e transições) |
| Menu ⋮ → Contas na tela | 1, 2 ou 4 contas visíveis ao mesmo tempo (grade 2×2) |
| Menu ⋮ → Zoom | Zoom de todas as contas |
| Menu ⋮ → Manter rodando em segundo plano | Notificação fixa que segura o app vivo com a tela apagada |

O botão Voltar navega para trás dentro da conta e, no fim, só minimiza o deck — não fecha as contas.
Tudo fica salvo sozinho.

## Ainda não portado

Estes recursos da versão Windows dependem do código original, que não está publicado no repositório:
lives da Twitch/Kick e resgate de pontos, recompra automática, fila de PvP, botão de voto do IdleHub,
eco de cliques entre contas e extensões.

## Requisitos

- Android 8.0 ou mais novo.
- Para separar as contas: **Android System WebView 110 ou mais novo** (atualize pela Play Store). Num
  WebView antigo o app funciona, mas todas as contas compartilham o mesmo login.

## Como gerar o APK

**Pelo GitHub (sem instalar nada):** com a pasta `android/` e o arquivo `.github/workflows/android.yml`
no repositório, o workflow **Android APK** roda a cada push na `main`. O APK fica em
*Actions → (execução) → Artifacts → PokeIdleDeck-android*. Ao publicar uma release, o
`PokeIdleDeck.apk` é anexado a ela automaticamente.

**No PC:** abra a pasta `android/` no Android Studio e use *Build → Build APK(s)*, ou rode
`./gradlew assembleRelease` (JDK 17 + Android SDK 35). O APK sai em
`app/build/outputs/apk/release/`.

O APK é assinado com a chave de debug, então o Android pede para permitir "instalar apps de fontes
desconhecidas". Para a Play Store, configure uma chave própria em `app/build.gradle.kts`.

Projeto de fã, não oficial.
