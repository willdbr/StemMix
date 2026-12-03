# StemMix

Aplicativo Android para músicos estudarem músicas separando o áudio em stems independentes: voz, bateria, baixo e outros instrumentos.

## Fluxo
1. Importe um arquivo de áudio do aparelho (não há integração com YouTube ou download de streaming).
2. O app envia o arquivo para o servidor StemMix configurado.
3. O servidor usa Demucs para separar os stems.
4. O app reproduz as faixas sincronizadas, com volume individual, mute e solo.

## Arquitetura
- `app/`: Android nativo em Kotlin + Jetpack Compose + Media3.
- `server/`: API FastAPI + Demucs + FFmpeg.
- `.github/workflows/android.yml`: compila APK de debug e publica como artefato do GitHub Actions.

## Backend
Consulte `server/README.md`. Requer Python 3.10+, FFmpeg e PyTorch. GPU NVIDIA é recomendada; CPU também pode funcionar, mas é mais lenta.

Configure o endereço do servidor no app (ex.: `http://192.168.0.10:8000`). O backend deve ser acessível pelo celular. Em produção, use HTTPS e autenticação.

## Privacidade e direitos
O áudio escolhido é enviado ao servidor configurado para processamento. Use somente arquivos que você possui ou tem autorização para processar. O StemMix não baixa músicas do YouTube nem de serviços de streaming.
