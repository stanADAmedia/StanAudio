cmake_minimum_required(VERSION 3.22)
project(stanaudio_engine C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(REPO_ROOT ${CMAKE_CURRENT_LIST_DIR}/../../../..)

# Platform-independent DSP / encoder code (also built on the host for unit tests).
add_subdirectory(${REPO_ROOT}/third_party/lame ${CMAKE_BINARY_DIR}/lame)
add_subdirectory(${REPO_ROOT}/third_party/libsamplerate ${CMAKE_BINARY_DIR}/libsamplerate)
add_subdirectory(core)

# Android-only part: Oboe audio output and JNI bridge.
find_package(oboe REQUIRED CONFIG)

add_library(stanaudio SHARED
    jni/EngineJni.cpp
    jni/ExportJni.cpp
    jni/ImportJni.cpp
    jni/PlaybackEngine.cpp
    jni/PlaybackJni.cpp)
target_compile_options(stanaudio PRIVATE -Wall -Wextra -Werror)
target_link_libraries(stanaudio PRIVATE stanaudio_core oboe::oboe log)
# 16 KB page size support (required on Android 15+ devices that use it).
target_link_options(stanaudio PRIVATE "-Wl,-z,max-page-size=16384")
