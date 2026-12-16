#include "stanaudio/WavWriter.h"

#include <cstring>

namespace stanaudio {

namespace {

void putU16(uint8_t* p, uint16_t v) {
    p[0] = static_cast<uint8_t>(v);
    p[1] = static_cast<uint8_t>(v >> 8);
}

void putU32(uint8_t* p, uint32_t v) {
    for (int i = 0; i < 4; ++i) p[i] = static_cast<uint8_t>(v >> (8 * i));
}

int bytesPerSample(WavWriter::Encoding e) {
    switch (e) {
        case WavWriter::Encoding::PCM16: return 2;
        case WavWriter::Encoding::PCM24: return 3;
        case WavWriter::Encoding::FLOAT32: return 4;
    }
    return 2;
}

}  // namespace

WavWriter::~WavWriter() { close(); }

bool WavWriter::open(const std::string& path, int sampleRate, int channels, Encoding encoding) {
    close();
    file_ = std::fopen(path.c_str(), "wb");
    if (file_ == nullptr) return false;
    sampleRate_ = sampleRate;
    channels_ = channels;
    encoding_ = encoding;
    dataBytes_ = 0;
    return writeHeader();
}

bool WavWriter::writeHeader() {
    uint8_t h[44];
    const int bps = bytesPerSample(encoding_);
    const auto data = static_cast<uint32_t>(dataBytes_);
    std::memcpy(h, "RIFF", 4);
    putU32(h + 4, 36 + data);
    std::memcpy(h + 8, "WAVEfmt ", 8);
    putU32(h + 16, 16);
    putU16(h + 20, encoding_ == Encoding::FLOAT32 ? 3 : 1);
    putU16(h + 22, static_cast<uint16_t>(channels_));
    putU32(h + 24, static_cast<uint32_t>(sampleRate_));
    putU32(h + 28, static_cast<uint32_t>(sampleRate_ * channels_ * bps));
    putU16(h + 32, static_cast<uint16_t>(channels_ * bps));
    putU16(h + 34, static_cast<uint16_t>(bps * 8));
    std::memcpy(h + 36, "data", 4);
    putU32(h + 40, data);
    return std::fwrite(h, 1, sizeof h, file_) == sizeof h;
}

bool WavWriter::writeBytes(const void* data, size_t bytes) {
    if (file_ == nullptr) return false;
    if (bytes == 0) return true;
    if (std::fwrite(data, 1, bytes, file_) != bytes) return false;
    dataBytes_ += static_cast<int64_t>(bytes);
    return true;
}

bool WavWriter::writePcm16(const int16_t* interleaved, int64_t frames) {
    return writeBytes(interleaved, static_cast<size_t>(frames) * static_cast<size_t>(channels_) * 2);
}

bool WavWriter::finalize() {
    if (file_ == nullptr) return false;
    bool ok = dataBytes_ <= 0xFFFFFFFFLL - 36;
    ok = ok && std::fseek(file_, 0, SEEK_SET) == 0 && writeHeader();
    ok = std::fflush(file_) == 0 && ok;
    ok = std::fclose(file_) == 0 && ok;
    file_ = nullptr;
    return ok;
}

void WavWriter::close() {
    if (file_ != nullptr) {
        std::fclose(file_);
        file_ = nullptr;
    }
}

}  // namespace stanaudio
