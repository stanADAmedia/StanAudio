#include <jni.h>

#include <memory>
#include <string>

#include "stanaudio/ImportConverter.h"

using stanaudio::ImportConverter;
using stanaudio::ImportSource;
using stanaudio::SampleFormat;

namespace {

ImportConverter* fromHandle(jlong handle) { return reinterpret_cast<ImportConverter*>(handle); }

std::string toString(JNIEnv* env, jstring s) {
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(s, chars);
    return result;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeCreate(JNIEnv* /*env*/, jclass /*clazz*/) {
    return reinterpret_cast<jlong>(new ImportConverter());
}

JNIEXPORT jint JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeOpen(JNIEnv* env, jclass /*clazz*/, jlong handle,
                                                               jint sampleRate, jint channels, jint format,
                                                               jstring wavPath, jstring peaksPath,
                                                               jlong skipStartFrames, jlong dropEndFrames,
                                                               jlong maxOutputFrames) {
    if (format < 0 || format > static_cast<jint>(SampleFormat::F64)) {
        return static_cast<jint>(ImportConverter::Status::InvalidFormat);
    }
    const ImportSource source{sampleRate, channels, static_cast<SampleFormat>(format)};
    return static_cast<jint>(fromHandle(handle)->open(source, toString(env, wavPath), toString(env, peaksPath),
                                                      skipStartFrames, dropEndFrames, maxOutputFrames));
}

JNIEXPORT jint JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeWriteDirect(JNIEnv* env, jclass /*clazz*/, jlong handle,
                                                                      jobject buffer, jint offset, jint size) {
    auto* base = static_cast<uint8_t*>(env->GetDirectBufferAddress(buffer));
    const jlong capacity = env->GetDirectBufferCapacity(buffer);
    if (base == nullptr || offset < 0 || size < 0 || offset + static_cast<jlong>(size) > capacity) {
        return static_cast<jint>(ImportConverter::Status::BadState);
    }
    return static_cast<jint>(fromHandle(handle)->write(base + offset, static_cast<size_t>(size)));
}

JNIEXPORT jint JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeWriteArray(JNIEnv* env, jclass /*clazz*/, jlong handle,
                                                                     jbyteArray array, jint offset, jint size) {
    if (offset < 0 || size < 0 || offset + size > env->GetArrayLength(array)) {
        return static_cast<jint>(ImportConverter::Status::BadState);
    }
    jbyte* bytes = env->GetByteArrayElements(array, nullptr);
    const auto status = fromHandle(handle)->write(reinterpret_cast<uint8_t*>(bytes) + offset, static_cast<size_t>(size));
    env->ReleaseByteArrayElements(array, bytes, JNI_ABORT);
    return static_cast<jint>(status);
}

JNIEXPORT jint JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeFinish(JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    return static_cast<jint>(fromHandle(handle)->finish());
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeAbort(JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    fromHandle(handle)->abort();
}

JNIEXPORT jlong JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeFramesWritten(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                         jlong handle) {
    return fromHandle(handle)->framesWritten();
}

JNIEXPORT jboolean JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeIsLossless(JNIEnv* /*env*/, jclass /*clazz*/,
                                                                      jlong handle) {
    return fromHandle(handle)->lossless() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_stanaudio_engine_importing_ImportConverter_nativeDestroy(JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    delete fromHandle(handle);
}

}  // extern "C"
