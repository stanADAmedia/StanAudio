/* Hand-written config.h for building libmp3lame (encoder only) with CMake
 * on Android NDK and Linux hosts. Replaces the autoconf-generated file. */
#ifndef STANAUDIO_LAME_CONFIG_H
#define STANAUDIO_LAME_CONFIG_H

#define STDC_HEADERS 1
#define HAVE_ERRNO_H 1
#define HAVE_FCNTL_H 1
#define HAVE_LIMITS_H 1
#define HAVE_STDINT_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_STRING_H 1
#define HAVE_STDLIB_H 1
#define HAVE_UNISTD_H 1
#define HAVE_STRCHR 1
#define HAVE_MEMCPY 1

/* Fast log2 approximation used by the psychoacoustic model (LAME default). */
#define USE_FAST_LOG 1

/* No built-in MP3 decoder: StanAudio decodes with Android MediaCodec. */
#undef HAVE_MPGLIB
#undef DECODE_ON_THE_FLY

typedef float ieee754_float32_t;
typedef double ieee754_float64_t;
typedef long double ieee854_float80_t;

#endif
