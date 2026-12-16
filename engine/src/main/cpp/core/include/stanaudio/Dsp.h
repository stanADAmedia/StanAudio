#pragma once

#include <cmath>
#include <numbers>

namespace stanaudio {

/// Gain at or below this level (dB) is treated as silence ("−∞" on the faders).
inline constexpr float kSilenceDb = -96.0f;

/// Converts decibels to a linear amplitude factor. Values <= kSilenceDb give 0.
inline float dbToGain(float db) {
    return db <= kSilenceDb ? 0.0f : std::pow(10.0f, db / 20.0f);
}

/// Converts a linear amplitude factor to decibels. 0 gives kSilenceDb.
inline float gainToDb(float gain) {
    return gain <= 0.0f ? kSilenceDb : std::fmax(kSilenceDb, 20.0f * std::log10(gain));
}

struct PanGains {
    float left;
    float right;
};

/// Constant-power pan law (−3 dB at centre). pan: −1 = left, 0 = centre, +1 = right.
inline PanGains panGains(float pan) {
    const float p = std::fmin(1.0f, std::fmax(-1.0f, pan));
    const float angle = (p + 1.0f) * std::numbers::pi_v<float> / 4.0f;
    return {std::cos(angle), std::sin(angle)};
}

/// Simple phase-accumulating sine generator (used for the engine self-test tone).
class SineOscillator {
public:
    SineOscillator(float frequencyHz, float sampleRate)
        : increment_(2.0f * std::numbers::pi_v<float> * frequencyHz / sampleRate) {}

    float next() {
        const float value = std::sin(phase_);
        phase_ += increment_;
        if (phase_ >= 2.0f * std::numbers::pi_v<float>) phase_ -= 2.0f * std::numbers::pi_v<float>;
        return value;
    }

private:
    float phase_ = 0.0f;
    float increment_;
};

}  // namespace stanaudio
