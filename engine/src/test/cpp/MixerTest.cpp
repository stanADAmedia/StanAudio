#include <gtest/gtest.h>

#include <algorithm>

#include <atomic>
#include <cmath>
#include <functional>
#include <random>
#include <string>
#include <thread>
#include <vector>

#include "stanaudio/Dsp.h"
#include "stanaudio/Mixer.h"
#include "stanaudio/SnapshotExchange.h"
#include "stanaudio/Transport.h"
#include "stanaudio/WavWriter.h"

using namespace stanaudio;

namespace {

std::string tmp(const std::string& name) { return testing::TempDir() + "/" + name; }

/// Writes a project-format asset; left = value(i), right = -value(i).
std::shared_ptr<const MappedAsset> makeAsset(const std::string& name, int64_t frames,
                                             const std::function<int16_t(int64_t)>& value) {
    std::vector<int16_t> pcm(static_cast<size_t>(frames) * 2);
    for (int64_t i = 0; i < frames; ++i) {
        pcm[2 * i] = value(i);
        pcm[2 * i + 1] = static_cast<int16_t>(-value(i));
    }
    WavWriter w;
    EXPECT_TRUE(w.open(tmp(name), 44100, 2, WavWriter::Encoding::PCM16));
    EXPECT_TRUE(w.writePcm16(pcm.data(), frames));
    EXPECT_TRUE(w.finalize());
    auto asset = MappedAsset::open(tmp(name));
    EXPECT_NE(asset, nullptr);
    return asset;
}

std::shared_ptr<const MappedAsset> constant(const std::string& name, int64_t frames, int16_t v) {
    return makeAsset(name, frames, [v](int64_t) { return v; });
}

ClipLayout clip(std::shared_ptr<const MappedAsset> asset, int64_t start, int64_t offset = 0, int64_t length = -1) {
    ClipLayout c;
    c.length = length >= 0 ? length : asset->frames() - offset;
    c.asset = std::move(asset);
    c.start = start;
    c.sourceOffset = offset;
    return c;
}

Layout layoutOf(std::vector<std::vector<ClipLayout>> tracks) {
    Layout l;
    for (auto& clips : tracks) l.tracks.push_back(TrackLayout{std::move(clips)});
    finalizeLayout(l);
    return l;
}

std::vector<float> render(Mixer& m, const Layout& l, int64_t pos, int frames) {
    std::vector<float> out(static_cast<size_t>(frames) * 2, 123.0f);
    m.render(l, pos, out.data(), frames);
    return out;
}

constexpr float k8192 = 8192.0f / 32768.0f;  // 0.25

}  // namespace

TEST(MappedAsset, OpensProjectWavAndRejectsOthers) {
    auto a = makeAsset("ramp.wav", 1000, [](int64_t i) { return static_cast<int16_t>(i); });
    ASSERT_NE(a, nullptr);
    EXPECT_EQ(a->frames(), 1000);
    EXPECT_EQ(a->samples()[2 * 999], 999);
    EXPECT_EQ(a->samples()[2 * 999 + 1], -999);
    EXPECT_EQ(MappedAsset::open(tmp("missing.wav")), nullptr);

    WavWriter mono;  // wrong channel count
    ASSERT_TRUE(mono.open(tmp("mono.wav"), 44100, 1, WavWriter::Encoding::PCM16));
    int16_t s[4] = {1, 2, 3, 4};
    mono.writePcm16(s, 4);
    mono.finalize();
    EXPECT_EQ(MappedAsset::open(tmp("mono.wav")), nullptr);
}

TEST(Mixer, UnityPlaybackIsExact) {
    auto a = makeAsset("exact.wav", 5000, [](int64_t i) { return static_cast<int16_t>((i * 37) % 30000 - 15000); });
    Mixer m;
    const auto out = render(m, layoutOf({{clip(a, 100)}}), 0, 6000);
    for (int i = 0; i < 6000; ++i) {
        const float expected = i < 100 || i >= 5100 ? 0.0f : static_cast<float>(a->samples()[2 * (i - 100)]) / 32768.0f;
        ASSERT_EQ(out[2 * i], expected) << i;
        ASSERT_EQ(out[2 * i + 1], -expected) << i;
    }
}

TEST(Mixer, BlockSizeDoesNotChangeResult) {
    auto a = makeAsset("blocks.wav", 20000, [](int64_t i) { return static_cast<int16_t>(10000 * std::sin(i * 0.01)); });
    auto b = constant("blocks_b.wav", 7000, 3000);
    ClipLayout ca = clip(a, 50, 1000, 15000);
    ca.fadeIn = 2000;
    ca.fadeOut = 3000;
    ca.gain = dbToGain(-3.0f);
    const Layout l = layoutOf({{ca, clip(b, 9000)}, {clip(b, 4000)}});

    Mixer whole;
    whole.setTrackParams(0, -6.0f, 0.3f, false, false);
    const auto expected = render(whole, l, 0, 20000);

    Mixer pieces;
    pieces.setTrackParams(0, -6.0f, 0.3f, false, false);
    std::mt19937 rng(1);
    std::vector<float> got;
    for (int64_t pos = 0; pos < 20000;) {
        const int n = std::min<int>(20000 - static_cast<int>(pos), 1 + static_cast<int>(rng() % 700));
        const auto part = render(pieces, l, pos, n);
        got.insert(got.end(), part.begin(), part.end());
        pos += n;
    }
    ASSERT_EQ(got.size(), expected.size());
    for (size_t i = 0; i < got.size(); ++i) ASSERT_FLOAT_EQ(got[i], expected[i]) << i;
}

TEST(Mixer, OverlappingClipsAndTracksAreSummed) {
    auto a = constant("sum_a.wav", 1000, 8192);
    Mixer m;
    const auto out = render(m, layoutOf({{clip(a, 0), clip(a, 500)}, {clip(a, 0)}}), 0, 1500);
    EXPECT_FLOAT_EQ(out[2 * 100], 2 * k8192);   // track 0 clip 1 + track 1
    EXPECT_FLOAT_EQ(out[2 * 700], 3 * k8192);   // both clips on track 0 + track 1
    EXPECT_FLOAT_EQ(out[2 * 1200], k8192);      // only the second clip
    EXPECT_FLOAT_EQ(out[2 * 1200 + 1], -k8192);
}

TEST(Mixer, MuteSoloAndGains) {
    auto a = constant("ms.wav", 100000, 8192);
    const Layout l = layoutOf({{clip(a, 0)}, {clip(a, 0)}, {clip(a, 0)}});
    Mixer m;
    m.setTrackParams(0, -6.0f, 0.0f, false, false);
    m.setTrackParams(1, 0.0f, 0.0f, true, false);  // muted
    m.setTrackParams(2, 0.0f, 0.0f, false, false);
    m.setMasterGain(6.0f);
    m.settleParameters();
    auto out = render(m, l, 0, 64);
    EXPECT_NEAR(out[0], (dbToGain(-6.0f) + 1.0f) * k8192 * dbToGain(6.0f), 1e-6f);

    // Solo on track 2: only track 2 is heard, even though track 0 is not muted.
    m.setTrackParams(2, 0.0f, 0.0f, false, true);
    m.settleParameters();
    out = render(m, l, 0, 64);
    EXPECT_NEAR(out[0], k8192 * dbToGain(6.0f), 1e-6f);

    // A muted soloed track is silent.
    m.setTrackParams(2, 0.0f, 0.0f, true, true);
    m.settleParameters();
    out = render(m, l, 0, 64);
    EXPECT_FLOAT_EQ(out[0], 0.0f);
}

TEST(Mixer, GainChangesAreSmoothedWithoutJumps) {
    auto a = constant("smooth.wav", 100000, 16384);
    const Layout l = layoutOf({{clip(a, 0)}});
    Mixer m;
    render(m, l, 0, 512);
    m.setTrackParams(0, kSilenceDb, 0.0f, false, false);  // to silence
    const auto out = render(m, l, 512, 4410);              // 100 ms
    float maxStep = 0.0f;
    for (int i = 1; i < 4410; ++i) maxStep = std::fmax(maxStep, std::fabs(out[2 * i] - out[2 * (i - 1)]));
    EXPECT_LT(maxStep, 0.01f);                // no click
    EXPECT_GT(out[0], 0.45f);                 // starts near the old level…
    EXPECT_LT(std::fabs(out[2 * 1764]), 0.01f);  // …and is ~silent within 40 ms
}

TEST(Mixer, BalanceKeepsCentreAtUnity) {
    auto a = constant("pan.wav", 10000, 8192);
    const Layout l = layoutOf({{clip(a, 0)}});
    Mixer m;
    m.setTrackParams(0, 0.0f, -1.0f, false, false);  // hard left
    m.settleParameters();
    auto out = render(m, l, 0, 16);
    EXPECT_FLOAT_EQ(out[0], k8192);
    EXPECT_NEAR(out[1], 0.0f, 1e-7f);
    m.setTrackParams(0, 0.0f, 0.0f, false, false);  // centre
    m.settleParameters();
    out = render(m, l, 0, 16);
    EXPECT_FLOAT_EQ(out[0], k8192);
    EXPECT_FLOAT_EQ(out[1], -k8192);
}

TEST(Mixer, FadeCurvesAndClipGain) {
    auto a = constant("fade.wav", 10000, 16384);
    for (FadeCurve curve : {FadeCurve::Linear, FadeCurve::Logarithmic, FadeCurve::SCurve}) {
        ClipLayout c = clip(a, 0);
        c.fadeIn = 1000;
        c.fadeOut = 1000;
        c.fadeInCurve = c.fadeOutCurve = curve;
        c.gain = 0.5f;
        Mixer m;
        const auto out = render(m, layoutOf({{c}}), 0, 10000);
        EXPECT_FLOAT_EQ(out[0], 0.0f);                                    // fade-in starts silent
        EXPECT_NEAR(out[2 * 500], 0.25f * fadeGain(curve, 0.5f), 1e-6f);  // middle of the fade
        EXPECT_FLOAT_EQ(out[2 * 5000], 0.25f);                            // full level × clip gain
        EXPECT_FLOAT_EQ(out[2 * 9999], 0.0f);                             // fade-out ends silent
        float prev = -1.0f;
        for (int i = 0; i < 1000; ++i) {
            EXPECT_GE(out[2 * i], prev);  // monotonic
            prev = out[2 * i];
        }
    }
    EXPECT_NEAR(fadeGain(FadeCurve::Logarithmic, 0.5f), (std::pow(10.0f, -1.5f) - 0.001f) / 0.999f, 1e-6f);
    EXPECT_NEAR(fadeGain(FadeCurve::SCurve, 0.25f), 0.5f - 0.5f * std::cos(3.14159265f / 4), 1e-6f);
}

TEST(Mixer, CrossfadeIsEqualPower) {
    auto a = constant("xa.wav", 2000, 16384);
    ClipLayout first = clip(a, 0);
    ClipLayout second = clip(a, 1500);  // overlaps the first by 500 frames
    first.crossfadeOut = 500;
    second.crossfadeIn = 500;
    Mixer m;
    // Render each clip alone, then check sin² + cos² = 1 at every frame of the overlap.
    const auto onlyFirst = render(m, layoutOf({{first}}), 0, 3500);
    const auto onlySecond = render(m, layoutOf({{second}}), 0, 3500);
    for (int f = 1500; f < 2000; ++f) {
        const float g1 = onlyFirst[2 * f] / 0.5f, g2 = onlySecond[2 * f] / 0.5f;
        ASSERT_NEAR(g1 * g1 + g2 * g2, 1.0f, 1e-5f) << f;
    }
    EXPECT_FLOAT_EQ(onlySecond[2 * 1500], 0.0f);  // the new clip starts silent
    EXPECT_NEAR(onlyFirst[2 * 1500], 0.5f, 1e-6f); // the old one at full level
    EXPECT_NEAR(onlyFirst[2 * 1999], 0.5f * std::sin(1.5707963f / 500), 1e-6f);
    EXPECT_FLOAT_EQ(onlyFirst[2 * 1400], 0.5f);    // before the overlap: untouched
    EXPECT_FLOAT_EQ(onlySecond[2 * 2100], 0.5f);   // after it: untouched
}

TEST(Mixer, MicroFadesOnlyOnCutEdges) {
    auto a = constant("micro.wav", 10000, 16384);
    Mixer m;
    // Whole asset: no micro fades.
    auto out = render(m, layoutOf({{clip(a, 0)}}), 0, 10000);
    EXPECT_FLOAT_EQ(out[0], 0.5f);
    EXPECT_FLOAT_EQ(out[2 * 9999], 0.5f);
    // Trimmed on both sides: starts and ends at silence, full level after 3 ms.
    out = render(m, layoutOf({{clip(a, 0, 1000, 5000)}}), 0, 5000);
    EXPECT_FLOAT_EQ(out[0], 0.0f);
    EXPECT_FLOAT_EQ(out[2 * 4999], 0.0f);
    EXPECT_FLOAT_EQ(out[2 * kMicroFadeFrames], 0.5f);
    EXPECT_FLOAT_EQ(out[2 * (4999 - kMicroFadeFrames)], 0.5f);
}

TEST(Mixer, MetersReportAndReset) {
    auto a = constant("meter.wav", 10000, 16384);
    Mixer m;
    render(m, layoutOf({{clip(a, 0)}}), 0, 512);
    EXPECT_FLOAT_EQ(m.takeTrackPeak(0), 0.5f);
    EXPECT_FLOAT_EQ(m.takeTrackPeak(0), 0.0f);
    EXPECT_FLOAT_EQ(m.takeMasterPeak(), 0.5f);
    EXPECT_FLOAT_EQ(m.takeTrackPeak(1), 0.0f);
}

TEST(Transport, PlaysPausesSeeksAndStopsAtEnd) {
    auto a = constant("transport.wav", 4410, 16384);
    Transport t;
    t.setLayout(std::make_unique<Layout>(layoutOf({{clip(a, 0)}})));
    std::vector<float> out(2 * 1024);

    t.process(out.data(), 1024);  // stopped: silence, position unchanged
    EXPECT_FLOAT_EQ(out[2 * 500], 0.0f);
    EXPECT_EQ(t.position(), 0);

    t.play();
    t.process(out.data(), 1024);
    EXPECT_FLOAT_EQ(out[0], 0.0f);                                  // declick ramp starts at 0
    EXPECT_FLOAT_EQ(out[2 * 500], 0.5f);                            // full level afterwards
    EXPECT_EQ(t.position(), 1024);
    EXPECT_TRUE(t.isPlaying());

    t.pause(900);  // the UI heard up to frame 900
    t.process(out.data(), 1024);
    EXPECT_GT(out[0], 0.4f);                                        // fades out…
    EXPECT_FLOAT_EQ(out[2 * Transport::kDeclickFrames], 0.0f);      // …to silence
    EXPECT_FALSE(t.isPlaying());
    EXPECT_EQ(t.position(), 900);

    t.seek(4000);
    t.play();
    t.process(out.data(), 1024);  // reaches the end (4410) inside this block
    EXPECT_FALSE(t.isPlaying());
    EXPECT_EQ(t.position(), 4410);
    EXPECT_FLOAT_EQ(out[2 * 600], 0.0f);  // past the end: silence
}

TEST(Transport, StopSeeksToStartWithoutPlayingIt) {
    auto a = makeAsset("stopseek.wav", 10000, [](int64_t i) { return static_cast<int16_t>(i); });
    Transport t;
    t.setLayout(std::make_unique<Layout>(layoutOf({{clip(a, 0)}})));
    std::vector<float> out(2 * 512);
    t.play();
    t.process(out.data(), 512);
    t.process(out.data(), 512);  // now at 1024
    t.pause();
    t.seek(0);                   // "Stop" = pause + back to the start
    t.process(out.data(), 512);
    EXPECT_GT(out[0], 1000.0f / 32768.0f);  // the fade-out continues from 1024, not from 0
    EXPECT_FALSE(t.isPlaying());
    EXPECT_EQ(t.position(), 0);
}

TEST(Transport, StopNowFinishesAPendingPause) {
    auto a = constant("stopnow.wav", 4410, 16384);
    Transport t;
    t.setLayout(std::make_unique<Layout>(layoutOf({{clip(a, 0)}})));
    std::vector<float> out(2 * 256);
    t.play();
    t.process(out.data(), 256);
    t.pause(100);  // no more process() calls will come (stream closed)
    t.stopNow();
    EXPECT_FALSE(t.isPlaying());
    EXPECT_EQ(t.position(), 100);
}

TEST(Transport, SeekWhilePlayingTakesEffectNextBlock) {
    auto a = makeAsset("seek.wav", 10000, [](int64_t i) { return static_cast<int16_t>(i); });
    Transport t;
    t.setLayout(std::make_unique<Layout>(layoutOf({{clip(a, 0)}})));
    std::vector<float> out(2 * 512);
    t.play();
    t.process(out.data(), 512);
    t.seek(5000);
    t.process(out.data(), 512);
    EXPECT_FLOAT_EQ(out[0], 5000.0f / 32768.0f);
    EXPECT_EQ(t.position(), 5512);
}

TEST(SnapshotExchange, DeliversNewestAndFreesOnProducerThread) {
    static std::atomic<int> alive{0};
    struct Counted {
        int value;
        explicit Counted(int v) : value(v) { ++alive; }
        ~Counted() { --alive; }
    };
    {
        SnapshotExchange<Counted> ex;
        EXPECT_EQ(ex.acquire(), nullptr);
        ex.publish(std::make_unique<Counted>(1));
        ex.publish(std::make_unique<Counted>(2));  // replaces the untaken 1
        EXPECT_EQ(alive.load(), 1);
        EXPECT_EQ(ex.acquire()->value, 2);
        ex.publish(std::make_unique<Counted>(3));
        EXPECT_EQ(ex.acquire()->value, 3);          // 2 goes to the trash…
        EXPECT_EQ(alive.load(), 2);
        ex.publish(std::make_unique<Counted>(4));   // …and is freed here, on the producer
        EXPECT_EQ(alive.load(), 2);                 // 3 (current) + 4 (pending)
        EXPECT_EQ(ex.acquire()->value, 4);
    }
    EXPECT_EQ(alive.load(), 0);
}

TEST(SnapshotExchange, ConcurrentStress) {
    SnapshotExchange<std::vector<int>> ex;
    std::atomic<bool> done{false};
    std::thread audio([&] {
        int last = -1;
        while (!done.load()) {
            if (const auto* v = ex.acquire()) {
                ASSERT_EQ(v->size(), 64u);
                ASSERT_GE((*v)[0], last);  // never goes back
                last = (*v)[0];
                for (int x : *v) ASSERT_EQ(x, last);
            }
        }
    });
    for (int i = 0; i < 20000; ++i) ex.publish(std::make_unique<std::vector<int>>(64, i));
    done = true;
    audio.join();
}
