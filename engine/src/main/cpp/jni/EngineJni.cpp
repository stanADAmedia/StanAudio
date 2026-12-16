#include <jni.h>

#include <string>

#include <oboe/Version.h>

#include "AudioOutput.h"
#include "stanaudio/Mp3Encoder.h"

namespace {
stanaudio::AudioOutput& output() {
    static stanaudio::AudioOutput instance;
    return instance;
}
}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_stanaudio_engine_NativeEngine_nativeVersionInfo(JNIEnv* env, jobject /*thiz*/) {
    const std::string info = std::string("Oboe ") + oboe::getVersionText() +
                             " · LAME " + stanaudio::Mp3Encoder::lameVersion();
    return env->NewStringUTF(info.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_stanaudio_engine_NativeEngine_nativeStartTestTone(JNIEnv* /*env*/, jobject /*thiz*/) {
    return output().startTestTone() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_NativeEngine_nativeStop(JNIEnv* /*env*/, jobject /*thiz*/) {
    output().stop();
}

}  // extern "C"
