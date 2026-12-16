#include "stanaudio/MappedAsset.h"

#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cstring>

namespace stanaudio {

namespace {

uint32_t u32(const uint8_t* p) {
    return p[0] | (p[1] << 8) | (p[2] << 16) | (static_cast<uint32_t>(p[3]) << 24);
}
uint16_t u16(const uint8_t* p) { return static_cast<uint16_t>(p[0] | (p[1] << 8)); }

}  // namespace

std::shared_ptr<const MappedAsset> MappedAsset::open(const std::string& path) {
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) return nullptr;
    struct stat st {};
    if (fstat(fd, &st) != 0 || st.st_size < 44) {
        ::close(fd);
        return nullptr;
    }
    const auto size = static_cast<size_t>(st.st_size);
    void* map = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
    ::close(fd);
    if (map == MAP_FAILED) return nullptr;

    std::shared_ptr<MappedAsset> asset(new MappedAsset());
    asset->path_ = path;
    asset->map_ = map;
    asset->mapSize_ = size;

    const auto* b = static_cast<const uint8_t*>(map);
    if (std::memcmp(b, "RIFF", 4) != 0 || std::memcmp(b + 8, "WAVE", 4) != 0) return nullptr;
    bool formatOk = false;
    size_t pos = 12;
    while (pos + 8 <= size) {
        const uint32_t chunk = u32(b + pos + 4);
        const uint8_t* body = b + pos + 8;
        if (std::memcmp(b + pos, "fmt ", 4) == 0 && chunk >= 16 && pos + 8 + 16 <= size) {
            formatOk = u16(body) == 1 && u16(body + 2) == 2 && u32(body + 4) == 44100 && u16(body + 14) == 16;
        } else if (std::memcmp(b + pos, "data", 4) == 0) {
            if (!formatOk) return nullptr;
            const size_t available = size - (pos + 8);
            const size_t bytes = chunk > available ? available : chunk;
            // The data chunk starts at an even offset, so int16 access is aligned.
            asset->samples_ = reinterpret_cast<const int16_t*>(body);
            asset->frames_ = static_cast<int64_t>(bytes / 4);
            madvise(map, size, MADV_SEQUENTIAL);
            return asset;
        }
        pos += 8 + chunk + (chunk & 1);
    }
    return nullptr;
}

MappedAsset::~MappedAsset() {
    if (map_ != nullptr) munmap(map_, mapSize_);
}

}  // namespace stanaudio
