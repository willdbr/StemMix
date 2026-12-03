package com.stemmix.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Single-clock PCM mixer. Supports PCM16 WAV stems with matching sample rate/channel layout.
 * Playback and offline WAV rendering share the same DSP path.
 */
class MixerEngine(private val onPosition: (Long, Boolean) -> Unit) {
    data class Controls(
        val gain: Float = 1f, val pan: Float = 0f,
        val bass: Float = 0f, val mid: Float = 0f, val treble: Float = 0f,
        val reverb: Float = 0f, val compression: Float = 0f, val muted: Boolean = false
    )
    private data class Wav(val file: File, val rate: Int, val channels: Int, val dataOffset: Long, val frames: Long)
    private val lock = Any()
    private var stems: List<Wav> = emptyList()
    private val controls = mutableMapOf<String, Controls>()
    @Volatile private var master = 1f
    @Volatile private var running = false
    @Volatile private var paused = true
    @Volatile private var framePosition = 0L
    @Volatile private var generation = 0
    @Volatile private var audioTrack: AudioTrack? = null
    private var worker: Thread? = null
    private var sampleRate = 44100
    private var channels = 2
    private var frames = 0L
    private val filterState = mutableMapOf<String, FloatArray>()
    private val reverbState = mutableMapOf<String, FloatArray>()

    fun load(files: List<Pair<String, File>>) {
        stop()
        val parsed = files.map { Wav(it.second, 44100, 2, 44, 0) to it.first }.map { (w, name) ->
            RandomAccessFile(w.file, "r").use { raf ->
                require(String(ByteArray(4).also { raf.readFully(it) }) == "RIFF") { "WAV inválido: ${w.file.name}" }
                raf.seek(22); val ch=readU16(raf); val rate=readU32(raf).toInt()
                raf.seek(34); val bits=readU16(raf)
                require(bits == 16 && (ch == 1 || ch == 2)) { "Formato WAV não suportado: PCM 16-bit necessário." }
                raf.seek(12)
                var offset=0L; var dataSize=0L
                while (raf.filePointer + 8 <= raf.length()) {
                    val id=String(ByteArray(4).also(raf::readFully)); val size=readU32(raf)
                    if (id == "data") { offset=raf.filePointer; dataSize=size; break }
                    raf.seek(raf.filePointer + size + (size and 1L))
                }
                require(offset > 0 && rate > 0) { "WAV sem dados PCM." }
                name to Wav(w.file,rate,ch,offset,dataSize/(ch*2L))
            }
        }
        require(parsed.isNotEmpty())
        sampleRate=parsed.first().second.rate; channels=parsed.first().second.channels
        require(parsed.all { it.second.rate == sampleRate && it.second.channels == channels }) { "As faixas possuem formatos diferentes." }
        stems=parsed.map { it.second }; frames=stems.minOf { it.frames }
        synchronized(lock) {
            controls.clear(); parsed.forEach { controls[it.first]=Controls() }
            filterState.clear(); reverbState.clear()
            parsed.forEach { filterState[it.first]=FloatArray(4); reverbState[it.first]=FloatArray(4096) }
        }
        framePosition=0
    }
    private fun readU16(r: RandomAccessFile)=r.readUnsignedByte() or (r.readUnsignedByte() shl 8)
    private fun readU32(r: RandomAccessFile):Long { val a=r.readUnsignedByte().toLong(); val b=r.readUnsignedByte().toLong(); val c=r.readUnsignedByte().toLong(); val d=r.readUnsignedByte().toLong(); return a or (b shl 8) or (c shl 16) or (d shl 24) }

    fun durationMs()=if(sampleRate>0) frames*1000L/sampleRate else 0L
    fun positionMs()=framePosition*1000L/sampleRate
    fun setMaster(value:Float) { master=value.coerceIn(0f,1.5f) }
    fun setControls(name:String, value:Controls) { synchronized(lock) { controls[name]=value } }
    fun getControls(name:String)=synchronized(lock) { controls[name] ?: Controls() }

    fun play() {
        if (stems.isEmpty()) return
        if (worker?.isAlive == true) { paused=false; audioTrack?.play(); return }
        val token=++generation; running=true; paused=false
        val minBytes=AudioTrack.getMinBufferSize(sampleRate, if(channels==1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(if(channels==1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(max(minBytes*4, sampleRate*channels*2/2)).setTransferMode(AudioTrack.MODE_STREAM).build()
        audioTrack=track
        worker=thread(name="StemMix-PCM") {
            val readers=stems.map { RandomAccessFile(it.file,"r") }
            try {
                readers.forEachIndexed { i,r -> r.seek(stems[i].dataOffset+framePosition*channels*2L) }
                track.play()
                val block=1024
                while(running && token==generation && framePosition<frames) {
                    if(paused) { Thread.sleep(20); continue }
                    val count=min(block.toLong(),frames-framePosition).toInt()
                    val buffers=readers.mapIndexed { i,r -> ByteArray(count*stems[i].channels*2).also(r::readFully) }
                    val mixed=render(buffers,count)
                    track.write(mixed,0,mixed.size,AudioTrack.WRITE_BLOCKING)
                    framePosition+=count
                    onPosition(positionMs(),framePosition>=frames)
                }
                if(token==generation) { running=false; paused=true; onPosition(positionMs(),true) }
            } catch (_: Exception) {
                if(token==generation) { running=false; paused=true; onPosition(positionMs(),true) }
            } finally { readers.forEach { runCatching { it.close() } }; track.pause(); track.flush(); track.release(); if(audioTrack===track) audioTrack=null }
        }
    }
    fun pause() { paused=true; audioTrack?.pause() }
    fun seek(ms:Long) {
        val wasPlaying=running && !paused
        generation++; running=false; paused=true
        runCatching { audioTrack?.pause(); audioTrack?.flush(); audioTrack?.release() }; audioTrack=null
        worker?.join(250)
        framePosition=(ms.coerceAtLeast(0)*sampleRate/1000).coerceIn(0,frames)
        if(wasPlaying) play()
        else { running=false; paused=true }
    }
    fun stop() { generation++; running=false; paused=true; runCatching { audioTrack?.pause(); audioTrack?.flush(); audioTrack?.release() }; audioTrack=null; worker?.join(250); framePosition=0 }
    fun release()=stop()

    private fun render(buffers:List<ByteArray>, count:Int):ShortArray {
        val snapshot=synchronized(lock) { controls.toMap() }
        val out=ShortArray(count*channels)
        for(f in 0 until count) for(c in 0 until channels) {
            var sum=0f
            buffers.forEachIndexed { i, bytes ->
                val name=stems[i].file.nameWithoutExtension
                val control=snapshot[name] ?: snapshot.entries.elementAtOrNull(i)?.value ?: Controls()
                if(control.muted) return@forEachIndexed
                val idx=(f*stems[i].channels+min(c,stems[i].channels-1))*2
                var x=((bytes[idx+1].toInt() shl 8) or (bytes[idx].toInt() and 255)).toShort()/32768f
                val fs=filterState.getOrPut(name){FloatArray(4)}
                val lowA=0.035f; fs[0]+=lowA*(x-fs[0]); val low=fs[0]
                fs[1]+=0.25f*(x-fs[1]); val mid=fs[1]-low
                val high=x-fs[1]
                x=low*10f.pow(control.bass.coerceIn(-12f,12f)/20f)+mid*10f.pow(control.mid.coerceIn(-12f,12f)/20f)+high*10f.pow(control.treble.coerceIn(-12f,12f)/20f)
                val pan=control.pan.coerceIn(-1f,1f)
                val panGain=if(channels==1) 1f else if(c==0) (1f-pan).coerceAtLeast(0f) else (1f+pan).coerceAtLeast(0f)
                val absX=abs(x); val threshold=0.72f; val comp=control.compression.coerceIn(0f,1f)
                if(absX>threshold && comp>0f) x*=((threshold+(absX-threshold)/(1f+comp*4f))/absX)
                val rv=reverbState.getOrPut(name){FloatArray(4096)}
                val delayIndex=(f*channels+c)%rv.size
                val delayed=rv[delayIndex]; rv[delayIndex]=x+delayed*0.35f
                sum += (x+delayed*control.reverb.coerceIn(0f,0.5f))*control.gain.coerceIn(0f,1.5f)*panGain
            }
            val y=(sum*master).coerceIn(-0.999f,0.999f)
            out[f*channels+c]=(y*32767f).toInt().toShort()
        }
        return out
    }

    fun exportWav(file:File, onProgress:(Float)->Unit) {
        require(stems.isNotEmpty())
        val readers=stems.map { RandomAccessFile(it.file,"r") }
        try {
            readers.forEachIndexed { i,r -> r.seek(stems[i].dataOffset) }
            file.outputStream().buffered().use { out ->
                val dataBytes=frames*channels*2L
                val h=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                h.put("RIFF".toByteArray()); h.putInt((36+dataBytes).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()); h.put("WAVEfmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(channels.toShort()); h.putInt(sampleRate); h.putInt(sampleRate*channels*2); h.putShort((channels*2).toShort()); h.putShort(16); h.put("data".toByteArray()); h.putInt(dataBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()); out.write(h.array())
                val block=4096; var done=0L
                while(done<frames) {
                    val count=min(block.toLong(),frames-done).toInt()
                    val buffers=readers.mapIndexed { i,r -> ByteArray(count*stems[i].channels*2).also(r::readFully) }
                    val mixed=render(buffers,count)
                    val bytes=ByteBuffer.allocate(mixed.size*2).order(ByteOrder.LITTLE_ENDIAN); mixed.forEach(bytes::putShort); out.write(bytes.array())
                    done+=count; onProgress(done.toFloat()/frames)
                }
            }
        } finally { readers.forEach { runCatching { it.close() } } }
    }
}
