#pragma once

#include <oboe/Oboe.h>
#include <atomic>
#include <cstdint>
#include <memory>

// Motor de áudio: sequenciador de 16 passos + 4 instrumentos sintetizados.
class AudioEngine : public oboe::AudioStreamDataCallback {
public:
    static constexpr int kTracks = 4;   // 0=bumbo 1=caixa 2=chimbal 3=palma
    static constexpr int kSteps = 16;

    bool start();
    void stop();

    void setPlaying(bool playing);
    void setBpm(float bpm);
    void setStep(int track, int step, bool on);
    int currentStep() const { return currentStep_.load(); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream *stream,
                                          void *audioData,
                                          int32_t numFrames) override;

private:
    struct Voice {
        bool active = false;
        float t = 0.0f;       // tempo desde o disparo (s)
        float phase = 0.0f;   // fase do oscilador
        float prevNoise = 0.0f;
    };

    float nextNoise();
    float renderVoice(int track, Voice &v, float dt);
    void trigger(int track);

    std::shared_ptr<oboe::AudioStream> stream_;
    int32_t sampleRate_ = 48000;

    std::atomic<bool> playing_{false};
    std::atomic<bool> resetRequested_{true};
    std::atomic<float> bpm_{120.0f};
    std::atomic<uint8_t> pattern_[kTracks][kSteps] = {};
    std::atomic<int> currentStep_{-1};

    // Estado usado só na thread de áudio
    Voice voices_[kTracks];
    double samplesToNextStep_ = 0.0;
    int step_ = -1;
    uint32_t rng_ = 22222;
};
