# StemMix

Aplicativo Android para músicos estudarem músicas separando o áudio em seis faixas independentes: voz, bateria, baixo, guitarra, piano e outros.

## Processamento local (offline)

- Importe arquivos de áudio do aparelho (MP3, WAV e formatos decodificados pelo Android).
- Na primeira utilização, o app baixa o modelo oficial Demucs v4.1.0 (55 MB) e valida seu SHA-256.
- O modelo fica salvo no aparelho. Depois do primeiro download, a separação funciona sem internet e sem servidor.
- A separação roda em C++ no próprio Android, usando CPU e GPU Vulkan quando compatível.
- As seis faixas são salvas localmente e podem ser mixadas com volume individual, mute e solo.

## Requisitos

- Android 10 ou superior (API 29+).
- Aparelho ARM64. Mais memória livre melhora a velocidade e estabilidade.
- A separação é pesada: aparelhos com pouca RAM podem demorar ou não conseguir processar músicas longas. O app usa um segmento por vez como configuração conservadora.

## Build

Execute `bash scripts/prepare-native.sh` para obter o motor nativo e o submódulo Eigen. Depois compile com Android NDK 27.2.12479018 e CMake 3.22.1. O GitHub Actions executa essa preparação automaticamente e publica o APK de debug como artefato.

## Privacidade

O áudio permanece no aparelho. O app não envia músicas para servidores e não integra com YouTube ou serviços de streaming. A conexão é usada apenas para baixar o modelo na primeira execução (ou quando o usuário pedir atualização).

## Licenças

O motor nativo e os pesos Demucs são MIT. Eigen é MPL-2.0. Consulte os repositórios originais para os avisos completos.
