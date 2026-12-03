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
data class ScreenState(val fileName: String = "", val selectedUri: Uri? = null, val loading: Boolean = false, val progress: Float = 0f, val message: String = "Importe uma música.", val engineInfo: String = "", val stems: List<Stem> = emptyList())

class StemMixViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(ScreenState())
    val state = _state.asStateFlow()
    private val players = mutableMapOf<String, ExoPlayer>()
    private val client = OkHttpClient()
    private val modelUrl = "https://huggingface.co/adefossez/HTDemucs-6s/resolve/3c5ee475be622df764938de97e4281a7b07ffa58/5c90dfd2.safetensors"
    private val expectedHash = "d2a1745f0744721f6b8ca5bf469b67c651ea5ed1b52998cab033b2158609d411"

    fun selectAudio(uri: Uri) {
        val name = getApplication<Application>().contentResolver.query(uri,null,null,null,null)?.use {
            val i = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (it.moveToFirst() && i >= 0) it.getString(i) else "audio"
        } ?: "audio"
        _state.value = _state.value.copy(selectedUri=uri,fileName=name,message="Arquivo selecionado.")
    }

    private fun hash(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val b=ByteArray(65536)
            while (true) { val n=input.read(b); if(n<0) break; md.update(b,0,n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun modelFile(): File {
        val dir=File(getApplication<Application>().filesDir,"models").apply { mkdirs() }
        val file=File(dir,"htdemucs_6s.safetensors")
        if(file.exists() && hash(file)==expectedHash) return file
        file.delete()
        _state.value=_state.value.copy(message="Baixando modelo Demucs (55 MB), apenas na primeira utilização.")
        client.newCall(Request.Builder().url(modelUrl).build()).execute().use { response ->
            check(response.isSuccessful) { "Download do modelo falhou: HTTP " + response.code }
            val body=response.body ?: error("Resposta vazia ao baixar o modelo.")
            body.byteStream().use { input -> file.outputStream().use { output -> input.copyTo(output) } }
        }
        if(hash(file)!=expectedHash) { file.delete(); error("Falha na verificação do modelo baixado.") }
        return file
    }

    fun separate() = viewModelScope.launch {
        val uri=_state.value.selectedUri ?: return@launch
        _state.value=_state.value.copy(loading=true,progress=0f,message="Preparando processamento local...")
        try {
            val app=getApplication<Application>()
            val work=File(app.filesDir,"work").apply { deleteRecursively(); mkdirs() }
            val source=File(work,"input.audio")
            withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { input -> source.outputStream().use { input.copyTo(it) } } ?: error("Não foi possível abrir o áudio.")
            }
            val model=withContext(Dispatchers.IO) { modelFile() }
            _state.value=_state.value.copy(message="Carregando modelo de IA no celular...")
            withContext(Dispatchers.Default) { NativeEngine.loadModel(model.absolutePath) }
            val raw=File(work,"audio.f32")
            _state.value=_state.value.copy(message="Decodificando áudio...")
            val decoded=withContext(Dispatchers.IO) { AudioDecoder.decode(source,raw) }
            val prepared=File(work,"prepared.f32")
            _state.value=_state.value.copy(message="Preparando áudio...")
            withContext(Dispatchers.Default) { NativeEngine.prepareInput(raw.absolutePath,decoded.sampleRate,decoded.channels,prepared.absolutePath) }
            val out=File(app.filesDir,"stems").apply { deleteRecursively(); mkdirs() }
            _state.value=_state.value.copy(message="Separando seis faixas no aparelho. Isso pode levar alguns minutos.")
            val memoryClass=(app.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).memoryClass
            val threads=if(memoryClass>=8192) 2 else 1
            withContext(Dispatchers.Default) { NativeEngine.separate(prepared.absolutePath,out.absolutePath,threads=threads,gpu=true) }
            val labels=listOf("vocals" to "Voz","drums" to "Bateria","bass" to "Baixo","guitar" to "Guitarra","piano" to "Piano/Teclado","other" to "Outros")
            val stems=labels.mapNotNull { pair -> File(out,pair.first+".wav").takeIf { it.exists() }?.let { Stem(pair.second,it) } }
            check(stems.size==6) { "O processamento não gerou as seis faixas." }
            players.values.forEach { it.release() }; players.clear()
            stems.forEach { stem -> players[stem.name]=ExoPlayer.Builder(app).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(stem.file))); prepare() } }
            _state.value=_state.value.copy(loading=false,progress=1f,stems=stems,message="Separação concluída. As faixas estão salvas no aparelho.",engineInfo=NativeEngine.computeInfo())
        } catch(e: Exception) {
            _state.value=_state.value.copy(loading=false,message="Erro: "+(e.message ?: "falha no processamento local"))
        }
    }

    fun play() { players.values.forEach { it.seekTo(0); it.play() } }
    fun pause() { players.values.forEach { it.pause() } }
    fun stop() { players.values.forEach { it.pause(); it.seekTo(0) } }
    fun setVolume(name:String,value:Float) {
        players[name]?.volume=value
        _state.value=_state.value.copy(stems=_state.value.stems.map { if(it.name==name) it.copy(volume=value,muted=false) else it })
    }
    fun toggleMute(name:String) {
        val stem=_state.value.stems.firstOrNull { it.name==name } ?: return
        val muted=!stem.muted
        players[name]?.volume=if(muted) 0f else stem.volume
        _state.value=_state.value.copy(stems=_state.value.stems.map { if(it.name==name) it.copy(muted=muted) else it })
    }
    fun solo(name:String) {
        val updated=_state.value.stems.map { it.copy(muted=it.name!=name) }
        updated.forEach { players[it.name]?.volume=if(it.name==name) it.volume else 0f }
        _state.value=_state.value.copy(stems=updated)
    }
    override fun onCleared() { players.values.forEach { it.release() }; players.clear() }
}