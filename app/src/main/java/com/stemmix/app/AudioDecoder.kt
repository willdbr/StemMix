package com.stemmix.app

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder

object AudioDecoder {
    data class Result(val sampleRate: Int, val channels: Int)
    fun decode(input: File, output: File): Result {
        val ex = MediaExtractor()
        ex.setDataSource(input.absolutePath)
        var track = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break }
        }
        check(track >= 0 && fmt != null) { "Arquivo sem faixa de áudio compatível." }
        ex.selectTrack(track)
        val codec = MediaCodec.createDecoderByType(fmt!!.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0); codec.start()
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        val info = MediaCodec.BufferInfo()
        var inputDone = false; var outputDone = false
        output.outputStream().buffered().use { out ->
            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val ix = codec.dequeueInputBuffer(10000)
                        if (ix >= 0) {
                            val b = codec.getInputBuffer(ix)!!
                            val size = ex.readSampleData(b, 0)
                            if (size < 0) { codec.queueInputBuffer(ix,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(ix,0,size,ex.sampleTime,0); ex.advance() }
                        }
                    }
                    val ix = codec.dequeueOutputBuffer(info,10000)
                    if (ix == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = codec.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else if (ix >= 0) {
                        val b = codec.getOutputBuffer(ix)!!
                        if (info.size > 0) {
                            b.position(info.offset); b.limit(info.offset + info.size)
                            val pcm = b.slice().order(ByteOrder.LITTLE_ENDIAN)
                            val floats = when (encoding) {
                                AudioFormat.ENCODING_PCM_FLOAT -> FloatArray(pcm.remaining()/4) { pcm.getFloat() }
                                AudioFormat.ENCODING_PCM_8BIT -> FloatArray(pcm.remaining()) { ((pcm.get().toInt() and 255)-128)/128f }
                                else -> FloatArray(pcm.remaining()/2) { pcm.getShort()/32768f }
                            }
                            val bytes = java.nio.ByteBuffer.allocate(floats.size*4).order(ByteOrder.LITTLE_ENDIAN)
                            floats.forEach { bytes.putFloat(it) }; out.write(bytes.array())
                        }
                        outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        codec.releaseOutputBuffer(ix,false)
                    }
                }
            } finally { codec.stop(); codec.release(); ex.release() }
        }
        check(output.length() > 0) { "Falha ao decodificar áudio." }
        return Result(rate,channels)
    }
}