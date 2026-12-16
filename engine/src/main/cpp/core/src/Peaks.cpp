#include "stanaudio/Peaks.h"

#include <algorithm>
#include <cstdio>
#include <cstring>

namespace stanaudio {

void PeaksBuilder::add(const int16_t* interleaved, int64_t frames) {
    const int bin = kFramesPerBin[0];
    for (int64_t f = 0; f < frames; ++f) {
        const int16_t* frame = interleaved + f * channels_;
        if (binFill_ == 0) binMin_ = binMax_ = frame[0];
        for (int c = 0; c < channels_; ++c) {
            binMin_ = std::min(binMin_, frame[c]);
            binMax_ = std::max(binMax_, frame[c]);
        }
        if (++binFill_ == bin) flushBin();
    }
    totalFrames_ += frames;
}

void PeaksBuilder::flushBin() {
    level0_.push_back(binMin_);
    level0_.push_back(binMax_);
    binFill_ = 0;
}

const std::vector<int16_t>& PeaksBuilder::level0() {
    if (binFill_ > 0) flushBin();
    return level0_;
}

bool PeaksBuilder::write(const std::string& path, int sampleRate) {
    std::vector<std::vector<int16_t>> levels;
    levels.push_back(level0());
    for (size_t l = 1; l < kFramesPerBin.size(); ++l) {
        const auto& prev = levels.back();
        const int group = kFramesPerBin[l] / kFramesPerBin[l - 1];
        std::vector<int16_t> next;
        const size_t prevBins = prev.size() / 2;
        for (size_t b = 0; b < prevBins; b += group) {
            int16_t mn = prev[2 * b], mx = prev[2 * b + 1];
            for (size_t i = b; i < std::min(prevBins, b + group); ++i) {
                mn = std::min(mn, prev[2 * i]);
                mx = std::max(mx, prev[2 * i + 1]);
            }
            next.push_back(mn);
            next.push_back(mx);
        }
        levels.push_back(std::move(next));
    }

    std::vector<uint8_t> out;
    auto put = [&out](uint64_t v, int bytes) {
        for (int i = 0; i < bytes; ++i) out.push_back(static_cast<uint8_t>(v >> (8 * i)));
    };
    out.insert(out.end(), {'S', 'A', 'P', 'K'});
    put(kVersion, 2);
    put(0, 2);
    put(static_cast<uint32_t>(sampleRate), 4);
    put(static_cast<uint64_t>(totalFrames_), 8);
    put(levels.size(), 4);
    for (size_t l = 0; l < levels.size(); ++l) {
        put(static_cast<uint32_t>(kFramesPerBin[l]), 4);
        put(levels[l].size() / 2, 4);
    }
    for (const auto& level : levels) {
        for (int16_t v : level) put(static_cast<uint16_t>(v), 2);
    }

    FILE* file = std::fopen(path.c_str(), "wb");
    if (file == nullptr) return false;
    bool ok = std::fwrite(out.data(), 1, out.size(), file) == out.size();
    ok = std::fclose(file) == 0 && ok;
    return ok;
}

}  // namespace stanaudio
