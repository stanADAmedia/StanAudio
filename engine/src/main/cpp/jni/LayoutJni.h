#pragma once

#include <jni.h>

#include <string>
#include <vector>

#include "stanaudio/Dsp.h"
#include "stanaudio/Layout.h"

namespace stanaudio {

/**
 * Builds a Layout from the flat arrays PlaybackEngine.kt / Exporter.kt pass (assets not mapped yet):
 *   clipCounts[t] clips per track; per clip i:
 *   longs[5i..5i+4] = start, sourceOffset, length, fadeInFrames, fadeOutFrames
 *   floats[i] = clip gain dB; ints[2i..2i+1] = fade-in, fade-out curve; paths[i] = asset file
 */
inline Layout parseLayout(JNIEnv* env, jintArray clipCounts, jlongArray longs, jfloatArray floats, jintArray ints,
                          jobjectArray paths, std::vector<std::string>& assetPaths) {
    const jsize trackCount = env->GetArrayLength(clipCounts);
    std::vector<jint> counts(static_cast<size_t>(trackCount));
    env->GetIntArrayRegion(clipCounts, 0, trackCount, counts.data());
    const jsize clipCount = env->GetArrayLength(floats);
    std::vector<jlong> l(static_cast<size_t>(clipCount) * 5);
    std::vector<jfloat> f(static_cast<size_t>(clipCount));
    std::vector<jint> n(static_cast<size_t>(clipCount) * 2);
    env->GetLongArrayRegion(longs, 0, clipCount * 5, l.data());
    env->GetFloatArrayRegion(floats, 0, clipCount, f.data());
    env->GetIntArrayRegion(ints, 0, clipCount * 2, n.data());

    Layout layout;
    size_t i = 0;
    for (jint count : counts) {
        TrackLayout track;
        for (jint c = 0; c < count; ++c, ++i) {
            ClipLayout clip;
            clip.start = l[5 * i];
            clip.sourceOffset = l[5 * i + 1];
            clip.length = l[5 * i + 2];
            clip.fadeIn = l[5 * i + 3];
            clip.fadeOut = l[5 * i + 4];
            clip.gain = dbToGain(f[i]);
            clip.fadeInCurve = static_cast<FadeCurve>(n[2 * i]);
            clip.fadeOutCurve = static_cast<FadeCurve>(n[2 * i + 1]);
            track.clips.push_back(clip);
            auto path = static_cast<jstring>(env->GetObjectArrayElement(paths, static_cast<jsize>(i)));
            const char* chars = env->GetStringUTFChars(path, nullptr);
            assetPaths.emplace_back(chars);
            env->ReleaseStringUTFChars(path, chars);
            env->DeleteLocalRef(path);
        }
        layout.tracks.push_back(std::move(track));
    }
    return layout;
}

}  // namespace stanaudio
