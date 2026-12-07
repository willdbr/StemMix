# DAW Android (MVP)

Sequenciador de 16 passos com 4 instrumentos sintetizados (bumbo, caixa, chimbal, palma).

- Áudio: C++ + Oboe (baixa latência) em `app/src/main/cpp`
- Interface: Kotlin + Jetpack Compose em `app/src/main/java/com/example/daw`

## Como abrir
1. Android Studio (Koala ou mais novo) > Open > pasta `DawAndroid`
2. Em SDK Manager > SDK Tools, instale **NDK (Side by side)** e **CMake 3.22.1**
3. Aguarde o Gradle sincronizar (ele gera o wrapper se faltar)
4. Rode no celular (modo desenvolvedor + depuração USB) ou emulador

## Próximos passos
Sampler (carregar WAV), Piano Roll + sintetizador, Mixer, Playlist, salvar projeto e exportar WAV.

## Build automático

Cada alteração nesta pasta dispara o workflow `Build DAW Android APK`. O APK de depuração é publicado como artefato do GitHub Actions. O build usa NDK 27.2 e runtime C++ compartilhado para compatibilidade com Oboe.
