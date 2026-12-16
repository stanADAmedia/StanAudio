#include <jni.h>

#include <string>
#include <vector>

#include "LayoutJni.h"
#include "stanaudio/Exporter.h"

using namespace stanaudio;

namespace {

std::string toString(JNIEnv* env, jstring s) {
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(s, chars);
    return result;
}

}  // namespace

extern "C" {

/**
 * Renders the project into [outPath]. Returns {status, frames, limited (0/1), peak in milli-dB}.
 * [progress] is a com.stanaudio.engine.export.ExportProgress; returning false cancels.
 */
JNIEXPORT jlongArray JNICALL
Java_com_stanaudio_engine_export_Exporter_nativeExport(
    JNIEnv* env, jclass, jintArray clipCounts, jlongArray longs, jfloatArray floats, jintArray ints, jobjectArray paths,
    jfloatArray trackGains, jfloatArray trackPans, jbooleanArray trackMutes, jbooleanArray trackSolos, jfloat masterDb,
    jstring outPath, jint format, jint sampleRate, jint channels, jint wavEncoding, jboolean mp3Vbr, jint mp3Bitrate,
    jint mp3VbrQuality, jboolean normalize, jstring title, jobject progress) {
    std::vector<std::string> assetPaths;
    Layout layout = parseLayout(env, clipCounts, longs, floats, ints, paths, assetPaths);
    size_t i = 0;
    for (auto& track : layout.tracks) {
        for (auto& clip : track.clips) clip.asset = MappedAsset::open(assetPaths[i++]);  // null: silent
    }
    finalizeLayout(layout);

    const jsize n = env->GetArrayLength(trackGains);
    std::vector<jfloat> gains(static_cast<size_t>(n)), pans(static_cast<size_t>(n));
    std::vector<jboolean> mutes(static_cast<size_t>(n)), solos(static_cast<size_t>(n));
    env->GetFloatArrayRegion(trackGains, 0, n, gains.data());
    env->GetFloatArrayRegion(trackPans, 0, n, pans.data());
    env->GetBooleanArrayRegion(trackMutes, 0, n, mutes.data());
    env->GetBooleanArrayRegion(trackSolos, 0, n, solos.data());
    std::vector<TrackSettings> tracks;
    for (jsize t = 0; t < n; ++t) tracks.push_back({gains[t], pans[t], mutes[t] == JNI_TRUE, solos[t] == JNI_TRUE});

    ExportOptions options;
    options.format = format == 0 ? ExportOptions::Format::Wav : ExportOptions::Format::Mp3;
    options.sampleRate = sampleRate;
    options.channels = channels;
    options.wavEncoding = wavEncoding == 1 ? WavWriter::Encoding::PCM24
                          : wavEncoding == 2 ? WavWriter::Encoding::FLOAT32
                                             : WavWriter::Encoding::PCM16;
    options.mp3.vbr = mp3Vbr == JNI_TRUE;
    options.mp3.cbrBitrateKbps = mp3Bitrate;
    options.mp3.vbrQuality = mp3VbrQuality;
    options.mp3.title = toString(env, title);
    options.normalize = normalize == JNI_TRUE;

    jmethodID onProgress = env->GetMethodID(env->GetObjectClass(progress), "onProgress", "(F)Z");
    const ExportResult r = Exporter().run(layout, tracks, masterDb, options, toString(env, outPath), [&](float f) {
        const jboolean keepGoing = env->CallBooleanMethod(progress, onProgress, f);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
        return keepGoing == JNI_TRUE;
    });

    const jlong values[4] = {static_cast<jlong>(r.status), r.frames, r.limited ? 1 : 0,
                             static_cast<jlong>(r.peakDb * 1000.0f)};
    jlongArray out = env->NewLongArray(4);
    env->SetLongArrayRegion(out, 0, 4, values);
    return out;
}

}  // extern "C"
