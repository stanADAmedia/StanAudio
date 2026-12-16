#include "AudioOutput.h"

#include <android/log.h>

#define LOG_TAG "StanAudioEngine"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace stanaudio {

namespace {
constexpr float kToneHz = 440.0f;
constexpr float kToneDb = -12.0f;
}  // namespace

bool AudioOutput::startTestTone() {
    std::lock_guard<std::mutex> guard(lock_);
    if (stream_) return true;
    return openAndStart();
}

bool AudioOutput::openAndStart() {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Shared)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(oboe::ChannelCount::Stereo)
        ->setSampleRate(44100)
        ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
        ->setUsage(oboe::Usage::Media)
        ->setContentType(oboe::ContentType::Music)
        ->setDataCallback(this)
        ->setErrorCallback(this);

    const oboe::Result opened = builder.openStream(stream_);
    if (opened != oboe::Result::OK) {
        LOGE("openStream failed: %s", oboe::convertToText(opened));
        stream_.reset();
        return false;
    }
    oscillator_ = std::make_unique<SineOscillator>(kToneHz, static_cast<float>(stream_->getSampleRate()));
    const oboe::Result started = stream_->requestStart();
    if (started != oboe::Result::OK) {
        LOGE("requestStart failed: %s", oboe::convertToText(started));
        stream_->close();
        stream_.reset();
        return false;
    }
    running_ = true;
    return true;
}

void AudioOutput::stop() {
    std::lock_guard<std::mutex> guard(lock_);
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
    running_ = false;
}

oboe::DataCallbackResult AudioOutput::onAudioReady(oboe::AudioStream* stream, void* audioData,
                                                   int32_t numFrames) {
    auto* out = static_cast<float*>(audioData);
    const int channels = stream->getChannelCount();
    const float gain = dbToGain(kToneDb);
    for (int32_t i = 0; i < numFrames; ++i) {
        const float sample = oscillator_->next() * gain;
        for (int c = 0; c < channels; ++c) *out++ = sample;
    }
    return oboe::DataCallbackResult::Continue;
}

void AudioOutput::onErrorAfterClose(oboe::AudioStream* /*stream*/, oboe::Result error) {
    // Device changed (e.g. headphones unplugged): reopen on the new device.
    LOGE("stream closed: %s; restarting", oboe::convertToText(error));
    std::lock_guard<std::mutex> guard(lock_);
    stream_.reset();
    if (running_) openAndStart();
}

}  // namespace stanaudio
