#include <gtest/gtest.h>

#include "stanaudio/Dsp.h"

using namespace stanaudio;

TEST(Dsp, DbToGainKnownValues) {
    EXPECT_FLOAT_EQ(dbToGain(0.0f), 1.0f);
    EXPECT_NEAR(dbToGain(6.0f), 1.9953f, 1e-4f);
    EXPECT_NEAR(dbToGain(-6.0f), 0.5012f, 1e-4f);
    EXPECT_FLOAT_EQ(dbToGain(kSilenceDb), 0.0f);
    EXPECT_FLOAT_EQ(dbToGain(-200.0f), 0.0f);
}

TEST(Dsp, GainToDbRoundTrip) {
    for (float db : {-60.0f, -12.0f, -0.5f, 0.0f, 3.0f, 12.0f}) {
        EXPECT_NEAR(gainToDb(dbToGain(db)), db, 1e-3f);
    }
    EXPECT_FLOAT_EQ(gainToDb(0.0f), kSilenceDb);
}

TEST(Dsp, PanIsConstantPower) {
    for (float pan = -1.0f; pan <= 1.0f; pan += 0.1f) {
        const PanGains g = panGains(pan);
        EXPECT_NEAR(g.left * g.left + g.right * g.right, 1.0f, 1e-5f) << "pan=" << pan;
    }
}

TEST(Dsp, PanExtremesAndCentre) {
    EXPECT_NEAR(panGains(-1.0f).right, 0.0f, 1e-6f);
    EXPECT_NEAR(panGains(1.0f).left, 0.0f, 1e-6f);
    const PanGains c = panGains(0.0f);
    EXPECT_NEAR(gainToDb(c.left), -3.01f, 0.01f);
    EXPECT_NEAR(c.left, c.right, 1e-6f);
    // Out-of-range input is clamped.
    EXPECT_NEAR(panGains(-5.0f).left, 1.0f, 1e-6f);
}

TEST(Dsp, SineOscillatorPeriod) {
    SineOscillator osc(441.0f, 44100.0f);  // exactly 100 samples per period
    EXPECT_NEAR(osc.next(), 0.0f, 1e-6f);
    for (int i = 1; i < 25; ++i) osc.next();
    EXPECT_NEAR(osc.next(), 1.0f, 1e-4f);  // quarter period
    for (int i = 26; i < 100; ++i) osc.next();
    EXPECT_NEAR(osc.next(), 0.0f, 1e-3f);  // full period
}
