add_library(stanaudio_core STATIC
    src/Exporter.cpp
    src/ImportConverter.cpp
    src/Limiter.cpp
    src/MappedAsset.cpp
    src/Mixer.cpp
    src/Mp3Encoder.cpp
    src/Peaks.cpp
    src/Transport.cpp
    src/WavWriter.cpp)
target_include_directories(stanaudio_core PUBLIC ${CMAKE_CURRENT_LIST_DIR}/include)
target_compile_features(stanaudio_core PUBLIC cxx_std_20)
target_compile_options(stanaudio_core PRIVATE -Wall -Wextra -Werror)
target_link_libraries(stanaudio_core PUBLIC mp3lame samplerate)
set_target_properties(stanaudio_core PROPERTIES POSITION_INDEPENDENT_CODE ON)
