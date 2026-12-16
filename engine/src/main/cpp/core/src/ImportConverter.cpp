#include "stanaudio/ImportConverter.h"

#include <samplerate.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>

namespace stanaudio {

namespace {
constexpr int64_t kChunkFrames = 4096;
constexpr float kInvSqrt2 = 0.70710678f;
}  // namespace

ImportConverter::ImportConverter() = default;

ImportConverter::~ImportConverter() {
    if (state_ == State::Open) abort();
    if (resampler_ != nullptr) src_delete(resampler_);
}

ImportConverter::Status ImportConverter::open(const ImportSource& source, const std::string& wavPath,
                                              const std::string& peaksPath, int64_t skipStartFrames,
                                              int64_t dropEndFrames, int64_t maxOutputFrames) {
    if (state_ != State::Closed) return Status::BadState;
    if (source.channels < 1 || source.channels > 32 || source.sampleRate < 1000 || source.sampleRate > 768000 ||
        bytesPerSample(source.format) == 0) {
        return Status::InvalidFormat;
    }
    source_ = source;
    frameBytes_ = bytesPerSample(source.format) * static_cast<size_t>(source.channels);
    lossless_ = source.format == SampleFormat::S16 && source.sampleRate == kProjectSampleRate &&
                source.channels <= 2;
    skipBytes_ = std::max<int64_t>(0, skipStartFrames) * static_cast<int64_t>(frameBytes_);
    holdBytes_ = static_cast<size_t>(std::max<int64_t>(0, dropEndFrames)) * frameBytes_;
    maxFrames_ = maxOutputFrames;
    wavPath_ = wavPath;
    peaksPath_ = peaksPath;
    peaks_ = PeaksBuilder(kProjectChannels);

    if (source.sampleRate != kProjectSampleRate) {
        int error = 0;
        resampler_ = src_new(SRC_SINC_MEDIUM_QUALITY, kProjectChannels, &error);
        if (resampler_ == nullptr) return Status::InvalidFormat;
        ratio_ = static_cast<double>(kProjectSampleRate) / source.sampleRate;
    }
    if (!wav_.open(wavPath, kProjectSampleRate, kProjectChannels, WavWriter::Encoding::PCM16)) {
        return Status::IoError;
    }
    state_ = State::Open;
    return Status::Ok;
}

ImportConverter::Status ImportConverter::write(const uint8_t* bytes, size_t size) {
    if (state_ != State::Open) return Status::BadState;
    if (skipBytes_ > 0) {
        const auto n = static_cast<size_t>(std::min<int64_t>(skipBytes_, static_cast<int64_t>(size)));
        bytes += n;
        size -= n;
        skipBytes_ -= static_cast<int64_t>(n);
    }
    if (size == 0) return Status::Ok;

    // Fast path: nothing carried over and nothing held back — process straight from the input.
    if (pending_.empty() && holdBytes_ == 0) {
        const size_t whole = size - size % frameBytes_;
        if (whole > 0) {
            const Status s = processFrames(bytes, static_cast<int64_t>(whole / frameBytes_));
            if (s != Status::Ok) return s;
        }
        pending_.assign(bytes + whole, bytes + size);
        return Status::Ok;
    }

    pending_.insert(pending_.end(), bytes, bytes + size);
    size_t usable = pending_.size() > holdBytes_ ? pending_.size() - holdBytes_ : 0;
    usable -= usable % frameBytes_;
    if (usable > 0) {
        const Status s = processFrames(pending_.data(), static_cast<int64_t>(usable / frameBytes_));
        if (s != Status::Ok) return s;
        pending_.erase(pending_.begin(), pending_.begin() + static_cast<std::ptrdiff_t>(usable));
    }
    return Status::Ok;
}

ImportConverter::Status ImportConverter::processFrames(const uint8_t* bytes, int64_t frames) {
    for (int64_t done = 0; done < frames; done += kChunkFrames) {
        const int64_t n = std::min(kChunkFrames, frames - done);
        const uint8_t* p = bytes + done * static_cast<int64_t>(frameBytes_);
        Status s;
        if (lossless_) {
            pcm16_.resize(static_cast<size_t>(n) * 2);
            if (source_.channels == 2) {
                std::memcpy(pcm16_.data(), p, static_cast<size_t>(n) * 4);
            } else {
                for (int64_t i = 0; i < n; ++i) {
                    int16_t v;
                    std::memcpy(&v, p + 2 * i, 2);
                    pcm16_[2 * i] = pcm16_[2 * i + 1] = v;
                }
            }
            s = emitPcm16(pcm16_.data(), n);
        } else {
            toStereoFloat(p, n);
            s = resampler_ != nullptr ? runResampler(stereo_.data(), n, false) : emitFloat(stereo_.data(), n);
        }
        if (s != Status::Ok) return s;
    }
    return Status::Ok;
}

void ImportConverter::toStereoFloat(const uint8_t* bytes, int64_t frames) {
    const int ch = source_.channels;
    const SampleFormat fmt = source_.format;
    const size_t bps = bytesPerSample(fmt);
    stereo_.resize(static_cast<size_t>(frames) * 2);
    for (int64_t f = 0; f < frames; ++f) {
        const uint8_t* frame = bytes + f * static_cast<int64_t>(frameBytes_);
        float l, r;
        if (ch == 1) {
            l = r = readSample(frame, fmt);
        } else if (ch == 2) {
            l = readSample(frame, fmt);
            r = readSample(frame + bps, fmt);
        } else if (ch == 6) {
            // 5.1 (FL FR FC LFE BL BR) → stereo, ITU-style, normalised to avoid clipping; LFE dropped.
            const float fl = readSample(frame, fmt), fr = readSample(frame + bps, fmt);
            const float fc = readSample(frame + 2 * bps, fmt);
            const float bl = readSample(frame + 4 * bps, fmt), br = readSample(frame + 5 * bps, fmt);
            constexpr float norm = 1.0f / (1.0f + 2.0f * kInvSqrt2);
            l = (fl + kInvSqrt2 * fc + kInvSqrt2 * bl) * norm;
            r = (fr + kInvSqrt2 * fc + kInvSqrt2 * br) * norm;
        } else {
            // Other layouts: average even channels to the left, odd channels to the right.
            float sum[2] = {0.0f, 0.0f};
            int count[2] = {0, 0};
            for (int c = 0; c < ch; ++c) {
                sum[c & 1] += readSample(frame + static_cast<size_t>(c) * bps, fmt);
                ++count[c & 1];
            }
            l = sum[0] / static_cast<float>(count[0]);
            r = sum[1] / static_cast<float>(count[1]);
        }
        stereo_[2 * f] = l;
        stereo_[2 * f + 1] = r;
    }
}

ImportConverter::Status ImportConverter::runResampler(const float* in, int64_t frames, bool endOfInput) {
    const auto capacity = static_cast<int64_t>(std::ceil(static_cast<double>(std::max<int64_t>(frames, kChunkFrames)) * ratio_)) + 64;
    resampled_.resize(static_cast<size_t>(capacity) * 2);
    SRC_DATA data{};
    data.data_in = in;
    data.input_frames = static_cast<long>(frames);
    data.src_ratio = ratio_;
    data.end_of_input = endOfInput ? 1 : 0;
    while (true) {
        data.data_out = resampled_.data();
        data.output_frames = static_cast<long>(capacity);
        if (src_process(resampler_, &data) != 0) return Status::InvalidFormat;
        if (data.output_frames_gen > 0) {
            const Status s = emitFloat(resampled_.data(), data.output_frames_gen);
            if (s != Status::Ok) return s;
        }
        data.data_in += data.input_frames_used * 2;
        data.input_frames -= data.input_frames_used;
        if (data.input_frames > 0) continue;
        if (!endOfInput || data.output_frames_gen == 0) return Status::Ok;
    }
}

float ImportConverter::ditherNoise() {
    // xorshift32 → uniform [0, 1)
    rng_ ^= rng_ << 13;
    rng_ ^= rng_ >> 17;
    rng_ ^= rng_ << 5;
    return static_cast<float>(rng_ >> 8) * (1.0f / 16777216.0f);
}

ImportConverter::Status ImportConverter::emitFloat(const float* stereo, int64_t frames) {
    pcm16_.resize(static_cast<size_t>(frames) * 2);
    for (int64_t i = 0; i < frames * 2; ++i) {
        // TPDF dither: difference of two uniform variables, ±1 LSB.
        const float noise = ditherNoise() - ditherNoise();
        const float v = std::nearbyint(stereo[i] * 32768.0f + noise);
        pcm16_[static_cast<size_t>(i)] = static_cast<int16_t>(std::clamp(v, -32768.0f, 32767.0f));
    }
    return emitPcm16(pcm16_.data(), frames);
}

ImportConverter::Status ImportConverter::emitPcm16(const int16_t* stereo, int64_t frames) {
    if (maxFrames_ > 0 && framesOut_ + frames > maxFrames_) return Status::TooLong;
    if (!wav_.writePcm16(stereo, frames)) return Status::IoError;
    peaks_.add(stereo, frames);
    framesOut_ += frames;
    return Status::Ok;
}

ImportConverter::Status ImportConverter::finish() {
    if (state_ != State::Open) return Status::BadState;
    // Remaining pending bytes are either a partial frame or the held-back codec padding: drop them.
    pending_.clear();
    if (resampler_ != nullptr) {
        // libsamplerate skips the end-of-input flush when data_in is null, so pass a real pointer.
        static const float kNoInput[2] = {0.0f, 0.0f};
        const Status s = runResampler(kNoInput, 0, true);
        if (s != Status::Ok) return s;
    }
    if (!wav_.finalize()) return Status::IoError;
    if (!peaks_.write(peaksPath_, kProjectSampleRate)) return Status::IoError;
    state_ = State::Finished;
    return Status::Ok;
}

void ImportConverter::abort() {
    wav_.close();
    if (!wavPath_.empty()) std::remove(wavPath_.c_str());
    if (!peaksPath_.empty()) std::remove(peaksPath_.c_str());
    state_ = State::Finished;
}

}  // namespace stanaudio
