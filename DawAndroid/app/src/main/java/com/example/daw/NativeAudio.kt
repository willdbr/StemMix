package com.example.daw

/** Ponte Kotlin -> motor de áudio em C++ (Oboe). */
object NativeAudio {
    init {
        System.loadLibrary("dawengine")
    }

    external fun start(): Boolean
    external fun stop()
    external fun setPlaying(playing: Boolean)
    external fun setBpm(bpm: Float)
    external fun setStep(track: Int, step: Int, on: Boolean)
    external fun currentStep(): Int
}
