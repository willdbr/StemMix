package com.stemmix.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.zip.ZipInputStream

data class Stem(val name: String, val file: File, val volume: Float = 1f, val muted: Boolean = false)
data class ScreenState(val serverUrl: String = BuildConfig.DEFAULT_API_URL, val fileName: String = "", val selectedUri: Uri? = null, val loading: Boolean = false, val message: String = "", val stems: List<Stem> = emptyList())

class StemMixViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(ScreenState())
    val state = _state.asStateFlow()
    private val players = mutableMapOf<String, ExoPlayer>()
    private val client = OkHttpClient()

    fun setServer(value: String) { _state.value = _state.value.copy(serverUrl = value.trim()) }
    fun selectAudio(uri: Uri) {
        val name = getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if (c.moveToFirst() && i >= 0) c.getString(i) else "audio"
        } ?: "audio"
        _state.value = _state.value.copy(selectedUri = uri, fileName = name, message = "Arquivo selecionado.")
    }

    fun separate() = viewModelScope.launch {
        val s = _state.value
        val uri = s.selectedUri ?: return@launch
        _state.value = s.copy(loading = true, message = "Enviando áudio para separação...")
        try {
            val resolver = getApplication<Application>().contentResolver
            val temp = File(getApplication<Application>().cacheDir, "input-audio")
            resolver.openInputStream(uri)?.use { input -> temp.outputStream().use(input::copyTo) } ?: error("Não foi possível ler o arquivo.")
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", s.fileName, temp.asRequestBody("application/octet-stream".toMediaType())).build()
            val request = Request.Builder().url(s.serverUrl.trimEnd('/') + "/separate").post(body).build()
            val bytes = withContext(Dispatchers.IO) { client.newCall(request).execute().use { response -> if (!response.isSuccessful) error("Servidor respondeu ${response.code}: ${response.body?.string()}"); response.body?.bytes() ?: error("Resposta vazia") } }
            val folder = File(getApplication<Application>().filesDir, "stems").apply { deleteRecursively(); mkdirs() }
            ZipInputStream(bytes.inputStream()).use { zip -> while (true) { val entry = zip.nextEntry ?: break; if (!entry.isDirectory && !entry.name.contains("..")) File(folder, entry.name.substringAfterLast('/')).outputStream().use { zip.copyTo(it) }; zip.closeEntry() } }
            val names = listOf("vocals" to "Voz", "drums" to "Bateria", "bass" to "Baixo", "guitar" to "Guitarra", "piano" to "Piano/Teclado", "other" to "Outros")
            val stems = names.mapNotNull { (key, label) -> folder.listFiles()?.firstOrNull { it.name.startsWith(key) }?.let { Stem(label, it) } }
            if (stems.isEmpty()) error("O servidor não retornou faixas reconhecidas.")
            players.values.forEach(ExoPlayer::release); players.clear()
            stems.forEach { stem -> players[stem.name] = ExoPlayer.Builder(getApplication()).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(stem.file))); prepare(); volume = 1f } }
            _state.value = _state.value.copy(loading = false, stems = stems, message = "Separação concluída. Ajuste cada faixa.")
        } catch (e: Exception) { _state.value = _state.value.copy(loading = false, message = "Erro: ${e.message ?: "falha no processamento"}") }
    }

    fun play() { players.values.forEach { it.seekTo(0); it.play() } }
    fun pause() { players.values.forEach { it.pause() } }
    fun stop() { players.values.forEach { it.pause(); it.seekTo(0) } }
    fun setVolume(name: String, value: Float) {
        players[name]?.volume = value
        _state.value = _state.value.copy(stems = _state.value.stems.map { if (it.name == name) it.copy(volume = value, muted = false) else it })
    }
    fun toggleMute(name: String) {
        val stem = _state.value.stems.firstOrNull { it.name == name } ?: return
        val muted = !stem.muted
        players[name]?.volume = if (muted) 0f else stem.volume
        _state.value = _state.value.copy(stems = _state.value.stems.map { if (it.name == name) it.copy(muted = muted) else it })
    }
    fun solo(name: String) {
        val updated = _state.value.stems.map { it.copy(muted = it.name != name) }
        updated.forEach { players[it.name]?.volume = if (it.name == name) it.volume else 0f }
        _state.value = _state.value.copy(stems = updated)
    }
    override fun onCleared() { players.values.forEach(ExoPlayer::release); players.clear() }
}