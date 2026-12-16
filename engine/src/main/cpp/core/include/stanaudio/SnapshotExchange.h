#pragma once

#include <atomic>
#include <memory>

namespace stanaudio {

/**
 * Hands immutable objects from one producer thread (UI) to the real-time audio thread without
 * locks, and makes sure they are destroyed on the producer thread, never on the audio thread.
 *
 * - publish() (producer): offers a new object; an offer the consumer has not taken yet is replaced.
 * - acquire() (audio thread): returns the newest object. When it switches, the old one goes to a
 *   one-slot trash that the producer empties on its next publish()/collectGarbage().
 */
template <typename T>
class SnapshotExchange {
public:
    SnapshotExchange() = default;
    ~SnapshotExchange() {
        delete pending_.load();
        delete trash_.load();
        delete current_;
    }
    SnapshotExchange(const SnapshotExchange&) = delete;
    SnapshotExchange& operator=(const SnapshotExchange&) = delete;

    /// Producer thread.
    void publish(std::unique_ptr<T> next) {
        collectGarbage();
        delete pending_.exchange(next.release(), std::memory_order_acq_rel);
    }

    /// Producer thread.
    void collectGarbage() { delete trash_.exchange(nullptr, std::memory_order_acq_rel); }

    /// Audio thread. May return null before the first publish().
    const T* acquire() {
        if (pending_.load(std::memory_order_acquire) != nullptr && trash_.load(std::memory_order_acquire) == nullptr) {
            T* next = pending_.exchange(nullptr, std::memory_order_acq_rel);
            if (next != nullptr) {
                trash_.store(current_, std::memory_order_release);
                current_ = next;
            }
        }
        return current_;
    }

private:
    std::atomic<T*> pending_{nullptr};
    std::atomic<T*> trash_{nullptr};
    T* current_ = nullptr;  // owned by the audio thread
};

}  // namespace stanaudio
