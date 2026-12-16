#pragma once

#include <cstdint>
#include <string>
#include <vector>

struct lame_global_struct;

namespace stanaudio {

struct Mp3Options {
    int sampleRate = 44100;
    int channels = 2;          // 1 or 2
    bool vbr = false;
    int cbrBitrateKbps = 320;  // used when vbr == false
    int vbrQuality = 0;        // 0 (V0, best) .. 9, used when vbr == true
    int algorithmQuality = 2;  // LAME -q: 0 (best, slowest) .. 9
};

/// RAII wrapper around a LAME encoder instance. Not thread-safe.
class Mp3Encoder {
public:
    Mp3Encoder() = default;
    ~Mp3Encoder();
    Mp3Encoder(const Mp3Encoder&) = delete;
    Mp3Encoder& operator=(const Mp3Encoder&) = delete;

    /// Returns false if LAME rejects the options.
    bool open(const Mp3Options& options);

    /// Encodes interleaved float samples in [-1, 1]; appends MP3 bytes to `out`.
    bool encode(const float* interleaved, int frames, std::vector<uint8_t>& out);

    /// Flushes the remaining MP3 frames into `out`.
    bool finish(std::vector<uint8_t>& out);

    static std::string lameVersion();

private:
    void close();

    lame_global_struct* lame_ = nullptr;
    int channels_ = 2;
};

}  // namespace stanaudio
