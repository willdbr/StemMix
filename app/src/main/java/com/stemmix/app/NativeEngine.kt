package com.stemmix.app

/** JNI bridge to the on-device Demucs v4.1.0 htdemucs_6s engine. */
object NativeEngine {
    fun interface ProgressListener { fun onProgress(fraction: Float, stage: String): Boolean }
    init { System.loadLibrary("sdengine_jni") }
    val SOURCES = listOf("drums", "bass", "other", "vocals", "guitar", "piano")
    @JvmStatic private external fun nativeLoadModel(path: String): String
    @JvmStatic private external fun nativePrepareInput(raw: String, sampleRate: Int, channels: Int, out: String, listener: ProgressListener?): String
    @JvmStatic private external fun nativeAnalyze(path: String): DoubleArray
    @JvmStatic private external fun nativeSeparate(prepared: String, outDir: String, write: BooleanArray, threads: Int, computeThreads: Int, gpu: Boolean, listener: ProgressListener?): DoubleArray
    @JvmStatic private external fun nativeComputeInfo(computeThreads: Int, gpu: Boolean): String
    @JvmStatic private external fun nativeCancel()
    @Synchronized fun loadModel(path: String) { nativeLoadModel(path).takeIf { it.isNotEmpty() }?.let { error(it) } }
    fun prepareInput(raw: String, sampleRate: Int, channels: Int, out: String, listener: ProgressListener? = null) {
        nativePrepareInput(raw, sampleRate, channels, out, listener).takeIf { it.isNotEmpty() }?.let { error(it) }
    }
    fun separate(prepared: String, outDir: String, selected: Set<String> = SOURCES.toSet(), threads: Int = 1, computeThreads: Int = 0, gpu: Boolean = true, listener: ProgressListener? = null): DoubleArray {
        return nativeSeparate(prepared, outDir, BooleanArray(SOURCES.size) { SOURCES[it] in selected }, threads, computeThreads, gpu, listener)
    }
    fun computeInfo(gpu: Boolean = true, computeThreads: Int = 0) = nativeComputeInfo(computeThreads, gpu)
    fun cancel() = nativeCancel()
}