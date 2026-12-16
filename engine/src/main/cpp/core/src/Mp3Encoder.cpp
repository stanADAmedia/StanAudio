#include "stanaudio/Mp3Encoder.h"

#include <lame.h>

namespace stanaudio {

namespace {

/// UTF-8 → UTF-16 with BOM and terminating zero, as id3tag_set_textinfo_utf16 expects.
std::vector<unsigned short> toUtf16(const std::string& utf8) {
    std::vector<unsigned short> out{0xFEFF};
    for (size_t i = 0; i < utf8.size();) {
        const auto c = static_cast<unsigned char>(utf8[i]);
        uint32_t cp;
        int extra;
        if (c < 0x80) { cp = c; extra = 0; }
        else if ((c >> 5) == 0x6) { cp = c & 0x1F; extra = 1; }
        else if ((c >> 4) == 0xE) { cp = c & 0x0F; extra = 2; }
        else if ((c >> 3) == 0x1E) { cp = c & 0x07; extra = 3; }
        else { ++i; continue; }  // invalid byte: skip
        if (i + static_cast<size_t>(extra) >= utf8.size() && extra > 0) break;  // truncated sequence
        for (int k = 1; k <= extra; ++k) cp = (cp << 6) | (static_cast<unsigned char>(utf8[i + k]) & 0x3F);
        i += 1 + extra;
        if (cp >= 0x10000) {
            cp -= 0x10000;
            out.push_back(static_cast<unsigned short>(0xD800 + (cp >> 10)));
            out.push_back(static_cast<unsigned short>(0xDC00 + (cp & 0x3FF)));
        } else {
            out.push_back(static_cast<unsigned short>(cp));
        }
    }
    out.push_back(0);
    return out;
}

}  // namespace

Mp3Encoder::~Mp3Encoder() { close(); }

void Mp3Encoder::close() {
    if (lame_ != nullptr) {
        lame_close(lame_);
        lame_ = nullptr;
    }
}

bool Mp3Encoder::open(const Mp3Options& o) {
    close();
    if (o.channels != 1 && o.channels != 2) return false;
    lame_ = lame_init();
    if (lame_ == nullptr) return false;
    channels_ = o.channels;
    lame_set_in_samplerate(lame_, o.sampleRate);
    lame_set_out_samplerate(lame_, o.sampleRate);
    lame_set_num_channels(lame_, o.channels);
    lame_set_mode(lame_, o.channels == 1 ? MONO : JOINT_STEREO);
    lame_set_quality(lame_, o.algorithmQuality);
    if (o.vbr) {
        lame_set_VBR(lame_, vbr_default);
        lame_set_VBR_q(lame_, o.vbrQuality);
    } else {
        lame_set_VBR(lame_, vbr_off);
        lame_set_brate(lame_, o.cbrBitrateKbps);
    }
    if (!o.title.empty()) {
        id3tag_init(lame_);
        id3tag_add_v2(lame_);
        id3tag_v2_only(lame_);
        const auto title = toUtf16(o.title);
        id3tag_set_textinfo_utf16(lame_, "TIT2", title.data());
    }
    if (lame_init_params(lame_) < 0) {
        close();
        return false;
    }
    return true;
}

bool Mp3Encoder::encode(const float* interleaved, int frames, std::vector<uint8_t>& out) {
    if (lame_ == nullptr || frames < 0) return false;
    // Worst case from lame.h: 1.25 * samples + 7200.
    const size_t capacity = static_cast<size_t>(frames) * 5 / 4 + 7200;
    const size_t start = out.size();
    out.resize(start + capacity);
    int written;
    if (channels_ == 2) {
        written = lame_encode_buffer_interleaved_ieee_float(
            lame_, interleaved, frames, out.data() + start, static_cast<int>(capacity));
    } else {
        written = lame_encode_buffer_ieee_float(
            lame_, interleaved, interleaved, frames, out.data() + start, static_cast<int>(capacity));
    }
    if (written < 0) {
        out.resize(start);
        return false;
    }
    out.resize(start + static_cast<size_t>(written));
    return true;
}

bool Mp3Encoder::finish(std::vector<uint8_t>& out) {
    if (lame_ == nullptr) return false;
    const size_t start = out.size();
    out.resize(start + 7200);
    const int written = lame_encode_flush(lame_, out.data() + start, 7200);
    if (written < 0) {
        out.resize(start);
        return false;
    }
    out.resize(start + static_cast<size_t>(written));
    return true;
}

void Mp3Encoder::writeInfoTag(FILE* file) {
    if (lame_ != nullptr && file != nullptr) lame_mp3_tags_fid(lame_, file);
}

std::string Mp3Encoder::lameVersion() { return get_lame_version(); }

}  // namespace stanaudio
