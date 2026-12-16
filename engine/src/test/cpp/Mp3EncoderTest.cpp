#include <gtest/gtest.h>

#include <algorithm>

#include <vector>

#include "stanaudio/Dsp.h"
#include "stanaudio/Mp3Encoder.h"

using namespace stanaudio;

namespace {

std::vector<float> stereoSine(int frames, int sampleRate) {
    SineOscillator osc(440.0f, static_cast<float>(sampleRate));
    std::vector<float> pcm(static_cast<size_t>(frames) * 2);
    for (int i = 0; i < frames; ++i) pcm[2 * i] = pcm[2 * i + 1] = 0.5f * osc.next();
    return pcm;
}

// Finds the first MPEG audio frame header and returns its bitrate index, or -1.
int firstFrameBitrateIndex(const std::vector<uint8_t>& mp3) {
    for (size_t i = 0; i + 3 < mp3.size(); ++i) {
        if (mp3[i] == 0xFF && (mp3[i + 1] & 0xE0) == 0xE0) return mp3[i + 2] >> 4;
    }
    return -1;
}

std::vector<uint8_t> encodeSeconds(const Mp3Options& options, int seconds) {
    Mp3Encoder encoder;
    EXPECT_TRUE(encoder.open(options));
    const auto pcm = stereoSine(options.sampleRate * seconds, options.sampleRate);
    std::vector<uint8_t> mp3;
    // Feed in blocks like the offline renderer will.
    constexpr int kBlock = 4096;
    for (int f = 0; f < options.sampleRate * seconds; f += kBlock) {
        const int n = std::min(kBlock, options.sampleRate * seconds - f);
        EXPECT_TRUE(encoder.encode(pcm.data() + 2 * f, n, mp3));
    }
    EXPECT_TRUE(encoder.finish(mp3));
    return mp3;
}

}  // namespace

TEST(Mp3Encoder, VersionIs3100) { EXPECT_EQ(Mp3Encoder::lameVersion(), "3.100"); }

TEST(Mp3Encoder, Cbr320ProducesExpectedSize) {
    Mp3Options options;  // standard parameters: 44.1 kHz stereo 320 kbps CBR
    const auto mp3 = encodeSeconds(options, 2);
    // 320 kbps * 2 s = 80 000 bytes, plus/minus padding frames.
    EXPECT_GT(mp3.size(), 78'000u);
    EXPECT_LT(mp3.size(), 86'000u);
    // MPEG-1 Layer III bitrate index 14 = 320 kbps.
    EXPECT_EQ(firstFrameBitrateIndex(mp3), 14);
}

TEST(Mp3Encoder, Cbr128At48kHz) {
    Mp3Options options;
    options.sampleRate = 48000;
    options.cbrBitrateKbps = 128;
    const auto mp3 = encodeSeconds(options, 2);
    EXPECT_GT(mp3.size(), 30'000u);
    EXPECT_LT(mp3.size(), 36'000u);
    EXPECT_EQ(firstFrameBitrateIndex(mp3), 9);  // 128 kbps
}

TEST(Mp3Encoder, VbrAndMonoWork) {
    Mp3Options options;
    options.vbr = true;
    options.vbrQuality = 2;
    options.channels = 1;
    Mp3Encoder encoder;
    ASSERT_TRUE(encoder.open(options));
    std::vector<float> mono(44100, 0.25f);
    std::vector<uint8_t> mp3;
    ASSERT_TRUE(encoder.encode(mono.data(), 44100, mp3));
    ASSERT_TRUE(encoder.finish(mp3));
    EXPECT_GT(mp3.size(), 0u);
}

TEST(Mp3Encoder, RejectsInvalidChannelCount) {
    Mp3Options options;
    options.channels = 3;
    Mp3Encoder encoder;
    EXPECT_FALSE(encoder.open(options));
}
