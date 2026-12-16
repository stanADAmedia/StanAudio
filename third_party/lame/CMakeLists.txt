# libmp3lame 3.100 (encoder only), LGPL-2.0-or-later — see COPYING / LICENSE.
# Vendored unmodified from lame-3.100.tar.gz
# (sha256 ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e);
# only config.h and this file are added.
cmake_minimum_required(VERSION 3.22)
project(mp3lame C)

file(GLOB LAME_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_LIST_DIR}/libmp3lame/*.c)

add_library(mp3lame STATIC ${LAME_SOURCES})
target_include_directories(mp3lame
    PUBLIC  ${CMAKE_CURRENT_LIST_DIR}/include
    PRIVATE ${CMAKE_CURRENT_LIST_DIR} ${CMAKE_CURRENT_LIST_DIR}/libmp3lame)
target_compile_definitions(mp3lame PRIVATE HAVE_CONFIG_H)
target_compile_options(mp3lame PRIVATE -O3 -w)
set_target_properties(mp3lame PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_link_libraries(mp3lame PRIVATE m)
