#include <jni.h>

#include <string>

#include <oboe/Version.h>

#include "stanaudio/Mp3Encoder.h"

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_stanaudio_engine_NativeEngine_nativeVersionInfo(JNIEnv* env, jobject /*thiz*/) {
    const std::string info = std::string("Oboe ") + oboe::getVersionText() +
                             " · LAME " + stanaudio::Mp3Encoder::lameVersion();
    return env->NewStringUTF(info.c_str());
}

}  // extern "C"
