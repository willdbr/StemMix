package com.stemmix.app

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

data class Stem(val name: String, val file: File, val volume: Float = 1f, val muted: Boolean = false)
data class ScreenState(
    val fileName: String = "",
    val selectedUri: Uri? = null,
    val loading: Boolean = false,
    val progress: Float = 0f,
    val progressIndeterminate: Boolean = false,
    val message: String = "Importe uma música.",
    val engineInfo: String = "",
    val stems: List<Stem> = emptyList()
)

class StemMixViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(ScreenState())
    val state = _state.asStateFlow()
    private val players = mutableMapOf<String, ExoPlayer>()
    private val client = OkHttpClient()
    private val modelUrl = "https://huggingface.co/adefossez/HTDemucs-6s/resolve/3c5ee475be622df764938de97e4281a7b07ffa58/5c90dfd2.safetensors"
    private val expectedHash = "d2a1745f0744721f6b8ca5bf469b67c651ea5ed1b52998cab033b2158609d411"

    fun selectAudio(uri: Uri) {
        val name = getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use {
            val i = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (it.moveToFirst() && i >= 0) it.getString(i) else "audio"
        } ?: "audio"
        _state.value = _state.value.copy(selectedUri = uri, fileName = name, message = "Arquivo selecionado.")
    }

    private fun setProgress(value: Float, message: String, indeterminate: Boolean = false) {
        _state.value = _state.value.copy(
            progress = value.coerceIn(0f, 1f),
            progressIndeterminate = indeterminate,
            message = message
        )
    }

    private fun hash(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val b = ByteArray(65536)
            while (true) {
                val n = input.read(b)
                if (n < 0) break
                md.update(b, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun modelFile(): File {
        val dir = File(getApplication<Application>().filesDir, "models").apply { mkdirs() }
        val file = File(dir, "htdemucs_6s.safetensors")
        if (file.exists() && hash(file) == expectedHash) return file
        file.delete()
        setProgress(0f, "Baixando modelo de IA (aprox. 55 MB)...")
        client.newCall(Request.Builder().url(modelUrl).build()).execute().use { response ->
            check(response.isSuccessful) { "Download do modelo falhou: HTTP " + response.code }
            val body = response.body ?: error("Resposta vazia ao baixar o modelo.")
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        if (total > 0L) {
                            val fraction = (downloaded.toFloat() / total).coerceIn(0f, 1f)
                            setProgress(0.03f + fraction * 0.22f, "Baixando modelo de IA: ${(fraction * 100).toInt()}%")
                        }
                    }
                }
            }
        }
        setProgress(0.26f, "Verificando integridade do modelo...")
        if (hash(file) != expectedHash) {
            file.delete()
            error("Falha na verificação do modelo baixado.")
        }
        return file
    }

    fun separate() = viewModelScope.launch {
        val uri = _state.value.selectedUri ?: return@launch
        _state.value = _state.value.copy(loading = true, progress = 0f, progressIndeterminate = true, message = "Copiando música para o processamento local...")
        try {
            val app = getApplication<Application>()
            val work = File(app.filesDir, "work").apply { deleteRecursively(); mkdirs() }
            val source = File(work, "input.audio")
            withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    source.outputStream().use { input.copyTo(it) }
                } ?: error("Não foi possível abrir o áudio.")
            }

            setProgress(0.02f, "Preparando modelo...")
            val model = withContext(Dispatchers.IO) { modelFile() }
            setProgress(0.27f, "Carregando modelo de IA na memória do celular...", true)
            withContext(Dispatchers.Default) { NativeEngine.loadModel(model.absolutePath) }

            val raw = File(work, "audio.f32")
            setProgress(0.30f, "Decodificando áudio...", true)
            val decoded = withContext(Dispatchers.IO) { AudioDecoder.decode(source, raw) }

            val prepared = File(work, "prepared.f32")
            setProgress(0.34f, "Preparando áudio para separação...")
            withContext(Dispatchers.Default) {
                NativeEngine.prepareInput(raw.absolutePath, decoded.sampleRate, decoded.channels, prepared.absolutePath) { fraction, stage ->
                    val p = 0.34f + fraction.coerceIn(0f, 1f) * 0.08f
                    setProgress(p, if (stage.isBlank()) "Preparando áudio..." else "Preparando áudio: $stage")
                    true
                }
            }

            val out = File(app.filesDir, "stems").apply { deleteRecursively(); mkdirs() }
            setProgress(0.42f, "Separando voz e instrumentos no celular...")
            val memoryClass = (app.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).memoryClass
            val threads = if (memoryClass >= 8192) 2 else 1
            withContext(Dispatchers.Default) {
                NativeEngine.separate(
                    prepared.absolutePath,
                    out.absolutePath,
                    threads = threads,
                    gpu = true
                ) { fraction, stage ->
                    val p = 0.42f + fraction.coerceIn(0f, 1f) * 0.57f
                    setProgress(p, if (stage.isBlank()) "Separando faixas..." else "Separando faixas: $stage")
                    true
                }
            }

            val labels = listOf(
                "vocals" to "Voz",
                "drums" to "Bateria",
                "bass" to "Baixo",
                "guitar" to "Guitarra",
                "piano" to "Piano/Teclado",
                "other" to "Outros"
            )
            val stems = labels.mapNotNull { pair ->
                File(out, pair.first + ".wav").takeIf { it.exists() }?.let { Stem(pair.second, it) }
            }
            check(stems.size == 6) { "O processamento não gerou as seis faixas." }

            players.values.forEach { it.release() }
            players.clear()
            stems.forEach { stem ->
                players[stem.name] = ExoPlayer.Builder(app).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(stem.file)))
                    prepare()
                }
            }
            _state.value = _state.value.copy(
                loading = false,
                progress = 1f,
                progressIndeterminate = false,
                stems = stems,
                message = "Separação concluída. As seis faixas estão prontas.",
                engineInfo = NativeEngine.computeInfo()
            )
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                loading = false,
                progressIndeterminate = false,
                message = "Erro: " + (e.message ?: "falha no processamento local")
            )
        }
    }

    fun play() { players.values.forEach { it.seekTo(0); it.play() } }
    fun pause() { players.values.forEach { it.pause() } }
    fun stop() { players.values.forEach { it.pause(); it.seekTo(0) } }

    fun setVolume(name: String, value: Float) {
        players[name]?.volume = value
        _state.value = _state.value.copy(stems = _state.value.stems.map {
            if (it.name == name) it.copy(volume = value, muted = false) else it
        })
    }

    fun toggleMute(name: String) {
        val stem = _state.value.stems.firstOrNull { it.name == name } ?: return
        val muted = !stem.muted
        players[name]?.volume = if (muted) 0f else stem.volume
        _state.value = _state.value.copy(stems = _state.value.stems.map {
            if (it.name == name) it.copy(muted = muted) else it
        })
    }

    fun solo(name: String) {
        val updated = _state.value.stems.map { it.copy(muted = it.name != name) }
        updated.forEach { players[it.name]?.volume = if (it.name == name) it.volume else 0f }
        _state.value = _state.value.copy(stems = updated)
    }


    fun restoreAll() {
        val restored = _state.value.stems.map { it.copy(muted = false) }
        restored.forEach { stem -> players[stem.name]?.volume = stem.volume }
        _state.value = _state.value.copy(stems = restored)
    }

    override fun onCleared() {
        players.values.forEach { it.release() }
        players.clear()
    }
}
