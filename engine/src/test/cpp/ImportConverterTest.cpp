#include <gtest/gtest.h>

#include <algorithm>

#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iterator>
#include <numbers>
#include <string>
#include <vector>

#include "stanaudio/ImportConverter.h"

using namespace stanaudio;

namespace {

struct Wav {
    int channels = 0;
    int sampleRate = 0;
    int bits = 0;
    std::vector<int16_t> samples;  // interleaved
    int64_t frames() const { return channels ? static_cast<int64_t>(samples.size()) / channels : 0; }
};

std::vector<uint8_t> readFile(const std::string& path) {
    std::ifstream in(path, std::ios::binary);
    return {std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
}

uint32_t u32(const uint8_t* p) { return p[0] | (p[1] << 8) | (p[2] << 16) | (static_cast<uint32_t>(p[3]) << 24); }
uint16_t u16(const uint8_t* p) { return static_cast<uint16_t>(p[0] | (p[1] << 8)); }

Wav readWav(const std::string& path) {
    const auto b = readFile(path);
    Wav w;
    EXPECT_GE(b.size(), 44u);
    EXPECT_EQ(std::memcmp(b.data(), "RIFF", 4), 0);
    EXPECT_EQ(std::memcmp(b.data() + 8, "WAVEfmt ", 8), 0);
    EXPECT_EQ(u32(b.data() + 4), b.size() - 8);
    w.channels = u16(b.data() + 22);
    w.sampleRate = static_cast<int>(u32(b.data() + 24));
    w.bits = u16(b.data() + 34);
    const uint32_t dataSize = u32(b.data() + 40);
    EXPECT_EQ(dataSize, b.size() - 44);
    w.samples.resize(dataSize / 2);
    std::memcpy(w.samples.data(), b.data() + 44, dataSize);
    return w;
}

std::string tmp(const std::string& name) { return testing::TempDir() + "/" + name; }

template <typename T>
void put(std::vector<uint8_t>& out, T v) {
    const auto* p = reinterpret_cast<const uint8_t*>(&v);
    out.insert(out.end(), p, p + sizeof(T));
}

/// Interleaved sine source in the given format.
std::vector<uint8_t> sine(SampleFormat fmt, int channels, int rate, int64_t frames, float freq = 440.0f,
                          float amp = 0.5f) {
    std::vector<uint8_t> out;
    for (int64_t i = 0; i < frames; ++i) {
        const double v = amp * std::sin(2.0 * std::numbers::pi * freq * static_cast<double>(i) / rate);
        for (int c = 0; c < channels; ++c) {
            switch (fmt) {
                case SampleFormat::U8: out.push_back(static_cast<uint8_t>(std::lround(v * 127.0) + 128)); break;
                case SampleFormat::S16: put(out, static_cast<int16_t>(std::lround(v * 32767.0))); break;
                case SampleFormat::S24: {
                    const auto s = static_cast<int32_t>(std::lround(v * 8388607.0));
                    out.push_back(static_cast<uint8_t>(s));
                    out.push_back(static_cast<uint8_t>(s >> 8));
                    out.push_back(static_cast<uint8_t>(s >> 16));
                    break;
                }
                case SampleFormat::S32: put(out, static_cast<int32_t>(std::llround(v * 2147483647.0))); break;
                case SampleFormat::F32: put(out, static_cast<float>(v)); break;
                case SampleFormat::F64: put(out, v); break;
            }
        }
    }
    return out;
}

/// Frequency estimate from positive-going zero crossings of channel `c`.
double estimateFrequency(const Wav& w, int c) {
    int crossings = 0;
    int64_t first = -1, last = -1;
    for (int64_t i = 1; i < w.frames(); ++i) {
        if (w.samples[(i - 1) * w.channels + c] < 0 && w.samples[i * w.channels + c] >= 0) {
            if (first < 0) first = i;
            last = i;
            ++crossings;
        }
    }
    return crossings > 1 ? (crossings - 1) * static_cast<double>(w.sampleRate) / static_cast<double>(last - first)
                         : 0.0;
}

int16_t peak(const Wav& w, int c) {
    int16_t p = 0;
    for (int64_t i = 0; i < w.frames(); ++i) p = std::max<int16_t>(p, std::abs(w.samples[i * w.channels + c]));
    return p;
}

Wav convert(const ImportSource& src, const std::vector<uint8_t>& bytes, size_t chunk, const std::string& name,
            int64_t skip = 0, int64_t drop = 0, bool* lossless = nullptr) {
    ImportConverter conv;
    EXPECT_EQ(conv.open(src, tmp(name + ".wav"), tmp(name + ".peaks"), skip, drop), ImportConverter::Status::Ok);
    for (size_t off = 0; off < bytes.size(); off += chunk) {
        EXPECT_EQ(conv.write(bytes.data() + off, std::min(chunk, bytes.size() - off)), ImportConverter::Status::Ok);
    }
    EXPECT_EQ(conv.finish(), ImportConverter::Status::Ok);
    if (lossless) *lossless = conv.lossless();
    const Wav w = readWav(tmp(name + ".wav"));
    EXPECT_EQ(w.frames(), conv.framesWritten());
    return w;
}

}  // namespace

TEST(ImportConverter, Stereo16At44kIsBitExact) {
    const auto in = sine(SampleFormat::S16, 2, 44100, 44100);
    bool lossless = false;
    const Wav w = convert({44100, 2, SampleFormat::S16}, in, 1000 /* odd chunk: splits frames */, "exact",
                          0, 0, &lossless);
    EXPECT_TRUE(lossless);
    EXPECT_EQ(w.channels, 2);
    EXPECT_EQ(w.sampleRate, 44100);
    EXPECT_EQ(w.bits, 16);
    ASSERT_EQ(w.samples.size() * 2, in.size());
    EXPECT_EQ(std::memcmp(w.samples.data(), in.data(), in.size()), 0);
}

TEST(ImportConverter, Mono16IsDuplicatedExactly) {
    const auto in = sine(SampleFormat::S16, 1, 44100, 1000);
    bool lossless = false;
    const Wav w = convert({44100, 1, SampleFormat::S16}, in, 333, "mono", 0, 0, &lossless);
    EXPECT_TRUE(lossless);
    ASSERT_EQ(w.frames(), 1000);
    for (int64_t i = 0; i < 1000; ++i) {
        int16_t s;
        std::memcpy(&s, in.data() + 2 * i, 2);
        EXPECT_EQ(w.samples[2 * i], s);
        EXPECT_EQ(w.samples[2 * i + 1], s);
    }
}

TEST(ImportConverter, Resamples48kTo44k) {
    const auto in = sine(SampleFormat::S16, 2, 48000, 48000);  // 1 s
    bool lossless = true;
    const Wav w = convert({48000, 2, SampleFormat::S16}, in, 4096, "rs48", 0, 0, &lossless);
    EXPECT_FALSE(lossless);
    EXPECT_NEAR(static_cast<double>(w.frames()), 44100.0, 2.0);
    EXPECT_NEAR(estimateFrequency(w, 0), 440.0, 0.5);
    EXPECT_NEAR(peak(w, 0), 16384, 200);
}

TEST(ImportConverter, Resamples22kMonoAnd96kStereo) {
    const Wav a = convert({22050, 1, SampleFormat::S16}, sine(SampleFormat::S16, 1, 22050, 22050), 5000, "rs22");
    EXPECT_NEAR(static_cast<double>(a.frames()), 44100.0, 2.0);
    EXPECT_NEAR(estimateFrequency(a, 1), 440.0, 0.5);

    const Wav b = convert({96000, 2, SampleFormat::F32}, sine(SampleFormat::F32, 2, 96000, 96000), 7777, "rs96");
    EXPECT_NEAR(static_cast<double>(b.frames()), 44100.0, 2.0);
    EXPECT_NEAR(estimateFrequency(b, 0), 440.0, 0.5);
}

TEST(ImportConverter, AllSampleFormatsDecodeToSameLevel) {
    for (SampleFormat fmt : {SampleFormat::U8, SampleFormat::S24, SampleFormat::S32, SampleFormat::F32,
                             SampleFormat::F64}) {
        const std::string name = "fmt" + std::to_string(static_cast<int>(fmt));
        const Wav w = convert({44100, 2, fmt}, sine(fmt, 2, 44100, 4410), 1001, name);
        EXPECT_EQ(w.frames(), 4410) << name;
        EXPECT_NEAR(peak(w, 0), 16384, fmt == SampleFormat::U8 ? 300 : 3) << name;
        EXPECT_NEAR(estimateFrequency(w, 1), 440.0, 1.0) << name;
    }
}

TEST(ImportConverter, DownmixesSurroundWithoutClipping) {
    // Same 0.5-amplitude sine in all 6 channels. An unnormalised downmix (FL + 0.707·FC + 0.707·BL)
    // would reach 1.2 and clip; the normalised one keeps the original level.
    const auto in = sine(SampleFormat::F32, 6, 44100, 4410, 440.0f, 0.5f);
    const Wav w = convert({44100, 6, SampleFormat::F32}, in, 4096, "surround");
    EXPECT_EQ(w.channels, 2);
    EXPECT_EQ(w.frames(), 4410);
    EXPECT_NEAR(peak(w, 0), 16384, 3);
    EXPECT_NEAR(peak(w, 1), 16384, 3);
}

TEST(ImportConverter, TrimsEncoderDelayAndPadding) {
    // Frame i carries value i so we can see exactly which frames survived.
    std::vector<uint8_t> in;
    for (int16_t i = 0; i < 1000; ++i) {
        put(in, i);
        put(in, i);
    }
    const Wav w = convert({44100, 2, SampleFormat::S16}, in, 64, "trim", /*skip*/ 100, /*drop*/ 50);
    ASSERT_EQ(w.frames(), 850);
    EXPECT_EQ(w.samples.front(), 100);
    EXPECT_EQ(w.samples.back(), 949);
}

TEST(ImportConverter, TooLongFailsAndAbortDeletesFiles) {
    ImportConverter conv;
    const std::string wav = tmp("long.wav"), pk = tmp("long.peaks");
    ASSERT_EQ(conv.open({44100, 2, SampleFormat::S16}, wav, pk, 0, 0, /*max*/ 1000), ImportConverter::Status::Ok);
    const auto in = sine(SampleFormat::S16, 2, 44100, 2000);
    EXPECT_EQ(conv.write(in.data(), in.size()), ImportConverter::Status::TooLong);
    conv.abort();
    EXPECT_EQ(std::fopen(wav.c_str(), "rb"), nullptr);
}

TEST(ImportConverter, RejectsInvalidFormat) {
    ImportConverter conv;
    EXPECT_EQ(conv.open({44100, 0, SampleFormat::S16}, tmp("x.wav"), tmp("x.peaks")),
              ImportConverter::Status::InvalidFormat);
}

TEST(ImportConverter, WritesPeaksFile) {
    const auto in = sine(SampleFormat::S16, 2, 44100, 44100);
    convert({44100, 2, SampleFormat::S16}, in, 4096, "peaks");
    const auto b = readFile(tmp("peaks.peaks"));
    ASSERT_GE(b.size(), 24u);
    EXPECT_EQ(std::memcmp(b.data(), "SAPK", 4), 0);
    EXPECT_EQ(u16(b.data() + 4), 1);
    EXPECT_EQ(u32(b.data() + 8), 44100u);
    uint64_t frames;
    std::memcpy(&frames, b.data() + 12, 8);
    EXPECT_EQ(frames, 44100u);
    const uint32_t levels = u32(b.data() + 20);
    ASSERT_EQ(levels, 4u);
    const uint32_t expectedBins[] = {173, 44, 11, 3};  // ceil(44100 / framesPerBin)
    size_t total = 24 + levels * 8;
    for (uint32_t l = 0; l < levels; ++l) {
        EXPECT_EQ(u32(b.data() + 24 + 8 * l), static_cast<uint32_t>(PeaksBuilder::kFramesPerBin[l]));
        EXPECT_EQ(u32(b.data() + 28 + 8 * l), expectedBins[l]);
        total += expectedBins[l] * 4;
    }
    EXPECT_EQ(b.size(), total);
    // Level 3, bin 0 spans 16384 frames of a 0.5-amplitude sine: min ≈ −16384, max ≈ +16384.
    const uint8_t* l3 = b.data() + 24 + levels * 8 + (173 + 44 + 11) * 4;
    EXPECT_NEAR(static_cast<int16_t>(u16(l3)), -16384, 5);
    EXPECT_NEAR(static_cast<int16_t>(u16(l3 + 2)), 16384, 5);
}
