# Host-side (Linux/macOS) unit tests for the platform-independent engine code.
#   cmake -S engine/src/test/cpp -B build-host -G Ninja && cmake --build build-host && ctest --test-dir build-host
cmake_minimum_required(VERSION 3.22)
project(stanaudio_host_tests C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(REPO_ROOT ${CMAKE_CURRENT_LIST_DIR}/../../../..)

# Use an installed GoogleTest (e.g. apt libgtest-dev) if there is one, otherwise download it.
find_package(GTest CONFIG QUIET)
if(NOT GTest_FOUND)
    include(FetchContent)
    FetchContent_Declare(googletest
        URL https://github.com/google/googletest/archive/refs/tags/v1.17.0.tar.gz)
    set(gtest_force_shared_crt ON CACHE BOOL "" FORCE)
    FetchContent_MakeAvailable(googletest)
endif()

add_subdirectory(${REPO_ROOT}/third_party/lame ${CMAKE_BINARY_DIR}/lame)
add_subdirectory(${REPO_ROOT}/third_party/libsamplerate ${CMAKE_BINARY_DIR}/libsamplerate)
add_subdirectory(${REPO_ROOT}/engine/src/main/cpp/core ${CMAKE_BINARY_DIR}/core)

add_executable(engine_tests DspTest.cpp ExporterTest.cpp ImportConverterTest.cpp MixerTest.cpp Mp3EncoderTest.cpp)
find_package(Threads REQUIRED)
target_link_libraries(engine_tests PRIVATE stanaudio_core GTest::gtest_main Threads::Threads)

enable_testing()
include(GoogleTest)
gtest_discover_tests(engine_tests)
