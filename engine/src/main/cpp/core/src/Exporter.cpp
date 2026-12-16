#include "stanaudio/Exporter.h"

#include <samplerate.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <memory>

#include "stanaudio/Dsp.h"
#include "stanaudio/Limiter.h"
#include "stanaudio/Mixer.h"

namespace stanaudio {

namespace {

constexpr int kBlock = 4096;
constexpr float kNormalizeTarget = 0.89125094f;  // −1 dBFS
constexpr float kMp3Ceiling = 0.89125094f;       // −1 dBFS: headroom for MP3 decoding overshoot

/// Writes encoded output to a WAV writer or through LAME to an MP3 file.
class Sink {
public:
    virtual ~Sink() = default;
    virtual bool write(const float* interleaved, int frames) = 0;
    virtual bool finish() = 0;
    virtual void abort() = 0;
};

class WavSink : public Sink {
public:
    WavSink(int channels, WavWriter::Encoding encoding) : channels_(channels), encoding_(encoding) {}

    bool open(const std::string& path, int rate) { return writer_.open(path, rate, channels_, encoding_); }

    bool write(const float* in, int frames) override {
        const size_t n = static_cast<size_t>(frames) * static_cast<size_t>(channels_);
        switch (encoding_) {
            case WavWriter::Encoding::FLOAT32:
                return writer_.writeBytes(in, n * sizeof(float));
            case WavWriter::Encoding::PCM16: {
                pcm16_.resize(n);
                for (size_t i = 0; i < n; ++i) {
                    const float v = std::nearbyint(in[i] * 32768.0f + dither());
                    pcm16_[i] = static_cast<int16_t>(std::clamp(v, -32768.0f, 32767.0f));
                }
                return writer_.writeBytes(pcm16_.data(), n * 2);
            }
            case WavWriter::Encoding::PCM24: {
                bytes_.resize(n * 3);
                for (size_t i = 0; i < n; ++i) {
                    const double v = std::nearbyint(static_cast<double>(in[i]) * 8388608.0 + dither());
                    const auto s = static_cast<int32_t>(std::clamp(v, -8388608.0, 8388607.0));
                    bytes_[3 * i] = static_cast<uint8_t>(s);
                    bytes_[3 * i + 1] = static_cast<uint8_t>(s >> 8);
                    bytes_[3 * i + 2] = static_cast<uint8_t>(s >> 16);
                }
                return writer_.writeBytes(bytes_.data(), bytes_.size());
            }
        }
        return false;
    }

    bool finish() override { return writer_.finalize(); }
    void abort() override { writer_.close(); }

private:
    /// TPDF dither, ±1 LSB.
    float dither() {
        auto next = [this] {
            rng_ ^= rng_ << 13;
            rng_ ^= rng_ >> 17;
            rng_ ^= rng_ << 5;
            return static_cast<float>(rng_ >> 8) * (1.0f / 16777216.0f);
        };
        return next() - next();
    }

    int channels_;
    WavWriter::Encoding encoding_;
    WavWriter writer_;
    uint32_t rng_ = 0x2545F491u;
    std::vector<int16_t> pcm16_;
    std::vector<uint8_t> bytes_;
};

class Mp3Sink : public Sink {
public:
    bool open(const std::string& path, const Mp3Options& options) {
        file_ = std::fopen(path.c_str(), "w+b");
        return file_ != nullptr && encoder_.open(options);
    }

    bool write(const float* in, int frames) override {
        buffer_.clear();
        return encoder_.encode(in, frames, buffer_) && flushBuffer();
    }

    bool finish() override {
        buffer_.clear();
        bool ok = encoder_.finish(buffer_) && flushBuffer();
        ok = ok && std::fflush(file_) == 0;
        if (ok) encoder_.writeInfoTag(file_);
        ok = std::fclose(file_) == 0 && ok;
        file_ = nullptr;
        return ok;
    }

    void abort() override {
        if (file_ != nullptr) std::fclose(file_);
        file_ = nullptr;
    }

    ~Mp3Sink() override { abort(); }

private:
    bool flushBuffer() {
        return buffer_.empty() || std::fwrite(buffer_.data(), 1, buffer_.size(), file_) == buffer_.size();
    }

    FILE* file_ = nullptr;
    Mp3Encoder encoder_;
    std::vector<uint8_t> buffer_;
};

/// 44.1 kHz stereo → output rate, streaming (libsamplerate, sinc medium quality).
class Resampler {
public:
    explicit Resampler(int outRate) : ratio_(static_cast<double>(outRate) / 44100.0) {
        if (outRate != 44100) {
            int error = 0;
            state_ = src_new(SRC_SINC_MEDIUM_QUALITY, 2, &error);
        }
    }
    ~Resampler() {
        if (state_ != nullptr) src_delete(state_);
    }
    bool active() const { return state_ != nullptr; }
    bool ok() const { return ratio_ == 1.0 || state_ != nullptr; }

    /// Resamples `frames` stereo frames (or flushes when endOfInput); result in out().
    int process(const float* in, int frames, bool endOfInput) {
        const auto capacity = static_cast<long>(std::ceil(static_cast<double>(std::max(frames, kBlock)) * ratio_)) + 64;
        out_.resize(static_cast<size_t>(capacity) * 2);
        produced_ = 0;
        static const float kNone[2] = {0.0f, 0.0f};
        SRC_DATA d{};
        d.data_in = in != nullptr ? in : kNone;  // libsamplerate skips the flush when data_in is null
        d.input_frames = frames;
        d.src_ratio = ratio_;
        d.end_of_input = endOfInput ? 1 : 0;
        while (true) {
            if (static_cast<long>(out_.size() / 2) - produced_ < capacity) out_.resize(out_.size() + static_cast<size_t>(capacity) * 2);
            d.data_out = out_.data() + produced_ * 2;
            d.output_frames = capacity;
            if (src_process(state_, &d) != 0) return -1;
            produced_ += d.output_frames_gen;
            d.data_in += d.input_frames_used * 2;
            d.input_frames -= d.input_frames_used;
            if (d.input_frames > 0) continue;
            if (!endOfInput || d.output_frames_gen == 0) break;
        }
        return static_cast<int>(produced_);
    }
    const float* out() const { return out_.data(); }

private:
    double ratio_;
    SRC_STATE* state_ = nullptr;
    std::vector<float> out_;
    long produced_ = 0;
};

}  // namespace

ExportResult Exporter::run(const Layout& layout, const std::vector<TrackSettings>& tracks, float masterGainDb,
                           const ExportOptions& options, const std::string& path, const Progress& progress) {
    ExportResult result;
    if (layout.lengthFrames <= 0) {
        result.status = ExportResult::Status::Empty;
        return result;
    }
    const bool validRate = options.sampleRate == 44100 || options.sampleRate == 48000;
    const bool validChannels = options.channels == 1 || options.channels == 2;
    if (!validRate || !validChannels) {
        result.status = ExportResult::Status::InvalidOptions;
        return result;
    }

    Mixer mixer;
    for (int t = 0; t < Mixer::kMaxTracks; ++t) {
        if (t < static_cast<int>(tracks.size())) {
            mixer.setTrackParams(t, tracks[t].gainDb, tracks[t].pan, tracks[t].mute, tracks[t].solo);
        } else {
            mixer.setTrackParams(t, kSilenceDb, 0.0f, true, false);
        }
    }
    mixer.setMasterGain(masterGainDb);
    mixer.settleParameters();

    const int64_t total = layout.lengthFrames;
    const int passes = options.normalize ? 2 : 1;
    float lastReported = -1.0f;
    auto report = [&](int pass, int64_t done) {
        const float f = (static_cast<float>(pass) + static_cast<float>(done) / static_cast<float>(total)) / static_cast<float>(passes);
        if (f - lastReported < 0.005f && f < 1.0f) return true;
        lastReported = f;
        return !progress || progress(std::min(f, 1.0f));
    };

    std::vector<float> mix(static_cast<size_t>(kBlock) * 2);

    // Pass 1 (normalisation only): measure the mix peak.
    float peak = 0.0f;
    if (options.normalize) {
        for (int64_t pos = 0; pos < total; pos += kBlock) {
            const int n = static_cast<int>(std::min<int64_t>(kBlock, total - pos));
            mixer.render(layout, pos, mix.data(), n);
            for (int i = 0; i < 2 * n; ++i) peak = std::max(peak, std::fabs(mix[i]));
            if (!report(0, pos + n)) {
                result.status = ExportResult::Status::Cancelled;
                return result;
            }
        }
        mixer.settleParameters();
    }
    const float normGain = options.normalize && peak > 0.0f ? kNormalizeTarget / peak : 1.0f;

    // Output side.
    std::unique_ptr<Sink> sink;
    if (options.format == ExportOptions::Format::Wav) {
        auto wav = std::make_unique<WavSink>(options.channels, options.wavEncoding);
        if (!wav->open(path, options.sampleRate)) result.status = ExportResult::Status::IoError;
        sink = std::move(wav);
    } else {
        Mp3Options mp3 = options.mp3;
        mp3.sampleRate = options.sampleRate;
        mp3.channels = options.channels;
        auto mp3Sink = std::make_unique<Mp3Sink>();
        if (!mp3Sink->open(path, mp3)) result.status = ExportResult::Status::IoError;
        sink = std::move(mp3Sink);
    }
    auto fail = [&](ExportResult::Status status) {
        sink->abort();
        std::remove(path.c_str());
        result.status = status;
        return result;
    };
    if (result.status != ExportResult::Status::Ok) return fail(result.status);

    const float ceiling = options.format == ExportOptions::Format::Mp3 ? kMp3Ceiling
                          : options.wavEncoding == WavWriter::Encoding::FLOAT32 ? 1.0f
                                                                                : 32767.0f / 32768.0f;
    Resampler resampler(options.sampleRate);
    if (!resampler.ok()) return fail(ExportResult::Status::InvalidOptions);
    Limiter limiter(options.channels, ceiling, options.sampleRate);
    int64_t latencyLeft = limiter.latency();  // the limiter's first output frames are its delay: drop them
    std::vector<float> chan;
    std::vector<float> limited;
    float rawPeak = 0.0f;

    auto emit = [&](const float* stereo, int frames) -> bool {
        const float* data = stereo;
        if (options.channels == 1) {
            chan.resize(static_cast<size_t>(frames));
            for (int i = 0; i < frames; ++i) chan[i] = 0.5f * (stereo[2 * i] + stereo[2 * i + 1]);
            data = chan.data();
        }
        limited.resize(static_cast<size_t>(frames) * static_cast<size_t>(options.channels));
        limiter.process(data, limited.data(), frames);
        int skip = static_cast<int>(std::min<int64_t>(latencyLeft, frames));
        latencyLeft -= skip;
        const int count = frames - skip;
        result.frames += count;
        return count == 0 || sink->write(limited.data() + static_cast<size_t>(skip) * static_cast<size_t>(options.channels), count);
    };

    for (int64_t pos = 0; pos < total; pos += kBlock) {
        const int n = static_cast<int>(std::min<int64_t>(kBlock, total - pos));
        mixer.render(layout, pos, mix.data(), n);
        for (int i = 0; i < 2 * n; ++i) {
            rawPeak = std::max(rawPeak, std::fabs(mix[i]));
            mix[i] *= normGain;
        }
        bool ok;
        if (resampler.active()) {
            const int produced = resampler.process(mix.data(), n, false);
            ok = produced >= 0 && emit(resampler.out(), produced);
        } else {
            ok = emit(mix.data(), n);
        }
        if (!ok) return fail(ExportResult::Status::IoError);
        if (!report(passes - 1, pos + n)) return fail(ExportResult::Status::Cancelled);
    }
    if (resampler.active()) {
        const int produced = resampler.process(nullptr, 0, true);
        if (produced < 0 || !emit(resampler.out(), produced)) return fail(ExportResult::Status::IoError);
    }
    // Drain the limiter's look-ahead: its last `latency` outputs, minus any that are still start-up delay
    // (only when the whole output is shorter than the look-ahead).
    limited.resize(static_cast<size_t>(limiter.latency()) * static_cast<size_t>(options.channels));
    limiter.flush(limited.data());
    const int tail = limiter.latency() - static_cast<int>(latencyLeft);
    if (tail > 0) {
        const size_t offset = static_cast<size_t>(latencyLeft) * static_cast<size_t>(options.channels);
        if (!sink->write(limited.data() + offset, tail)) return fail(ExportResult::Status::IoError);
        result.frames += tail;
    }
    if (!sink->finish()) return fail(ExportResult::Status::IoError);

    result.limited = limiter.engaged();
    result.peakDb = gainToDb(rawPeak);
    if (progress) progress(1.0f);
    return result;
}

}  // namespace stanaudio
