#pragma once

#include <cmath>
#include <cstdint>
#include <numbers>

namespace stanaudio {

/// Values match com.stanaudio.core.model.FadeCurve ordinal order.
enum class FadeCurve : int32_t { Linear = 0, Logarithmic = 1, SCurve = 2 };

/// Length of the automatic anti-click fade on cut/trimmed clip edges (FR-E10e): 3 ms.
inline constexpr int64_t kMicroFadeFrames = 132;

/**
 * Fade-in gain for position x in [0, 1] (0 = start of the fade, 1 = full level).
 * Fade-outs use the same curve mirrored: gain(1 - x).
 */
inline float fadeGain(FadeCurve curve, float x) {
    if (x <= 0.0f) return 0.0f;
    if (x >= 1.0f) return 1.0f;
    switch (curve) {
        case FadeCurve::Linear:
            return x;
        case FadeCurve::Logarithmic: {
            // Linear in decibels from −60 dB to 0 dB, offset so that it starts at exact silence.
            constexpr float floor = 0.001f;  // −60 dB
            return (std::pow(10.0f, 3.0f * (x - 1.0f)) - floor) / (1.0f - floor);
        }
        case FadeCurve::SCurve:
            return 0.5f - 0.5f * std::cos(std::numbers::pi_v<float> * x);
    }
    return x;
}

}  // namespace stanaudio
