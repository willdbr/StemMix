# StemMix

App Android que separa uma música do YouTube em faixas (voz, violão/guitarra, bateria, baixo, piano, outros) e deixa você controlar o volume de cada uma.

## Como funciona

```
Celular (app)  ──link──►  Servidor (PC)  ──►  yt-dlp baixa o áudio
      ▲                                        Demucs separa em 6 faixas
      └────────── baixa as faixas (mp3) ◄──────┘
```

A separação usa uma rede neural pesada (Demucs), que não roda no celular. Por isso há um **servidor** (seu PC, de preferência com placa NVIDIA) e o **app**. As faixas ficam salvas no celular, então depois de separada a música toca offline.

## 1. Servidor

Requisitos: Python 3.10 ou 3.11, `ffmpeg` instalado e, de preferência, uma GPU NVIDIA (com GPU leva cerca de 1 min por música; só com CPU, 5 a 10 min).

```bash
cd server
python -m venv venv
source venv/bin/activate        # Windows: venv\Scripts\activate
pip install -r requirements.txt
# Opcional: defina um token para proteger o servidor
export STEMMIX_TOKEN=minha-senha
uvicorn main:app --host 0.0.0.0 --port 8000
```

Variáveis opcionais: `STEMMIX_MODEL` (padrão `htdemucs_6s`; use `htdemucs` para 4 faixas), `STEMMIX_MAX_MINUTES` (padrão 12), `STEMMIX_DEVICE` (`cuda` ou `cpu`), `STEMMIX_DATA` (pasta de dados).

Se o yt-dlp reclamar de extração do YouTube, atualize (`pip install -U yt-dlp`) e instale o Deno, que versões recentes usam para o YouTube.

**Acesso pelo celular:** na mesma rede Wi-Fi use `http://IP-DO-PC:8000`. Para usar fora de casa, use Tailscale ou um túnel (Cloudflare Tunnel) e defina o token.

## 2. App

1. Crie um repositório no GitHub e envie o conteúdo desta pasta.
2. Vá em **Actions → Build APK** (roda sozinho a cada envio) e baixe o artefato `StemMix-debug` (`app-debug.apk`).
3. Instale no celular e, na tela inicial, abra **Servidor** e informe o endereço (e o token, se usou).

## Usando

- Cole o link do YouTube e toque em **Separar faixas**. Também dá para usar **Compartilhar → StemMix** direto no app do YouTube.
- No player: um controle de volume por faixa, **Mudo** e **Solo**, atalhos (**Tudo**, **Sem voz**, **A cappella**), velocidade sem mudar o tom (bom para estudar trechos difíceis) e **repetir trecho** (A→B).
- Para tocar violão junto: abaixe a faixa **Violão / Guitarra** e deixe o resto.

## Limites conhecidos

- O modelo trata violão e guitarra elétrica como a mesma faixa. Em músicas só com violão ele funciona bem; com violão e guitarra juntos, os dois ficam na mesma faixa. Piano/teclado é a faixa menos precisa.
- Sempre sobra um pouco de "vazamento" de um instrumento nos outros, é normal desse tipo de separação.
- O app não toca com a tela bloqueada nem mostra notificação de mídia (ainda).
- Baixar áudio do YouTube vai contra os Termos de Serviço deles; use para estudo pessoal e mantenha o servidor privado.
