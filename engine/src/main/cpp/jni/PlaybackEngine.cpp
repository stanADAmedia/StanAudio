#include "PlaybackEngine.h"

#include <android/log.h>

#include <algorithm>
#include <cmath>

#define LOG_TAG "StanAudioEngine"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace stanaudio {

void PlaybackEngine::setLayout(Layout layout, const std::vector<std::string>& assetPaths) {
    {
        std::lock_guard<std::mutex> guard(lock_);
        size_t i = 0;
        for (auto& track : layout.tracks) {
            for (auto& clip : track.clips) {
                const std::string& path = assetPaths[i++];
                std::shared_ptr<const MappedAsset> asset = assets_[path].lock();
                if (!asset) {
                    asset = MappedAsset::open(path);
                    if (!asset) LOGE("cannot map asset %s", path.c_str());
                    assets_[path] = asset;
                }
                clip.asset = asset;  // null: the clip stays silent (missing file)
            }
        }
        // Forget expired cache entries.
        for (auto it = assets_.begin(); it != assets_.end();) {
            it = it->second.expired() ? assets_.erase(it) : std::next(it);
        }
    }
    finalizeLayout(layout);
    transport_.setLayout(std::make_unique<Layout>(std::move(layout)));
}

bool PlaybackEngine::play() {
    {
        std::lock_guard<std::mutex> guard(lock_);
        wantOutput_ = true;
        if (!stream_ && !openStream()) return false;
    }
    if (transport_.position() >= transport_.lengthFrames()) transport_.seek(0);
    lastPresented_.store(transport_.position());
    transport_.play();
    return true;
}

void PlaybackEngine::pause() {
    if (!transport_.isPlaying()) return;
    transport_.pause(presentedPosition());
}

void PlaybackEngine::seek(int64_t frame) {
    lastPresented_.store(std::max<int64_t>(0, frame));
    transport_.seek(frame);
}

int64_t PlaybackEngine::presentedPosition() {
    const int64_t rendered = transport_.position();
    if (!transport_.isPlaying()) {
        lastPresented_.store(rendered);
        return rendered;
    }
    const int64_t estimate = std::max<int64_t>(0, rendered - latencyFrames());
    // Monotonic while playing, but never ahead of what has been rendered.
    const int64_t presented = std::min(rendered, std::max(estimate, lastPresented_.load()));
    lastPresented_.store(presented);
    return presented;
}

int64_t PlaybackEngine::latencyFrames() {
    std::lock_guard<std::mutex> guard(lock_);
    if (!stream_) return 0;
    auto latency = stream_->calculateLatencyMillis();
    if (!latency) return 0;
    return static_cast<int64_t>(std::lround(latency.value() * 44.1));
}

void PlaybackEngine::releaseOutput() {
    const int64_t heard = presentedPosition();
    const bool wasPlaying = transport_.isPlaying();
    std::lock_guard<std::mutex> guard(lock_);
    wantOutput_ = false;
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
    // No audio callback runs any more, so finish the transport here.
    if (wasPlaying) transport_.pause(heard);
    transport_.stopNow();
}

bool PlaybackEngine::openStream() {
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
    oboe::Result result = builder.openStream(stream_);
    if (result != oboe::Result::OK) {
        LOGE("openStream failed: %s", oboe::convertToText(result));
        stream_.reset();
        return false;
    }
    // Double buffering: a good balance of latency and robustness for an editor.
    stream_->setBufferSizeInFrames(stream_->getFramesPerBurst() * 2);
    result = stream_->requestStart();
    if (result != oboe::Result::OK) {
        LOGE("requestStart failed: %s", oboe::convertToText(result));
        stream_->close();
        stream_.reset();
        return false;
    }
    return true;
}

oboe::DataCallbackResult PlaybackEngine::onAudioReady(oboe::AudioStream* /*stream*/, void* audioData, int32_t numFrames) {
    auto* out = static_cast<float*>(audioData);
    transport_.process(out, numFrames);
    for (int32_t i = 0; i < 2 * numFrames; ++i) out[i] = std::clamp(out[i], -1.0f, 1.0f);
    return oboe::DataCallbackResult::Continue;
}

void PlaybackEngine::onErrorAfterClose(oboe::AudioStream* /*stream*/, oboe::Result error) {
    // Output device changed or was lost: reopen on the new default device and carry on.
    LOGE("stream closed: %s; reopening", oboe::convertToText(error));
    std::lock_guard<std::mutex> guard(lock_);
    stream_.reset();
    if (wantOutput_ && !openStream()) transport_.stopNow();
}

}  // namespace stanaudio
