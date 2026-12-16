#include <jni.h>

#include <string>
#include <vector>

#include "PlaybackEngine.h"
#include "stanaudio/Dsp.h"

using namespace stanaudio;

namespace {

PlaybackEngine* engine(jlong handle) { return reinterpret_cast<PlaybackEngine*>(handle); }

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeCreate(JNIEnv*, jclass) {
    return reinterpret_cast<jlong>(new PlaybackEngine());
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    engine(handle)->releaseOutput();
    delete engine(handle);
}

/**
 * clipCounts[t] clips per track; per clip i:
 *   longs[5i..5i+4]  = start, sourceOffset, length, fadeInFrames, fadeOutFrames
 *   floats[i]        = clip gain in dB
 *   ints[2i..2i+1]   = fade-in curve, fade-out curve
 *   paths[i]         = asset file path
 */
JNIEXPORT void JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeSetLayout(JNIEnv* env, jclass, jlong handle,
                                                                  jintArray clipCounts, jlongArray longs,
                                                                  jfloatArray floats, jintArray ints,
                                                                  jobjectArray paths) {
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

    std::vector<std::string> assetPaths;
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
    engine(handle)->setLayout(std::move(layout), assetPaths);
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeSetTrackParams(JNIEnv*, jclass, jlong handle, jint track,
                                                                       jfloat gainDb, jfloat pan, jboolean mute,
                                                                       jboolean solo) {
    engine(handle)->transport().mixer().setTrackParams(track, gainDb, pan, mute, solo);
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeSetMasterGain(JNIEnv*, jclass, jlong handle, jfloat gainDb) {
    engine(handle)->transport().mixer().setMasterGain(gainDb);
}

JNIEXPORT jboolean JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativePlay(JNIEnv*, jclass, jlong handle) {
    return engine(handle)->play() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativePause(JNIEnv*, jclass, jlong handle) {
    engine(handle)->pause();
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeSeek(JNIEnv*, jclass, jlong handle, jlong frame) {
    engine(handle)->seek(frame);
}

JNIEXPORT jlong JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativePosition(JNIEnv*, jclass, jlong handle) {
    return engine(handle)->presentedPosition();
}

JNIEXPORT jboolean JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeIsPlaying(JNIEnv*, jclass, jlong handle) {
    return engine(handle)->transport().isPlaying() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeReleaseOutput(JNIEnv*, jclass, jlong handle) {
    engine(handle)->releaseOutput();
}

/// out[0..4] = track peaks, out[5] = master peak (linear, since the previous call).
JNIEXPORT void JNICALL
Java_com_stanaudio_engine_playback_PlaybackEngine_nativeTakePeaks(JNIEnv* env, jclass, jlong handle, jfloatArray out) {
    jfloat peaks[Mixer::kMaxTracks + 1];
    Mixer& mixer = engine(handle)->transport().mixer();
    for (int t = 0; t < Mixer::kMaxTracks; ++t) peaks[t] = mixer.takeTrackPeak(t);
    peaks[Mixer::kMaxTracks] = mixer.takeMasterPeak();
    env->SetFloatArrayRegion(out, 0, Mixer::kMaxTracks + 1, peaks);
}

}  // extern "C"
