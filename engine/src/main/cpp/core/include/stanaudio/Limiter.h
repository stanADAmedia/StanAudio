#pragma once

#include <cstdint>
#include <deque>
#include <vector>

namespace stanaudio {

/**
 * Look-ahead peak limiter for export (FR-X4). Output is delayed by `lookaheadFrames`; call flush()
 * at the end to get the remaining frames. Gain drops ahead of a peak (one-pole attack across the
 * look-ahead) and recovers with a ~100 ms release; anything still above the ceiling is clipped.
 */
class Limiter {
public:
    Limiter(int channels, float ceiling, int sampleRate, int lookaheadFrames = 220, float releaseMs = 100.0f);

    /// Processes `frames` interleaved frames from `in` and writes the same number of frames to `out`
    /// (the first lookahead frames of a stream are silence-padded latency, see flush()).
    void process(const float* in, float* out, int frames);
    /// Pushes out the last `latency()` frames.
    void flush(float* out);

    int latency() const { return lookahead_; }
    /// True once the limiter had to reduce the gain (or clip).
    bool engaged() const { return engaged_; }

private:
    void processFrame(const float* in, float* out);

    int channels_;
    float ceiling_;
    int lookahead_;
    float attack_;
    float release_;
    float envelope_ = 1.0f;
    bool engaged_ = false;
    int64_t index_ = 0;                          // frames pushed so far
    std::vector<float> delay_;                   // ring buffer, lookahead frames
    std::deque<std::pair<int64_t, float>> mins_; // monotonic queue of required gains
};

}  // namespace stanaudio
