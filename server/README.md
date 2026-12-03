# StemMix API

Backend local/remoto que recebe um arquivo de áudio autorizado e devolve os stems separados pelo Demucs.

## Requisitos
- Python 3.10 ou 3.11
- FFmpeg instalado e disponível no PATH
- PyTorch compatível com seu hardware; GPU NVIDIA/CUDA é recomendada

## Instalação

```bash
python -m venv .venv
# Windows: .venv\\Scripts\\activate
# Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
uvicorn main:app --host 0.0.0.0 --port 8000
```

Configure no Android o endereço acessível pelo celular, por exemplo `http://192.168.0.20:8000`. Para uso fora da rede local, configure HTTPS e autenticação antes de expor o serviço.

Variáveis: `STEMMIX_MODEL` (padrão `htdemucs`), `STEMMIX_DEVICE` (padrão `cuda`; use `cpu` sem GPU), `STEMMIX_MAX_MB` (padrão 100).

O modelo padrão retorna quatro stems: drums, bass, vocals e other. O Android disponibiliza controle individual de volume, mute e solo.
