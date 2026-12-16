#pragma once

#include <atomic>
#include <cstdint>
#include <memory>

#include "stanaudio/Layout.h"
#include "stanaudio/Mixer.h"
#include "stanaudio/SnapshotExchange.h"

namespace stanaudio {

/**
 * Playback state machine around the Mixer, independent of the audio API (FR-PL1…FR-PL3).
 * Control methods are called from the UI thread; process() from the audio callback.
 * Starting and pausing ramp the output over a few milliseconds so there are no clicks.
 */
class Transport {
public:
    static constexpr int kDeclickFrames = 220;  // 5 ms

    Mixer& mixer() { return mixer_; }

    void setLayout(std::unique_ptr<Layout> layout);
    void play();
    /// Pauses after a short fade-out; the position then becomes `resumeAt` (or stays if < 0).
    void pause(int64_t resumeAt = -1);
    void seek(int64_t frame);
    /// Stops immediately without the fade-out. Only call when process() is not running
    /// (the audio stream is stopped or closed).
    void stopNow();

    bool isPlaying() const { return state_.load(std::memory_order_acquire) != State::Stopped; }
    /// Frames rendered so far (where the next audio callback continues).
    int64_t position() const { return position_.load(std::memory_order_acquire); }
    int64_t lengthFrames() const { return length_.load(std::memory_order_acquire); }

    /// Audio thread: fills `frames` interleaved stereo frames.
    void process(float* out, int frames);

private:
    enum class State { Stopped, Starting, Playing, Stopping };

    Mixer mixer_;
    SnapshotExchange<Layout> layouts_;
    std::atomic<State> state_{State::Stopped};
    std::atomic<int64_t> position_{0};
    std::atomic<int64_t> seekRequest_{-1};
    std::atomic<int64_t> resumeAt_{-1};
    std::atomic<int64_t> length_{0};
};

}  // namespace stanaudio
