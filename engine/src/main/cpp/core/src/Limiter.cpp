#include "stanaudio/Limiter.h"

#include <algorithm>
#include <cmath>

namespace stanaudio {

Limiter::Limiter(int channels, float ceiling, int sampleRate, int lookaheadFrames, float releaseMs)
    : channels_(channels),
      ceiling_(ceiling),
      lookahead_(std::max(1, lookaheadFrames)),
      attack_(1.0f - std::exp(-4.0f / static_cast<float>(std::max(1, lookaheadFrames)))),
      release_(1.0f - std::exp(-1.0f / (releaseMs * 0.001f * static_cast<float>(sampleRate)))),
      delay_(static_cast<size_t>(lookahead_) * static_cast<size_t>(channels), 0.0f) {}

void Limiter::process(const float* in, float* out, int frames) {
    for (int f = 0; f < frames; ++f) processFrame(in + f * channels_, out + f * channels_);
}

void Limiter::flush(float* out) {
    std::vector<float> zero(static_cast<size_t>(channels_), 0.0f);
    for (int f = 0; f < lookahead_; ++f) processFrame(zero.data(), out + f * channels_);
}

void Limiter::processFrame(const float* in, float* out) {
    // Gain this incoming frame needs.
    float peak = 0.0f;
    for (int c = 0; c < channels_; ++c) peak = std::max(peak, std::fabs(in[c]));
    const float required = peak > ceiling_ ? ceiling_ / peak : 1.0f;
    while (!mins_.empty() && mins_.back().second >= required) mins_.pop_back();
    mins_.emplace_back(index_, required);
    // The frame leaving the delay line is index_ - lookahead_; it must respect every frame up to index_.
    const int64_t leaving = index_ - lookahead_;
    while (!mins_.empty() && mins_.front().first < leaving) mins_.pop_front();
    const float target = mins_.front().second;

    envelope_ += (target - envelope_) * (target < envelope_ ? attack_ : release_);
    if (envelope_ < 0.9999f) engaged_ = true;

    float* slot = delay_.data() + (index_ % lookahead_) * channels_;
    for (int c = 0; c < channels_; ++c) {
        float v = slot[c] * envelope_;
        if (v > ceiling_) { v = ceiling_; engaged_ = true; }
        if (v < -ceiling_) { v = -ceiling_; engaged_ = true; }
        out[c] = v;
        slot[c] = in[c];
    }
    ++index_;
}

}  // namespace stanaudio
