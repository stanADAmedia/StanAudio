#include "stanaudio/Mp3Encoder.h"

#include <lame.h>

namespace stanaudio {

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

std::string Mp3Encoder::lameVersion() { return get_lame_version(); }

}  // namespace stanaudio
