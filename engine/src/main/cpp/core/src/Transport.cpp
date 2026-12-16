#include "stanaudio/Transport.h"

#include <algorithm>

namespace stanaudio {

void Transport::setLayout(std::unique_ptr<Layout> layout) {
    length_.store(layout->lengthFrames, std::memory_order_release);
    layouts_.publish(std::move(layout));
}

void Transport::play() {
    State expected = State::Stopped;
    if (!state_.compare_exchange_strong(expected, State::Starting, std::memory_order_acq_rel)) {
        expected = State::Stopping;  // pause pending: cancel it
        state_.compare_exchange_strong(expected, State::Playing, std::memory_order_acq_rel);
    }
}

void Transport::pause(int64_t resumeAt) {
    resumeAt_.store(resumeAt, std::memory_order_release);
    State expected = State::Playing;
    if (!state_.compare_exchange_strong(expected, State::Stopping, std::memory_order_acq_rel)) {
        expected = State::Starting;
        if (state_.compare_exchange_strong(expected, State::Stopped, std::memory_order_acq_rel) && resumeAt >= 0) {
            position_.store(resumeAt, std::memory_order_release);
        }
    }
}

void Transport::seek(int64_t frame) {
    const int64_t f = std::max<int64_t>(0, frame);
    if (state_.load(std::memory_order_acquire) == State::Stopped) position_.store(f, std::memory_order_release);
    seekRequest_.store(f, std::memory_order_release);
}

void Transport::stopNow() {
    const State state = state_.exchange(State::Stopped, std::memory_order_acq_rel);
    const int64_t resume = resumeAt_.exchange(-1, std::memory_order_acq_rel);
    if (state == State::Stopping && resume >= 0) position_.store(resume, std::memory_order_release);
    const int64_t seek = seekRequest_.exchange(-1, std::memory_order_acq_rel);
    if (seek >= 0) position_.store(seek, std::memory_order_release);
}

void Transport::process(float* out, int frames) {
    const Layout* layout = layouts_.acquire();
    const int64_t seek = seekRequest_.exchange(-1, std::memory_order_acq_rel);
    State state = state_.load(std::memory_order_acquire);

    if (state == State::Stopped || layout == nullptr) {
        if (seek >= 0) position_.store(seek, std::memory_order_release);
        std::fill(out, out + 2 * frames, 0.0f);
        mixer_.settleParameters();
        return;
    }

    int64_t pos = position_.load(std::memory_order_relaxed);

    if (state == State::Stopping) {
        // Fade out what was playing; a seek made meanwhile only decides where we stop.
        mixer_.render(*layout, pos, out, frames);
        const int ramp = std::min(frames, kDeclickFrames);
        for (int i = 0; i < frames; ++i) {
            const float g = i < ramp ? 1.0f - static_cast<float>(i + 1) / ramp : 0.0f;
            out[2 * i] *= g;
            out[2 * i + 1] *= g;
        }
        const int64_t resume = resumeAt_.exchange(-1, std::memory_order_acq_rel);
        position_.store(seek >= 0 ? seek : resume >= 0 ? resume : pos + ramp, std::memory_order_release);
        state_.store(State::Stopped, std::memory_order_release);
        return;
    }

    if (seek >= 0) pos = seek;
    mixer_.render(*layout, pos, out, frames);

    if (state == State::Starting) {
        for (int i = 0; i < std::min(frames, kDeclickFrames); ++i) {
            const float g = static_cast<float>(i) / kDeclickFrames;
            out[2 * i] *= g;
            out[2 * i + 1] *= g;
        }
        state_.compare_exchange_strong(state, State::Playing, std::memory_order_acq_rel);
    }

    pos += frames;
    if (pos >= layout->lengthFrames) {
        // End of the project: stop there (the tail of this block is already silence).
        pos = layout->lengthFrames;
        State playing = State::Playing;
        state_.compare_exchange_strong(playing, State::Stopped, std::memory_order_acq_rel);
    }
    position_.store(pos, std::memory_order_release);
}

}  // namespace stanaudio
