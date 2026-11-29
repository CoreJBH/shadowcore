# ShadowCore miner library (v1) - the real engine goes here.
#
# Nothing is compiled from this directory yet: the prebuilt libxmrig.so and the
# JNI wrapper that implements include/shadowcore_miner.h arrive with the engine
# side of the project. The file is committed now so the 16 KB page alignment is
# fixed before the first binary is linked, not retrofitted after it.
#
# To build the wrapper (engine side):
#   1. put libxmrig.a / libxmrig.so + the RandomX objects next to this file
#   2. add shadowcore_miner.cpp implementing the header
#   3. enable externalNativeBuild in miner-jni/build.gradle.kts
#
# Android 15+ devices may run 16 KB pages. Every LOAD segment of a shipped
# library must then be 0x4000-aligned; tools/verify-16kb.sh checks it.

cmake_minimum_required(VERSION 3.22.1)
project(xmrig LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_compile_options(
    -ffile-prefix-map=${CMAKE_SOURCE_DIR}=.
    -ffunction-sections
    -fdata-sections
)

# The output must be libxmrig.so: NativeMiner loads it by that name.
add_library(xmrig SHARED
    # shadowcore_miner.cpp  (the JNI wrapper; not present until the engine side lands)
    placeholder.cpp
)

target_include_directories(xmrig PRIVATE include)

# The 16 KB alignment flags are explicit even though NDK r27+ defaults to them:
# a prebuilt libxmrig.a archived with 4 KB alignment would otherwise drag the
# final .so back to 4 KB without a word.
target_link_options(xmrig PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,common-page-size=16384
    -Wl,--gc-sections
    -Wl,--exclude-libs,ALL
)
