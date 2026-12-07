#include "AudioEngine.h"

#include <android/log.h>
#include <cmath>

#define LOG_TAG "DawEngine"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static constexpr float kTwoPi = 6.28318530718f;

bool AudioEngine::start() {
    if (stream_) return true;

    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setDataCallback(this);

    oboe::Result result = builder.openStream(stream_);
    if (result != oboe::Result::OK) {
        LOGE("Falha ao abrir stream: %s", oboe::convertToText(result));
        stream_.reset();
        return false;
    }

    sampleRate_ = stream_->getSampleRate();
    // buffer de 2 rajadas = boa relação latência/estabilidade
    stream_->setBufferSizeInFrames(stream_->getFramesPerBurst() * 2);

    result = stream_->requestStart();
    if (result != oboe::Result::OK) {
        LOGE("Falha ao iniciar stream: %s", oboe::convertToText(result));
        stream_->close();
        stream_.reset();
        return false;
    }
    return true;
}

void AudioEngine::stop() {
    if (!stream_) return;
    stream_->requestStop();
    stream_->close();
    stream_.reset();
}

void AudioEngine::setPlaying(bool playing) {
    if (playing && !playing_.load()) resetRequested_.store(true);
    playing_.store(playing);
    if (!playing) currentStep_.store(-1);
}

void AudioEngine::setBpm(float bpm) {
    if (bpm < 40.0f) bpm = 40.0f;
    if (bpm > 300.0f) bpm = 300.0f;
    bpm_.store(bpm);
}

void AudioEngine::setStep(int track, int step, bool on) {
    if (track < 0 || track >= kTracks || step < 0 || step >= kSteps) return;
    pattern_[track][step].store(on ? 1 : 0);
}

float AudioEngine::nextNoise() {
    // xorshift32 -> [-1, 1]
    rng_ ^= rng_ << 13;
    rng_ ^= rng_ >> 17;
    rng_ ^= rng_ << 5;
    return (static_cast<float>(rng_ & 0xFFFF) / 32768.0f) - 1.0f;
}

void AudioEngine::trigger(int track) {
    Voice &v = voices_[track];
    v.active = true;
    v.t = 0.0f;
    v.phase = 0.0f;
    v.prevNoise = 0.0f;
}

float AudioEngine::renderVoice(int track, Voice &v, float dt) {
    float s = 0.0f;
    const float t = v.t;
    switch (track) {
        case 0: { // bumbo: seno com queda de frequência
            float freq = 45.0f + 105.0f * std::exp(-t * 30.0f);
            v.phase += kTwoPi * freq * dt;
            if (v.phase > kTwoPi) v.phase -= kTwoPi;
            s = std::sin(v.phase) * std::exp(-t * 7.0f);
            if (t > 0.5f) v.active = false;
            break;
        }
        case 1: { // caixa: ruído + tom
            v.phase += kTwoPi * 190.0f * dt;
            if (v.phase > kTwoPi) v.phase -= kTwoPi;
            s = nextNoise() * std::exp(-t * 22.0f) * 0.6f
                + std::sin(v.phase) * std::exp(-t * 30.0f) * 0.4f;
            if (t > 0.3f) v.active = false;
            break;
        }
        case 2: { // chimbal: ruído filtrado (passa-alta simples)
            float n = nextNoise();
            float hp = n - v.prevNoise;
            v.prevNoise = n;
            s = hp * std::exp(-t * 70.0f) * 0.5f;
            if (t > 0.12f) v.active = false;
            break;
        }
        case 3: { // palma: rajadas curtas de ruído
            float burst = (std::fmod(t, 0.012f) < 0.004f && t < 0.036f) ? 1.0f : 0.0f;
            s = nextNoise() * (burst * 0.8f + std::exp(-t * 18.0f) * 0.5f) * 0.6f;
            if (t > 0.25f) v.active = false;
            break;
        }
        default:
            break;
    }
    v.t += dt;
    return s;
}

oboe::DataCallbackResult AudioEngine::onAudioReady(oboe::AudioStream *stream,
                                                   void *audioData,
                                                   int32_t numFrames) {
    auto *out = static_cast<float *>(audioData);
    const int channels = stream->getChannelCount();
    const float dt = 1.0f / static_cast<float>(sampleRate_);
    const bool playing = playing_.load();

    if (resetRequested_.exchange(false)) {
        step_ = -1;
        samplesToNextStep_ = 0.0;
    }

    // semicolcheia: 1/4 de uma batida
    const double samplesPerStep =
            static_cast<double>(sampleRate_) * 60.0 / bpm_.load() / 4.0;

    for (int i = 0; i < numFrames; ++i) {
        if (playing) {
            if (samplesToNextStep_ <= 0.0) {
                step_ = (step_ + 1) % kSteps;
                currentStep_.store(step_);
                for (int tr = 0; tr < kTracks; ++tr) {
                    if (pattern_[tr][step_].load()) trigger(tr);
                }
                samplesToNextStep_ += samplesPerStep;
            }
            samplesToNextStep_ -= 1.0;
        }

        float mix = 0.0f;
        for (int tr = 0; tr < kTracks; ++tr) {
            if (voices_[tr].active) mix += renderVoice(tr, voices_[tr], dt);
        }
        mix *= 0.6f;
        if (mix > 1.0f) mix = 1.0f;
        if (mix < -1.0f) mix = -1.0f;

        for (int c = 0; c < channels; ++c) {
            out[i * channels + c] = mix;
        }
    }
    return oboe::DataCallbackResult::Continue;
}
