package com.stemmix.app

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max

data class Stem(val name: String, val file: File, val volume: Float = 1f, val muted: Boolean = false, val peak: Float = 0f, val pan: Float = 0f, val bass: Float = 0f, val mid: Float = 0f, val treble: Float = 0f, val reverb: Float = 0f, val compression: Float = 0f)
data class ScreenState(
    val fileName: String = "",
    val selectedUri: Uri? = null,
    val loading: Boolean = false,
    val progress: Float = 0f,
    val progressIndeterminate: Boolean = false,
    val message: String = "Importe uma música.",
    val engineInfo: String = "",
    val stems: List<Stem> = emptyList(),
    val masterVolume: Float = 1f,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val audioInfo: String = "",
    val playing: Boolean = false,
    val projectSaved: Boolean = false
)

class StemMixViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(ScreenState())
    val state = _state.asStateFlow()
    private val mixer = MixerEngine { position, ended -> _state.value = _state.value.copy(positionMs = position, playing = !ended) }
    private val client = OkHttpClient()
    @Volatile private var cancelRequested = false
    private val projectFile get() = File(getApplication<Application>().filesDir, "projects/ultimo-projeto.json")
    private val modelUrl = "https://huggingface.co/adefossez/HTDemucs-6s/resolve/3c5ee475be622df764938de97e4281a7b07ffa58/5c90dfd2.safetensors"
    private val expectedHash = "d2a1745f0744721f6b8ca5bf469b67c651ea5ed1b52998cab033b2158609d411"

    init { restoreLastProject() }

    fun selectAudio(uri: Uri) {
        val app = getApplication<Application>()
        val name = app.contentResolver.query(uri, null, null, null, null)?.use {
            val i = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (it.moveToFirst() && i >= 0) it.getString(i) else "audio"
        } ?: "audio"
        val info = runCatching {
            val meta = MediaMetadataRetriever()
            meta.setDataSource(app, uri)
            val duration = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            meta.release()
            val size = app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            "Duração: ${formatTime(duration)} • Tamanho: ${if (size > 0) formatBytes(size) else "não informado"}"
        }.getOrDefault("Arquivo de áudio selecionado")
        _state.value = _state.value.copy(selectedUri = uri, fileName = name, audioInfo = info, message = "Arquivo selecionado.", stems = emptyList())
    }

    private fun formatTime(ms: Long): String = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)
    private fun formatBytes(bytes: Long): String = if (bytes >= 1_048_576) "%.1f MB".format(bytes / 1_048_576f) else "%.0f KB".format(bytes / 1024f)

    private fun setProgress(value: Float, message: String, indeterminate: Boolean = false) {
        _state.value = _state.value.copy(progress = value.coerceIn(0f, 1f), progressIndeterminate = indeterminate, message = message)
    }

    private fun hash(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val b = ByteArray(65536)
            while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun modelFile(): File {
        val dir = File(getApplication<Application>().filesDir, "models").apply { mkdirs() }
        val file = File(dir, "htdemucs_6s.safetensors")
        val temporary = File(dir, "htdemucs_6s.safetensors.download")

        // O arquivo definitivo só é alterado depois que o download temporário
        // termina e passa pela validação SHA-256. Um download interrompido
        // nunca deixa o modelo válido pela metade.
        if (file.isFile && file.length() > 0L && hash(file) == expectedHash) {
            temporary.delete()
            setProgress(0.26f, "Modelo de IA já está salvo neste aparelho. Carregando...")
            return file
        }

        temporary.delete()
        setProgress(0f, "Baixando modelo de IA pela primeira vez (aprox. 55 MB)...")
        try {
            client.newCall(Request.Builder().url(modelUrl).build()).execute().use { response ->
                check(response.isSuccessful) { "Download do modelo falhou: HTTP " + response.code }
                val body = response.body ?: error("Resposta vazia ao baixar o modelo.")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    java.io.FileOutputStream(temporary).use { raw ->
                        raw.buffered().use { output ->
                            val buffer = ByteArray(65536); var downloaded = 0L
                            while (true) {
                                check(!cancelRequested) { "Processamento cancelado." }
                                val count = input.read(buffer); if (count < 0) break
                                output.write(buffer, 0, count); downloaded += count
                                if (total > 0L) {
                                    val fraction = (downloaded.toFloat() / total).coerceIn(0f, 1f)
                                    setProgress(0.03f + fraction * 0.22f, "Baixando modelo de IA: ${(fraction * 100).toInt()}%")
                                }
                            }
                            output.flush()
                        }
                        raw.fd.sync()
                    }
                }
            }
            setProgress(0.26f, "Verificando integridade do modelo...")
            check(temporary.isFile && temporary.length() > 0L && hash(temporary) == expectedHash) {
                "Falha na verificação do modelo baixado. A cópia anterior foi preservada."
            }
            if (file.exists()) check(file.delete()) { "Não foi possível substituir o modelo antigo." }
            check(temporary.renameTo(file)) { "Não foi possível salvar o modelo no armazenamento permanente." }
            return file
        } finally {
            temporary.delete()
        }
    }

    fun separate() = viewModelScope.launch {
        val uri = _state.value.selectedUri ?: return@launch
        cancelRequested = false
        _state.value = _state.value.copy(loading = true, progress = 0f, progressIndeterminate = true, message = "Copiando música para o processamento local...")
        try {
            val app = getApplication<Application>()
            val work = File(app.filesDir, "work").apply { deleteRecursively(); mkdirs() }
            val source = File(work, "input.audio")
            withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    source.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        while (true) { check(!cancelRequested) { "Processamento cancelado." }; val n=input.read(buffer); if(n<0) break; output.write(buffer,0,n) }
                    }
                } ?: error("Não foi possível abrir o áudio.")
            }
            val model = withContext(Dispatchers.IO) { modelFile() }
            check(!cancelRequested) { "Processamento cancelado." }
            setProgress(0.27f, "Carregando modelo de IA na memória do celular...", true)
            withContext(Dispatchers.Default) { NativeEngine.loadModel(model.absolutePath) }
            check(!cancelRequested) { "Processamento cancelado." }

            val raw = File(work, "audio.f32")
            setProgress(0.30f, "Decodificando áudio...", true)
            val decoded = withContext(Dispatchers.IO) { AudioDecoder.decode(source, raw) }
            val prepared = File(work, "prepared.f32")
            setProgress(0.34f, "Preparando áudio para separação...")
            withContext(Dispatchers.Default) {
                NativeEngine.prepareInput(raw.absolutePath, decoded.sampleRate, decoded.channels, prepared.absolutePath) { fraction, stage ->
                    val p = 0.34f + fraction.coerceIn(0f, 1f) * 0.08f
                    setProgress(p, if (stage.isBlank()) "Preparando áudio..." else "Preparando áudio: $stage")
                    !cancelRequested
                }
            }
            check(!cancelRequested) { "Processamento cancelado." }
            val out = File(app.filesDir, "stems").apply { deleteRecursively(); mkdirs() }
            setProgress(0.42f, "Separando voz e instrumentos no celular...")
            val memoryClass = (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).memoryClass
            val threads = if (memoryClass >= 8192) 2 else 1
            withContext(Dispatchers.Default) {
                NativeEngine.separate(prepared.absolutePath, out.absolutePath, threads = threads, gpu = true) { fraction, stage ->
                    val p = 0.42f + fraction.coerceIn(0f, 1f) * 0.57f
                    setProgress(p, if (stage.isBlank()) "Separando faixas..." else "Separando faixas: $stage")
                    !cancelRequested
                }
            }
            check(!cancelRequested) { "Processamento cancelado." }

            val labels = listOf("vocals" to "Voz", "drums" to "Bateria", "bass" to "Baixo", "guitar" to "Guitarra", "piano" to "Piano/Teclado", "other" to "Outros")
            val stems = labels.mapNotNull { pair -> File(out, pair.first + ".wav").takeIf { it.exists() }?.let { Stem(pair.second, it, peak = readPeak(it)) } }
            check(stems.size == 6) { "O processamento não gerou as seis faixas." }
            loadMixer(stems)
            val duration = mixer.durationMs()
            _state.value = _state.value.copy(loading = false, progress = 1f, progressIndeterminate = false, stems = stems, durationMs = duration, positionMs = 0L, playing = false, message = "Separação concluída. As seis faixas estão prontas.", engineInfo = NativeEngine.computeInfo())
            applyVolumes()
            saveProject()
        } catch (e: Exception) {
            val cancelled = cancelRequested || e.message?.contains("cancel", true) == true
            _state.value = _state.value.copy(loading = false, progressIndeterminate = false, playing = false, message = if (cancelled) "Processamento cancelado." else "Erro: " + (e.message ?: "falha no processamento local"))
        }
    }

    private fun readPeak(file: File): Float = runCatching {
        file.inputStream().buffered().use { input ->
            val header = ByteArray(44); if (input.read(header) != 44) return@use 0f
            val b = ByteArray(65536); var peak = 0
            while (true) { val n=input.read(b); if(n<2) break; var i=0; while(i+1<n){ val v=((b[i+1].toInt() shl 8) or (b[i].toInt() and 255)).toShort().toInt(); peak=max(peak, abs(v)); i+=2 } }
            (peak / 32768f).coerceIn(0f,1f)
        }
    }.getOrDefault(0f)

    private fun loadMixer(stems: List<Stem>) { mixer.load(stems.map { it.name to it.file }) }
    fun play() { if (_state.value.stems.isEmpty()) return; mixer.play(); _state.value = _state.value.copy(playing = true) }
    fun pause() { mixer.pause(); _state.value = _state.value.copy(playing = false, positionMs = mixer.positionMs()) }
    fun stop() { mixer.stop(); _state.value = _state.value.copy(playing = false, positionMs = 0L) }
    fun seekTo(position: Long) { mixer.seek(position); _state.value = _state.value.copy(positionMs = mixer.positionMs()) }

    fun setMasterVolume(value: Float) {
        val v = value.coerceIn(0f,1f)
        _state.value = _state.value.copy(masterVolume = v)
        applyVolumes(); saveProject()
    }
    private fun applyVolumes() {
        val s = _state.value
        mixer.setMaster(s.masterVolume)
        s.stems.forEach { stem -> mixer.setControls(stem.name, MixerEngine.Controls(gain=stem.volume, pan=stem.pan, bass=stem.bass, mid=stem.mid, treble=stem.treble, reverb=stem.reverb, compression=stem.compression, muted=stem.muted)) }
    }
    fun setVolume(name: String, value: Float) {
        _state.value = _state.value.copy(stems = _state.value.stems.map { if (it.name == name) it.copy(volume = value, muted = false) else it })
        applyVolumes(); saveProject()
    }
    fun toggleMute(name: String) {
        _state.value = _state.value.copy(stems = _state.value.stems.map { if (it.name == name) it.copy(muted = !it.muted) else it })
        applyVolumes(); saveProject()
    }
    fun solo(name: String) {
        _state.value = _state.value.copy(stems = _state.value.stems.map { it.copy(muted = it.name != name) })
        applyVolumes(); saveProject()
    }
    fun restoreAll() {
        _state.value = _state.value.copy(stems = _state.value.stems.map { it.copy(muted = false) })
        applyVolumes(); saveProject()
    }

    fun applyPreset(preset: String) {
        val values = when(preset) {
            "Voz em destaque" -> mapOf("Voz" to 1f, "Bateria" to .55f, "Baixo" to .65f, "Guitarra" to .55f, "Piano/Teclado" to .55f, "Outros" to .5f)
            "Instrumental" -> mapOf("Voz" to 0f, "Bateria" to .9f, "Baixo" to .9f, "Guitarra" to .9f, "Piano/Teclado" to .9f, "Outros" to .9f)
            "Karaokê" -> mapOf("Voz" to 0f, "Bateria" to .85f, "Baixo" to .85f, "Guitarra" to .85f, "Piano/Teclado" to .85f, "Outros" to .85f)
            "Bateria isolada" -> mapOf("Voz" to 0f, "Bateria" to 1f, "Baixo" to 0f, "Guitarra" to 0f, "Piano/Teclado" to 0f, "Outros" to 0f)
            else -> emptyMap()
        }
        _state.value = _state.value.copy(stems = _state.value.stems.map { stem -> val level = values[stem.name]; stem.copy(volume = if (level == null || level == 0f) stem.volume else level, muted = level == 0f) })
        applyVolumes(); saveProject()
    }

    fun updateStem(name: String, transform: (Stem) -> Stem) { _state.value = _state.value.copy(stems = _state.value.stems.map { if (it.name == name) transform(it) else it }); applyVolumes(); saveProject() }

    fun cancelProcessing() {
        if (!_state.value.loading) return
        cancelRequested = true
        NativeEngine.cancel()
    }

    fun saveProject() {
        val s = _state.value
        if (s.stems.isEmpty()) return
        runCatching {
            projectFile.parentFile?.mkdirs()
            val json = JSONObject().put("fileName", s.fileName).put("masterVolume", s.masterVolume)
            val arr = JSONArray()
            s.stems.forEach { arr.put(JSONObject().put("name",it.name).put("path",it.file.absolutePath).put("volume",it.volume.toDouble()).put("muted",it.muted).put("peak",it.peak.toDouble()).put("pan",it.pan.toDouble()).put("bass",it.bass.toDouble()).put("mid",it.mid.toDouble()).put("treble",it.treble.toDouble()).put("reverb",it.reverb.toDouble()).put("compression",it.compression.toDouble())) }
            json.put("stems",arr)
            projectFile.writeText(json.toString())
            _state.value = _state.value.copy(projectSaved = true)
        }
    }

    private fun restoreLastProject() {
        runCatching {
            if (!projectFile.exists()) return
            val json = JSONObject(projectFile.readText())
            val arr = json.getJSONArray("stems")
            val stems = (0 until arr.length()).mapNotNull { i ->
                val item=arr.getJSONObject(i); val file=File(item.getString("path"))
                if (!file.exists()) null else Stem(item.getString("name"),file,item.optDouble("volume",1.0).toFloat(),item.optBoolean("muted"),item.optDouble("peak",0.0).toFloat(),item.optDouble("pan",0.0).toFloat(),item.optDouble("bass",0.0).toFloat(),item.optDouble("mid",0.0).toFloat(),item.optDouble("treble",0.0).toFloat(),item.optDouble("reverb",0.0).toFloat(),item.optDouble("compression",0.0).toFloat())
            }
            if (stems.isNotEmpty()) {
                loadMixer(stems)
                _state.value = _state.value.copy(fileName=json.optString("fileName","Projeto salvo"),stems=stems,masterVolume=json.optDouble("masterVolume",1.0).toFloat(),durationMs=mixer.durationMs(),message="Último projeto restaurado.",projectSaved=true)
                applyVolumes()
            }
        }
    }

    fun exportZip(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val app = getApplication<Application>()
        try {
            app.contentResolver.openOutputStream(uri)?.use { output ->
                ZipOutputStream(output).use { zip ->
                    _state.value.stems.forEach { stem ->
                        zip.putNextEntry(ZipEntry("${stem.name}.wav"))
                        stem.file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            } ?: error("Não foi possível criar o arquivo ZIP.")
            _state.value = _state.value.copy(message="Exportação concluída: seis faixas salvas em ZIP.")
        } catch(e: Exception) {
            _state.value = _state.value.copy(message="Falha ao exportar: ${e.message}")
        }
    }

    fun exportStem(name: String, uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val app=getApplication<Application>(); val stem=_state.value.stems.firstOrNull{it.name==name}?:return@launch
        runCatching { app.contentResolver.openOutputStream(uri)?.use { out -> stem.file.inputStream().use { it.copyTo(out) } } ?: error("Não foi possível salvar a faixa.") }
            .onSuccess { _state.value=_state.value.copy(message="$name exportada.") }
            .onFailure { _state.value=_state.value.copy(message="Falha ao exportar $name: ${it.message}") }
    }

    fun exportMix(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val app=getApplication<Application>(); val temp=File(app.cacheDir,"StemMix-mix-final.wav")
        try {
            mixer.exportWav(temp) { p -> _state.value = _state.value.copy(message="Renderizando mixagem: ${(p*100).toInt()}%") }
            app.contentResolver.openOutputStream(uri)?.use { out -> temp.inputStream().use { it.copyTo(out) } } ?: error("Não foi possível salvar.")
            _state.value = _state.value.copy(message="Mixagem final exportada em WAV.")
        } catch(e:Exception) { _state.value = _state.value.copy(message="Falha ao exportar mixagem: ${e.message}") } finally { temp.delete() }
    }
    override fun onCleared() { mixer.release() }
}
