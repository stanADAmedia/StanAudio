#pragma once

#include <atomic>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include <oboe/Oboe.h>

#include "stanaudio/Transport.h"

namespace stanaudio {

/**
 * Plays the project through an Oboe output stream (AAudio or OpenSL ES).
 * The stream runs at 44.1 kHz; Oboe resamples when the device runs at another rate.
 */
class PlaybackEngine : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    Transport& transport() { return transport_; }

    /// Maps the asset files (cached by path) and publishes the new layout to the audio thread.
    void setLayout(Layout layout, const std::vector<std::string>& assetPaths);

    bool play();
    void pause();
    void seek(int64_t frame);
    /// Position the listener hears now: rendered frames minus the output latency.
    int64_t presentedPosition();
    /// Closes the audio stream (app in background); play() reopens it.
    void releaseOutput();

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    bool openStream();
    int64_t latencyFrames();

    Transport transport_;
    std::mutex lock_;  // guards stream_ and assets_; never taken on the audio thread
    std::shared_ptr<oboe::AudioStream> stream_;
    std::map<std::string, std::weak_ptr<const MappedAsset>> assets_;
    bool wantOutput_ = false;
    /// Last position reported while playing: the reported position never goes backwards
    /// (latency estimates jitter by a few milliseconds).
    std::atomic<int64_t> lastPresented_{0};
};

}  // namespace stanaudio
