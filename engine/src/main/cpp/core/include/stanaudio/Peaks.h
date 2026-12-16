#pragma once

#include <array>
#include <cstdint>
#include <string>
#include <vector>

namespace stanaudio {

/**
 * Builds the multi-resolution waveform file (`<assetId>.peaks`, TRD 5.3).
 *
 * File layout (little-endian):
 *   char[4]  magic "SAPK"
 *   u16      version (1)
 *   u16      reserved (0)
 *   u32      sampleRate
 *   u64      totalFrames
 *   u32      levelCount
 *   levelCount × { u32 framesPerBin, u32 binCount }
 *   for each level, binCount × { i16 min, i16 max }   (all channels combined)
 */
class PeaksBuilder {
public:
    static constexpr std::array<int, 4> kFramesPerBin = {256, 1024, 4096, 16384};
    static constexpr uint16_t kVersion = 1;

    explicit PeaksBuilder(int channels = 2) : channels_(channels) {}

    void add(const int16_t* interleaved, int64_t frames);
    bool write(const std::string& path, int sampleRate);

    int64_t totalFrames() const { return totalFrames_; }
    /// Level-0 bins (256 frames each), min/max pairs; flushes the partial bin.
    const std::vector<int16_t>& level0();

private:
    void flushBin();

    int channels_;
    int64_t totalFrames_ = 0;
    int binFill_ = 0;
    int16_t binMin_ = 0;
    int16_t binMax_ = 0;
    std::vector<int16_t> level0_;
};

}  // namespace stanaudio
