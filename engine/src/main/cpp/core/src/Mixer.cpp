#include "stanaudio/Mixer.h"

#include <algorithm>
#include <cmath>

#include "stanaudio/Dsp.h"

namespace stanaudio {

namespace {

constexpr float kSampleRate = 44100.0f;
constexpr float kSmoothingSeconds = 0.005f;  // one-pole time constant: ~20 ms to settle

/// Stereo balance with 0 dB at centre (project audio is always stereo, FR-T5a).
PanGains balanceGains(float pan) {
    const PanGains p = panGains(pan);
    constexpr float kCentreCompensation = 1.41421356f;
    return {std::fmin(1.0f, p.left * kCentreCompensation), std::fmin(1.0f, p.right * kCentreCompensation)};
}

void updatePeak(std::atomic<float>& peak, float value) {
    float current = peak.load(std::memory_order_relaxed);
    while (value > current && !peak.compare_exchange_weak(current, value, std::memory_order_relaxed)) {
    }
}

}  // namespace

void finalizeLayout(Layout& layout) {
    layout.lengthFrames = 0;
    for (auto& track : layout.tracks) {
        for (auto& clip : track.clips) {
            clip.microFadeIn = clip.sourceOffset > 0;
            clip.microFadeOut = clip.asset && clip.sourceOffset + clip.length < clip.asset->frames();
            layout.lengthFrames = std::max(layout.lengthFrames, clip.end());
        }
    }
}

Mixer::Mixer()
    : smoothing_(1.0f - std::exp(-1.0f / (kSmoothingSeconds * kSampleRate))),
      trackBuffer_(static_cast<size_t>(kMaxBlockFrames) * 2) {
    gain_.fill(1.0f);
    left_.fill(1.0f);
    right_.fill(1.0f);
    for (auto& p : trackPeak_) p.store(0.0f);
}

void Mixer::setTrackParams(int track, float gainDb, float pan, bool mute, bool solo) {
    if (track < 0 || track >= kMaxTracks) return;
    const PanGains b = balanceGains(pan);
    Params& p = params_[track];
    p.gain.store(dbToGain(gainDb), std::memory_order_relaxed);
    p.left.store(b.left, std::memory_order_relaxed);
    p.right.store(b.right, std::memory_order_relaxed);
    p.mute.store(mute, std::memory_order_relaxed);
    p.solo.store(solo, std::memory_order_relaxed);
}

void Mixer::setMasterGain(float gainDb) { masterTarget_.store(dbToGain(gainDb), std::memory_order_relaxed); }

void Mixer::settleParameters() {
    bool anySolo = false;
    for (const auto& p : params_) anySolo = anySolo || p.solo.load(std::memory_order_relaxed);
    for (int t = 0; t < kMaxTracks; ++t) {
        const Params& p = params_[t];
        const bool audible = !p.mute.load(std::memory_order_relaxed) && (!anySolo || p.solo.load(std::memory_order_relaxed));
        gain_[t] = audible ? p.gain.load(std::memory_order_relaxed) : 0.0f;
        left_[t] = p.left.load(std::memory_order_relaxed);
        right_[t] = p.right.load(std::memory_order_relaxed);
    }
    master_ = masterTarget_.load(std::memory_order_relaxed);
}

void Mixer::render(const Layout& layout, int64_t position, float* out, int frames) {
    while (frames > 0) {
        const int n = std::min(frames, kMaxBlockFrames);
        renderBlock(layout, position, out, n);
        position += n;
        out += 2 * n;
        frames -= n;
    }
}

void Mixer::renderBlock(const Layout& layout, int64_t position, float* out, int frames) {
    std::fill(out, out + 2 * frames, 0.0f);

    bool anySolo = false;
    for (const auto& p : params_) anySolo = anySolo || p.solo.load(std::memory_order_relaxed);

    const int tracks = std::min(static_cast<int>(layout.tracks.size()), kMaxTracks);
    for (int t = 0; t < kMaxTracks; ++t) {
        const Params& p = params_[t];
        const bool audible = !p.mute.load(std::memory_order_relaxed) && (!anySolo || p.solo.load(std::memory_order_relaxed));
        const float gainTarget = audible ? p.gain.load(std::memory_order_relaxed) : 0.0f;
        const float leftTarget = p.left.load(std::memory_order_relaxed);
        const float rightTarget = p.right.load(std::memory_order_relaxed);

        bool hasAudio = false;
        if (t < tracks) {
            std::fill(trackBuffer_.begin(), trackBuffer_.begin() + 2 * frames, 0.0f);
            for (const ClipLayout& clip : layout.tracks[t].clips) {
                if (clip.asset && clip.start < position + frames && clip.end() > position) {
                    mixClip(clip, position, trackBuffer_.data(), frames);
                    hasAudio = true;
                }
            }
        }
        if (!hasAudio) {
            // Nothing to play: just move the smoothing on so parameters are current later.
            gain_[t] = gainTarget;
            left_[t] = leftTarget;
            right_[t] = rightTarget;
            continue;
        }

        float g = gain_[t], l = left_[t], r = right_[t];
        float peak = 0.0f;
        const float a = smoothing_;
        for (int i = 0; i < frames; ++i) {
            g += (gainTarget - g) * a;
            l += (leftTarget - l) * a;
            r += (rightTarget - r) * a;
            const float sl = trackBuffer_[2 * i] * g * l;
            const float sr = trackBuffer_[2 * i + 1] * g * r;
            out[2 * i] += sl;
            out[2 * i + 1] += sr;
            peak = std::fmax(peak, std::fmax(std::fabs(sl), std::fabs(sr)));
        }
        // Snap when close, so steady state is exact (bit-exact unity playback).
        gain_[t] = std::fabs(g - gainTarget) < 1e-6f ? gainTarget : g;
        left_[t] = std::fabs(l - leftTarget) < 1e-6f ? leftTarget : l;
        right_[t] = std::fabs(r - rightTarget) < 1e-6f ? rightTarget : r;
        updatePeak(trackPeak_[t], peak);
    }

    const float masterTarget = masterTarget_.load(std::memory_order_relaxed);
    float m = master_;
    float peak = 0.0f;
    for (int i = 0; i < frames; ++i) {
        m += (masterTarget - m) * smoothing_;
        out[2 * i] *= m;
        out[2 * i + 1] *= m;
        peak = std::fmax(peak, std::fmax(std::fabs(out[2 * i]), std::fabs(out[2 * i + 1])));
    }
    master_ = std::fabs(m - masterTarget) < 1e-6f ? masterTarget : m;
    updatePeak(masterPeak_, peak);
}

void Mixer::mixClip(const ClipLayout& clip, int64_t position, float* buffer, int frames) {
    const int64_t from = std::max(position, clip.start);
    const int64_t to = std::min(position + frames, clip.end());
    const int16_t* src = clip.asset->samples();
    const int64_t assetFrames = clip.asset->frames();
    constexpr float kScale = 1.0f / 32768.0f;

    for (int64_t f = from; f < to; ++f) {
        const int64_t t = f - clip.start;           // offset inside the clip
        const int64_t s = clip.sourceOffset + t;    // frame in the asset
        if (s < 0 || s >= assetFrames) continue;    // asset shorter than expected: silence
        const int64_t fromEnd = clip.length - t;    // 1 … length
        float env = clip.gain;
        if (t < clip.fadeIn) env *= fadeGain(clip.fadeInCurve, static_cast<float>(t) / static_cast<float>(clip.fadeIn));
        if (fromEnd <= clip.fadeOut) {
            env *= fadeGain(clip.fadeOutCurve, static_cast<float>(fromEnd - 1) / static_cast<float>(clip.fadeOut));
        }
        // Equal-power crossfade: sin² + cos² = 1 across the overlap, so loudness does not dip.
        if (t < clip.crossfadeIn) {
            env *= std::sin(1.5707963f * static_cast<float>(t) / static_cast<float>(clip.crossfadeIn));
        }
        if (fromEnd <= clip.crossfadeOut) {
            env *= std::sin(1.5707963f * static_cast<float>(fromEnd) / static_cast<float>(clip.crossfadeOut));
        }
        if (clip.microFadeIn && t < kMicroFadeFrames) env *= static_cast<float>(t) / kMicroFadeFrames;
        if (clip.microFadeOut && fromEnd <= kMicroFadeFrames) {
            env *= static_cast<float>(fromEnd - 1) / kMicroFadeFrames;
        }
        const size_t o = static_cast<size_t>(f - position) * 2;
        buffer[o] += static_cast<float>(src[2 * s]) * kScale * env;
        buffer[o + 1] += static_cast<float>(src[2 * s + 1]) * kScale * env;
    }
}

float Mixer::takeTrackPeak(int track) {
    if (track < 0 || track >= kMaxTracks) return 0.0f;
    return trackPeak_[track].exchange(0.0f, std::memory_order_relaxed);
}

float Mixer::takeMasterPeak() { return masterPeak_.exchange(0.0f, std::memory_order_relaxed); }

}  // namespace stanaudio
