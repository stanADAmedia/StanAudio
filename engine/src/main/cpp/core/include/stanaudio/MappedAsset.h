#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <string>

namespace stanaudio {

/**
 * A project asset (WAV, 16-bit, 44.1 kHz, stereo — TRD 5.1) memory-mapped read-only.
 * Reading samples never allocates or blocks on a lock, so it is safe on the audio thread
 * (page faults aside; the OS reads ahead for sequential access).
 */
class MappedAsset {
public:
    /// Returns null if the file is missing or not in the project format.
    static std::shared_ptr<const MappedAsset> open(const std::string& path);

    ~MappedAsset();
    MappedAsset(const MappedAsset&) = delete;
    MappedAsset& operator=(const MappedAsset&) = delete;

    int64_t frames() const { return frames_; }
    /// Interleaved stereo samples.
    const int16_t* samples() const { return samples_; }
    const std::string& path() const { return path_; }

private:
    MappedAsset() = default;

    std::string path_;
    void* map_ = nullptr;
    size_t mapSize_ = 0;
    const int16_t* samples_ = nullptr;
    int64_t frames_ = 0;
};

}  // namespace stanaudio
