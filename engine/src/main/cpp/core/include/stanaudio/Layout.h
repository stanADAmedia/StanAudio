#pragma once

#include <cstdint>
#include <memory>
#include <vector>

#include "stanaudio/Fades.h"
#include "stanaudio/MappedAsset.h"

namespace stanaudio {

/// One clip as the mixer sees it. Positions are in project frames (44.1 kHz).
struct ClipLayout {
    std::shared_ptr<const MappedAsset> asset;
    int64_t start = 0;
    int64_t sourceOffset = 0;
    int64_t length = 0;
    float gain = 1.0f;  // linear
    int64_t fadeIn = 0;
    int64_t fadeOut = 0;
    FadeCurve fadeInCurve = FadeCurve::SCurve;
    FadeCurve fadeOutCurve = FadeCurve::SCurve;
    /// Automatic equal-power crossfades with overlapping clips on the same track.
    int64_t crossfadeIn = 0;
    int64_t crossfadeOut = 0;
    bool microFadeIn = false;   // start was cut or trimmed
    bool microFadeOut = false;  // end was cut or trimmed

    int64_t end() const { return start + length; }
};

struct TrackLayout {
    std::vector<ClipLayout> clips;  // in zOrder; overlapping clips are summed
};

/// Immutable arrangement of clips. Track gain/pan/mute/solo are separate (Mixer::setTrackParams).
struct Layout {
    std::vector<TrackLayout> tracks;
    int64_t lengthFrames = 0;  // end of the last clip
};

/// Fills microFade flags and lengthFrames from the clips and their assets.
void finalizeLayout(Layout& layout);

}  // namespace stanaudio
