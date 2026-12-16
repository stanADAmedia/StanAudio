# libsamplerate 0.2.2, BSD-2-Clause — see COPYING.
# Vendored unmodified from libsamplerate_0.2.2.orig.tar.gz
# (sha256 16e881487f184250deb4fcb60432d7556ab12cb58caea71ef23960aec6c0405a).
# Only the library sources are kept; SRC_SINC_BEST_QUALITY is left out
# (its 9 MB coefficient table is not needed: StanAudio uses SRC_SINC_MEDIUM_QUALITY).
cmake_minimum_required(VERSION 3.22)
project(samplerate C)

add_library(samplerate STATIC
    src/samplerate.c
    src/src_linear.c
    src/src_sinc.c
    src/src_zoh.c)
target_include_directories(samplerate PUBLIC ${CMAKE_CURRENT_LIST_DIR}/include)
target_compile_definitions(samplerate PRIVATE
    ENABLE_SINC_FAST_CONVERTER
    ENABLE_SINC_MEDIUM_CONVERTER
    HAVE_STDBOOL_H
    PACKAGE="libsamplerate"
    VERSION="0.2.2")
target_compile_options(samplerate PRIVATE -O3 -w)
set_target_properties(samplerate PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_link_libraries(samplerate PRIVATE m)
