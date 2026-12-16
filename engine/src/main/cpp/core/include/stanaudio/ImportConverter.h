#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "stanaudio/Peaks.h"
#include "stanaudio/SampleFormat.h"
#include "stanaudio/WavWriter.h"

struct SRC_STATE_tag;

namespace stanaudio {

/// Project audio format (TRD 5.1).
inline constexpr int kProjectSampleRate = 44100;
inline constexpr int kProjectChannels = 2;

/// Description of the decoded PCM stream fed into the converter.
struct ImportSource {
    int sampleRate = kProjectSampleRate;
    int channels = 2;
    SampleFormat format = SampleFormat::S16;
};

/**
 * Converts decoded PCM of any rate / channel count / sample format into the project format
 * (WAV, 16-bit, 44.1 kHz, stereo) and builds the waveform peaks file (TRD 5.2).
 *
 * Input bytes may arrive in chunks of any size (partial frames are carried over).
 * 16-bit 44.1 kHz mono/stereo input is copied bit-exactly; everything else is converted in
 * float (channel mapping → libsamplerate → TPDF dither to 16 bit).
 */
class ImportConverter {
public:
    enum class Status : int32_t { Ok = 0, IoError = 1, TooLong = 2, BadState = 3, InvalidFormat = 4 };

    ImportConverter();
    ~ImportConverter();
    ImportConverter(const ImportConverter&) = delete;
    ImportConverter& operator=(const ImportConverter&) = delete;

    /**
     * @param skipStartFrames source frames dropped at the beginning (codec encoder delay)
     * @param dropEndFrames   source frames dropped at the end (codec padding)
     * @param maxOutputFrames output longer than this fails with TooLong (0 = unlimited)
     */
    Status open(const ImportSource& source, const std::string& wavPath, const std::string& peaksPath,
                int64_t skipStartFrames = 0, int64_t dropEndFrames = 0, int64_t maxOutputFrames = 0);
    Status write(const uint8_t* bytes, size_t size);
    Status finish();
    /// Closes and deletes the output files.
    void abort();

    int64_t framesWritten() const { return framesOut_; }
    bool lossless() const { return lossless_; }

private:
    Status processFrames(const uint8_t* bytes, int64_t frames);
    Status runResampler(const float* in, int64_t frames, bool endOfInput);
    Status emitFloat(const float* stereo, int64_t frames);
    Status emitPcm16(const int16_t* stereo, int64_t frames);
    void toStereoFloat(const uint8_t* bytes, int64_t frames);
    float ditherNoise();

    enum class State { Closed, Open, Finished };
    State state_ = State::Closed;
    ImportSource source_;
    size_t frameBytes_ = 0;
    bool lossless_ = false;
    std::string wavPath_;
    std::string peaksPath_;
    WavWriter wav_;
    PeaksBuilder peaks_;
    SRC_STATE_tag* resampler_ = nullptr;
    double ratio_ = 1.0;
    int64_t skipBytes_ = 0;
    size_t holdBytes_ = 0;
    int64_t maxFrames_ = 0;
    int64_t framesOut_ = 0;
    uint32_t rng_ = 0x9E3779B9u;
    std::vector<uint8_t> pending_;
    std::vector<float> stereo_;
    std::vector<float> resampled_;
    std::vector<int16_t> pcm16_;
};

}  // namespace stanaudio
