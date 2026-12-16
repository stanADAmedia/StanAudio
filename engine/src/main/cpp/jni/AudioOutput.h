#pragma once

#include <atomic>
#include <memory>
#include <mutex>

#include <oboe/Oboe.h>

#include "stanaudio/Dsp.h"

namespace stanaudio {

/// Oboe output stream. In M0 it only plays a self-test tone; the mixer is plugged in at M2.
class AudioOutput : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    bool startTestTone();
    void stop();
    bool isRunning() const { return running_.load(); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData,
                                          int32_t numFrames) override;
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    bool openAndStart();

    std::mutex lock_;  // guards stream_ (never taken on the audio thread)
    std::shared_ptr<oboe::AudioStream> stream_;
    std::unique_ptr<SineOscillator> oscillator_;
    std::atomic<bool> running_{false};
};

}  // namespace stanaudio
