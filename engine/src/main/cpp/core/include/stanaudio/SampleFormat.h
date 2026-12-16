#pragma once

#include <cstddef>
#include <cstdint>

namespace stanaudio {

/// Interleaved PCM sample encodings accepted by the import pipeline (little-endian).
enum class SampleFormat : int32_t {
    U8 = 0,   // unsigned 8-bit (WAV)
    S16 = 1,  // signed 16-bit
    S24 = 2,  // signed 24-bit packed in 3 bytes
    S32 = 3,  // signed 32-bit
    F32 = 4,  // 32-bit float
    F64 = 5,  // 64-bit float
};

inline constexpr size_t bytesPerSample(SampleFormat format) {
    switch (format) {
        case SampleFormat::U8: return 1;
        case SampleFormat::S16: return 2;
        case SampleFormat::S24: return 3;
        case SampleFormat::S32: return 4;
        case SampleFormat::F32: return 4;
        case SampleFormat::F64: return 8;
    }
    return 0;
}

/// Reads one sample at `p` and returns it as float in [-1, 1).
inline float readSample(const uint8_t* p, SampleFormat format) {
    switch (format) {
        case SampleFormat::U8:
            return (static_cast<float>(p[0]) - 128.0f) / 128.0f;
        case SampleFormat::S16: {
            const auto v = static_cast<int16_t>(static_cast<uint16_t>(p[0] | (p[1] << 8)));
            return static_cast<float>(v) / 32768.0f;
        }
        case SampleFormat::S24: {
            int32_t v = p[0] | (p[1] << 8) | (p[2] << 16);
            if (v & 0x800000) v |= ~0xFFFFFF;  // sign-extend
            return static_cast<float>(v) / 8388608.0f;
        }
        case SampleFormat::S32: {
            const auto v = static_cast<int32_t>(static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8) |
                                                (static_cast<uint32_t>(p[2]) << 16) |
                                                (static_cast<uint32_t>(p[3]) << 24));
            return static_cast<float>(static_cast<double>(v) / 2147483648.0);
        }
        case SampleFormat::F32: {
            float v;
            __builtin_memcpy(&v, p, sizeof v);
            return v;
        }
        case SampleFormat::F64: {
            double v;
            __builtin_memcpy(&v, p, sizeof v);
            return static_cast<float>(v);
        }
    }
    return 0.0f;
}

}  // namespace stanaudio
