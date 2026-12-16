#pragma once

#include <cstdint>
#include <cstdio>
#include <string>

namespace stanaudio {

/// Streams interleaved PCM into a canonical RIFF/WAVE file (44-byte header).
/// Sizes in the header are patched by finalize().
class WavWriter {
public:
    enum class Encoding { PCM16, PCM24, FLOAT32 };

    WavWriter() = default;
    ~WavWriter();
    WavWriter(const WavWriter&) = delete;
    WavWriter& operator=(const WavWriter&) = delete;

    bool open(const std::string& path, int sampleRate, int channels, Encoding encoding);
    /// Writes raw interleaved sample bytes already in the target encoding.
    bool writeBytes(const void* data, size_t bytes);
    bool writePcm16(const int16_t* interleaved, int64_t frames);
    /// Patches the header and closes the file.
    bool finalize();
    /// Closes the file without finalising (the caller deletes it).
    void close();

    int64_t dataBytes() const { return dataBytes_; }

private:
    bool writeHeader();

    FILE* file_ = nullptr;
    int sampleRate_ = 0;
    int channels_ = 0;
    Encoding encoding_ = Encoding::PCM16;
    int64_t dataBytes_ = 0;
};

}  // namespace stanaudio
