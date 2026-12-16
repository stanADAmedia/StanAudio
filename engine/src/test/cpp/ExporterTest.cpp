#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <functional>
#include <iterator>
#include <numbers>
#include <string>
#include <vector>

#include "stanaudio/Exporter.h"
#include "stanaudio/Limiter.h"
#include "stanaudio/Mixer.h"
#include "stanaudio/WavWriter.h"

using namespace stanaudio;

namespace {

std::string tmp(const std::string& name) { return testing::TempDir() + "/exp_" + name; }

std::vector<uint8_t> readFile(const std::string& path) {
    std::ifstream in(path, std::ios::binary);
    return {std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>()};
}

uint32_t u32(const uint8_t* p) { return p[0] | (p[1] << 8) | (p[2] << 16) | (static_cast<uint32_t>(p[3]) << 24); }
uint16_t u16(const uint8_t* p) { return static_cast<uint16_t>(p[0] | (p[1] << 8)); }

struct Wav {
    int format = 0, channels = 0, rate = 0, bits = 0;
    std::vector<float> samples;  // interleaved, −1…1
    int64_t frames() const { return channels ? static_cast<int64_t>(samples.size()) / channels : 0; }
};

Wav readWav(const std::string& path) {
    const auto b = readFile(path);
    Wav w;
    EXPECT_GE(b.size(), 44u);
    EXPECT_EQ(std::memcmp(b.data(), "RIFF", 4), 0);
    w.format = u16(b.data() + 20);
    w.channels = u16(b.data() + 22);
    w.rate = static_cast<int>(u32(b.data() + 24));
    w.bits = u16(b.data() + 34);
    const uint32_t size = u32(b.data() + 40);
    EXPECT_EQ(size, b.size() - 44);
    const uint8_t* d = b.data() + 44;
    if (w.format == 3) {
        w.samples.resize(size / 4);
        std::memcpy(w.samples.data(), d, size);
    } else if (w.bits == 16) {
        for (uint32_t i = 0; i < size; i += 2) w.samples.push_back(static_cast<int16_t>(u16(d + i)) / 32768.0f);
    } else {
        for (uint32_t i = 0; i < size; i += 3) {
            int32_t v = d[i] | (d[i + 1] << 8) | (d[i + 2] << 16);
            if (v & 0x800000) v |= ~0xFFFFFF;
            w.samples.push_back(static_cast<float>(v) / 8388608.0f);
        }
    }
    return w;
}

std::shared_ptr<const MappedAsset> asset(const std::string& name, int64_t frames, const std::function<float(int64_t)>& left,
                                         const std::function<float(int64_t)>& right) {
    std::vector<int16_t> pcm(static_cast<size_t>(frames) * 2);
    for (int64_t i = 0; i < frames; ++i) {
        pcm[2 * i] = static_cast<int16_t>(std::lround(left(i) * 32767.0));
        pcm[2 * i + 1] = static_cast<int16_t>(std::lround(right(i) * 32767.0));
    }
    WavWriter w;
    EXPECT_TRUE(w.open(tmp(name), 44100, 2, WavWriter::Encoding::PCM16));
    w.writePcm16(pcm.data(), frames);
    w.finalize();
    return MappedAsset::open(tmp(name));
}

float sine(int64_t i, double hz = 440.0, double amp = 0.5) {
    return static_cast<float>(amp * std::sin(2.0 * std::numbers::pi * hz * static_cast<double>(i) / 44100.0));
}

Layout layoutOf(std::vector<std::vector<ClipLayout>> tracks) {
    Layout l;
    for (auto& clips : tracks) l.tracks.push_back(TrackLayout{std::move(clips)});
    finalizeLayout(l);
    return l;
}

ClipLayout clip(std::shared_ptr<const MappedAsset> a, int64_t start) {
    ClipLayout c;
    c.length = a->frames();
    c.asset = std::move(a);
    c.start = start;
    return c;
}

double frequency(const Wav& w, int ch) {
    int crossings = 0;
    int64_t first = -1, last = -1;
    for (int64_t i = 1; i < w.frames(); ++i) {
        if (w.samples[(i - 1) * w.channels + ch] < 0 && w.samples[i * w.channels + ch] >= 0) {
            if (first < 0) first = i;
            last = i;
            ++crossings;
        }
    }
    return (crossings - 1) * static_cast<double>(w.rate) / static_cast<double>(last - first);
}

float peakOf(const Wav& w) {
    float p = 0;
    for (float s : w.samples) p = std::max(p, std::fabs(s));
    return p;
}

ExportOptions wav(WavWriter::Encoding e = WavWriter::Encoding::FLOAT32) {
    ExportOptions o;
    o.format = ExportOptions::Format::Wav;
    o.wavEncoding = e;
    return o;
}

}  // namespace

TEST(Exporter, Float32MatchesThePlaybackMixExactly) {
    auto a = asset("a.wav", 30000, [](int64_t i) { return sine(i); }, [](int64_t i) { return sine(i, 660); });
    const Layout l = layoutOf({{clip(a, 1000)}, {clip(a, 5000)}});
    std::vector<TrackSettings> tracks = {{-3.0f, 0.4f, false, false}, {0.0f, -0.2f, false, false}};

    Exporter exporter;
    const auto r = exporter.run(l, tracks, -2.0f, wav(), tmp("exact.wav"), nullptr);
    ASSERT_EQ(r.status, ExportResult::Status::Ok);
    EXPECT_FALSE(r.limited);
    const Wav w = readWav(tmp("exact.wav"));
    EXPECT_EQ(w.format, 3);
    EXPECT_EQ(w.frames(), l.lengthFrames);
    EXPECT_EQ(r.frames, l.lengthFrames);

    Mixer m;
    m.setTrackParams(0, -3.0f, 0.4f, false, false);
    m.setTrackParams(1, 0.0f, -0.2f, false, false);
    m.setMasterGain(-2.0f);
    m.settleParameters();
    std::vector<float> expected(static_cast<size_t>(l.lengthFrames) * 2);
    m.render(l, 0, expected.data(), static_cast<int>(l.lengthFrames));
    ASSERT_EQ(w.samples.size(), expected.size());
    for (size_t i = 0; i < expected.size(); ++i) ASSERT_EQ(w.samples[i], expected[i]) << i;
}

TEST(Exporter, Pcm16And24AreDitheredQuantisations) {
    auto a = asset("q.wav", 20000, [](int64_t i) { return sine(i); }, [](int64_t i) { return sine(i); });
    const Layout l = layoutOf({{clip(a, 0)}});
    Exporter e;
    ASSERT_EQ(e.run(l, {{}}, 0.0f, wav(WavWriter::Encoding::PCM16), tmp("p16.wav"), nullptr).status, ExportResult::Status::Ok);
    ASSERT_EQ(e.run(l, {{}}, 0.0f, wav(WavWriter::Encoding::PCM24), tmp("p24.wav"), nullptr).status, ExportResult::Status::Ok);
    const Wav w16 = readWav(tmp("p16.wav")), w24 = readWav(tmp("p24.wav"));
    EXPECT_EQ(w16.bits, 16);
    EXPECT_EQ(w24.bits, 24);
    ASSERT_EQ(w16.frames(), 20000);
    ASSERT_EQ(w24.frames(), 20000);
    for (int64_t i = 0; i < 20000; ++i) {
        const float ref = std::lround(sine(i) * 32767.0) / 32768.0f;
        ASSERT_NEAR(w16.samples[2 * i], ref, 2.0f / 32768.0f) << i;
        ASSERT_NEAR(w24.samples[2 * i], ref, 2.0f / 8388608.0f) << i;
    }
}

TEST(Exporter, ResamplesTo48kAndDownmixesToMono) {
    auto a = asset("m.wav", 44100, [](int64_t i) { return sine(i, 440, 0.4); }, [](int64_t i) { return sine(i, 440, 0.2); });
    const Layout l = layoutOf({{clip(a, 0)}});
    auto o = wav();
    o.sampleRate = 48000;
    o.channels = 1;
    Exporter e;
    const auto r = e.run(l, {{}}, 0.0f, o, tmp("48mono.wav"), nullptr);
    ASSERT_EQ(r.status, ExportResult::Status::Ok);
    const Wav w = readWav(tmp("48mono.wav"));
    EXPECT_EQ(w.rate, 48000);
    EXPECT_EQ(w.channels, 1);
    EXPECT_NEAR(static_cast<double>(w.frames()), 48000.0, 2.0);
    EXPECT_EQ(r.frames, w.frames());
    EXPECT_NEAR(frequency(w, 0), 440.0, 0.5);
    EXPECT_NEAR(peakOf(w), 0.3f, 0.005f); // (0.4 + 0.2) / 2
}

TEST(Exporter, NormalisesToMinusOneDbfs) {
    auto a = asset("n.wav", 20000, [](int64_t i) { return sine(i, 440, 0.25); }, [](int64_t i) { return sine(i, 440, 0.1); });
    auto o = wav();
    o.normalize = true;
    std::vector<float> progress;
    Exporter e;
    const auto r = e.run(layoutOf({{clip(a, 0)}}), {{}}, 0.0f, o, tmp("norm.wav"), [&](float f) { progress.push_back(f); return true; });
    ASSERT_EQ(r.status, ExportResult::Status::Ok);
    EXPECT_NEAR(r.peakDb, 20 * std::log10(0.25f), 0.05f);
    EXPECT_NEAR(peakOf(readWav(tmp("norm.wav"))), 0.89125f, 0.0005f);
    ASSERT_FALSE(progress.empty());
    EXPECT_TRUE(std::is_sorted(progress.begin(), progress.end()));
    EXPECT_FLOAT_EQ(progress.back(), 1.0f);
}

TEST(Exporter, LimiterKeepsAnOverloadedMixUnderTheCeiling) {
    auto loud = asset("loud.wav", 44100, [](int64_t i) { return sine(i, 220, 0.9); }, [](int64_t i) { return sine(i, 220, 0.9); });
    const Layout l = layoutOf({{clip(loud, 0)}, {clip(loud, 0)}});  // sums to 1.8
    Exporter e;
    auto r = e.run(l, {{}, {}}, 0.0f, wav(WavWriter::Encoding::PCM16), tmp("lim16.wav"), nullptr);
    ASSERT_EQ(r.status, ExportResult::Status::Ok);
    EXPECT_TRUE(r.limited);
    EXPECT_GT(r.peakDb, 5.0f);
    EXPECT_LE(peakOf(readWav(tmp("lim16.wav"))), 32767.0f / 32768.0f + 2.0f / 32768.0f);

    auto o = wav();
    o.format = ExportOptions::Format::Wav;
    r = e.run(l, {{}, {}}, 0.0f, o, tmp("limf.wav"), nullptr);
    EXPECT_LE(peakOf(readWav(tmp("limf.wav"))), 1.0f);
}

TEST(Limiter, PassesQuietAudioUnchangedAndCatchesPeaks) {
    Limiter quiet(1, 0.9f, 44100, 10);
    std::vector<float> in(100), out(100);
    for (int i = 0; i < 100; ++i) in[i] = 0.5f * std::sin(i * 0.3f);
    quiet.process(in.data(), out.data(), 100);
    for (int i = 10; i < 100; ++i) EXPECT_FLOAT_EQ(out[i], in[i - 10]);
    EXPECT_FALSE(quiet.engaged());

    Limiter lim(1, 0.5f, 44100, 50);
    std::vector<float> loud(30000, 0.1f), res(30000);
    loud[1000] = 2.0f;  // a single spike
    lim.process(loud.data(), res.data(), 30000);
    float peak = 0;
    for (float v : res) peak = std::max(peak, std::fabs(v));
    EXPECT_LE(peak, 0.5f);
    EXPECT_TRUE(lim.engaged());
    EXPECT_NEAR(res[29999], 0.1f, 0.001f);  // gain recovered after the ~100 ms release (0.6 s later)
}

TEST(Exporter, Mp3HasUtf16TitleAndInfoTag) {
    auto a = asset("mp3.wav", 2 * 44100, [](int64_t i) { return sine(i); }, [](int64_t i) { return sine(i); });
    ExportOptions o;  // MP3, 320 kbps CBR, 44.1 kHz stereo
    o.mp3.title = "Тест mix";
    Exporter e;
    const auto r = e.run(layoutOf({{clip(a, 0)}}), {{}}, 0.0f, o, tmp("out.mp3"), nullptr);
    ASSERT_EQ(r.status, ExportResult::Status::Ok);
    const auto b = readFile(tmp("out.mp3"));
    ASSERT_GT(b.size(), 70'000u);
    EXPECT_LT(b.size(), 95'000u);  // 320 kbps × 2 s ≈ 80 kB
    ASSERT_EQ(std::memcmp(b.data(), "ID3", 3), 0);
    // Title as UTF-16LE with BOM: FF FE then "Т" (0x0422).
    const uint8_t title[] = {0xFF, 0xFE, 0x22, 0x04, 0x35, 0x04};
    EXPECT_NE(std::search(b.begin(), b.end(), std::begin(title), std::end(title)), b.end());
    const size_t tagSize = 10 + ((b[6] << 21) | (b[7] << 14) | (b[8] << 7) | b[9]);
    ASSERT_LT(tagSize + 4, b.size());
    EXPECT_EQ(b[tagSize], 0xFF);                       // first MPEG frame right after the tag
    EXPECT_EQ(b[tagSize + 2] >> 4, 14);                // 320 kbps
    const std::string info = "Info";                   // CBR info frame filled in at the end
    EXPECT_NE(std::search(b.begin() + static_cast<long>(tagSize), b.begin() + static_cast<long>(tagSize) + 200, info.begin(), info.end()),
              b.begin() + static_cast<long>(tagSize) + 200);

    ExportOptions v;
    v.mp3.vbr = true;
    v.mp3.vbrQuality = 2;
    ASSERT_EQ(e.run(layoutOf({{clip(a, 0)}}), {{}}, 0.0f, v, tmp("vbr.mp3"), nullptr).status, ExportResult::Status::Ok);
    const auto vb = readFile(tmp("vbr.mp3"));
    const std::string xing = "Xing";
    EXPECT_NE(std::search(vb.begin(), vb.begin() + 300, xing.begin(), xing.end()), vb.begin() + 300);
}

TEST(Exporter, CancelDeletesTheFileAndEmptyProjectFails) {
    auto a = asset("c.wav", 10 * 44100, [](int64_t i) { return sine(i); }, [](int64_t i) { return sine(i); });
    Exporter e;
    const auto r = e.run(layoutOf({{clip(a, 0)}}), {{}}, 0.0f, wav(), tmp("cancel.wav"), [](float f) { return f < 0.3f; });
    EXPECT_EQ(r.status, ExportResult::Status::Cancelled);
    EXPECT_EQ(std::fopen(tmp("cancel.wav").c_str(), "rb"), nullptr);
    EXPECT_EQ(e.run(Layout{}, {}, 0.0f, wav(), tmp("empty.wav"), nullptr).status, ExportResult::Status::Empty);
    auto bad = wav();
    bad.sampleRate = 22050;
    EXPECT_EQ(e.run(layoutOf({{clip(a, 0)}}), {{}}, 0.0f, bad, tmp("bad.wav"), nullptr).status, ExportResult::Status::InvalidOptions);
}
