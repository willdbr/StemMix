import os, shutil, subprocess, tempfile, zipfile
from pathlib import Path
from fastapi import FastAPI, File, HTTPException, UploadFile
from fastapi.responses import FileResponse

app = FastAPI(title="StemMix API", version="1.0")
MODEL = os.getenv("STEMMIX_MODEL", "htdemucs_6s")
DEVICE = os.getenv("STEMMIX_DEVICE", "cuda")
MAX_MB = int(os.getenv("STEMMIX_MAX_MB", "100"))

@app.get("/health")
def health():
    return {"ok": True, "model": MODEL, "device": DEVICE}

@app.post("/separate")
async def separate(file: UploadFile = File(...)):
    if not file.filename or Path(file.filename).suffix.lower() not in {".mp3", ".wav", ".flac", ".m4a", ".ogg", ".aac"}:
        raise HTTPException(400, "Formato não suportado. Envie MP3, WAV, FLAC, M4A, OGG ou AAC.")
    work = Path(tempfile.mkdtemp(prefix="stemmix-"))
    try:
        source = work / ("input" + Path(file.filename).suffix.lower())
        size = 0
        with source.open("wb") as out:
            while chunk := await file.read(1024 * 1024):
                size += len(chunk)
                if size > MAX_MB * 1024 * 1024:
                    raise HTTPException(413, f"Arquivo excede o limite de {MAX_MB} MB.")
                out.write(chunk)
        output = work / "separated"
        command = ["python", "-m", "demucs", "-n", MODEL, "-d", DEVICE, "-o", str(output), str(source)]
        result = subprocess.run(command, capture_output=True, text=True, timeout=3600)
        if result.returncode != 0:
            raise RuntimeError(result.stderr[-3000:] or "Demucs falhou.")
        song_dir = next(output.glob(f"{MODEL}/*"), None)
        if not song_dir or not song_dir.is_dir():
            raise RuntimeError("Demucs não gerou as faixas.")
        archive = work / "stems.zip"
        with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as z:
            for stem in song_dir.glob("*.wav"):
                z.write(stem, stem.name)
        return FileResponse(archive, media_type="application/zip", filename="stemmix-stems.zip", background=None)
    except HTTPException:
        shutil.rmtree(work, ignore_errors=True)
        raise
    except Exception as exc:
        shutil.rmtree(work, ignore_errors=True)
        raise HTTPException(500, str(exc))
