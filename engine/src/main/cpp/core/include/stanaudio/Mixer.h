#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <vector>

#include "stanaudio/Layout.h"

namespace stanaudio {

/**
 * Real-time mixer (TRD 5.4). Signal chain per clip:
 *   asset (int16 → float) × clip gain × fade envelope → sum per track (overlaps add up)
 *   → track gain (smoothed) → balance → master gain (smoothed) → output.
 *
 * Parameter setters may be called from any thread; render() only from the audio thread.
 * render() never allocates, locks or does I/O.
 */
class Mixer {
public:
    static constexpr int kMaxTracks = 5;
    static constexpr int kMaxBlockFrames = 4096;

    Mixer();

    /// gainDb <= kSilenceDb is silence; pan −1 (left) … +1 (right).
    void setTrackParams(int track, float gainDb, float pan, bool mute, bool solo);
    void setMasterGain(float gainDb);

    /// Mixes `frames` interleaved stereo frames starting at project frame `position` into `out`
    /// (overwrites). Advances parameter smoothing.
    void render(const Layout& layout, int64_t position, float* out, int frames);

    /// Jumps smoothed parameters to their targets (e.g. while stopped).
    void settleParameters();

    /// Highest absolute sample value since the last call (post-fader), then resets it.
    float takeTrackPeak(int track);
    float takeMasterPeak();

private:
    struct Params {
        std::atomic<float> gain{1.0f};
        std::atomic<float> left{1.0f};
        std::atomic<float> right{1.0f};
        std::atomic<bool> mute{false};
        std::atomic<bool> solo{false};
    };

    void renderBlock(const Layout& layout, int64_t position, float* out, int frames);
    static void mixClip(const ClipLayout& clip, int64_t position, float* buffer, int frames);

    std::array<Params, kMaxTracks> params_;
    std::atomic<float> masterTarget_{1.0f};

    // Audio-thread smoothing state.
    std::array<float, kMaxTracks> gain_{};
    std::array<float, kMaxTracks> left_{};
    std::array<float, kMaxTracks> right_{};
    float master_ = 1.0f;
    float smoothing_;

    std::vector<float> trackBuffer_;
    std::array<std::atomic<float>, kMaxTracks> trackPeak_{};
    std::atomic<float> masterPeak_{0.0f};
};

}  // namespace stanaudio
