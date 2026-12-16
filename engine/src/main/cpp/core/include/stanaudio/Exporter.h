#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

#include "stanaudio/Layout.h"
#include "stanaudio/Mp3Encoder.h"
#include "stanaudio/WavWriter.h"

namespace stanaudio {

struct TrackSettings {
    float gainDb = 0.0f;
    float pan = 0.0f;
    bool mute = false;
    bool solo = false;
};

/// Export options (TRD FR-X2, FR-X2a). Defaults are the "standard parameters" for MP3.
struct ExportOptions {
    enum class Format { Wav, Mp3 };
    Format format = Format::Mp3;
    int sampleRate = 44100;  // 44100 or 48000
    int channels = 2;        // 2 or 1
    WavWriter::Encoding wavEncoding = WavWriter::Encoding::PCM16;
    Mp3Options mp3;          // bitrate / VBR / title; sampleRate and channels are taken from above
    bool normalize = false;  // peak-normalise to −1 dBFS
};

struct ExportResult {
    enum class Status : int32_t { Ok = 0, IoError = 1, Cancelled = 2, Empty = 3, InvalidOptions = 4 };
    Status status = Status::Ok;
    int64_t frames = 0;      // frames written, at the output sample rate
    bool limited = false;    // the limiter had to act (FR-X4: tell the user)
    float peakDb = -96.0f;   // mix peak before normalisation and limiting
};

/**
 * Offline mixdown of the project into a WAV or MP3 file (TRD 5.5), with the same Mixer as playback.
 * Chain: mix (44.1 kHz) → normalise → resample → mono → limiter (0 dBFS, MP3 −1 dBFS) → dither → encode.
 * Rendering is much faster than real time; [progress] gets 0…1 and can cancel by returning false.
 */
class Exporter {
public:
    using Progress = std::function<bool(float)>;

    ExportResult run(const Layout& layout, const std::vector<TrackSettings>& tracks, float masterGainDb,
                     const ExportOptions& options, const std::string& path, const Progress& progress);
};

}  // namespace stanaudio
