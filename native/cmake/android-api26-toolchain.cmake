# Wrapper around the NDK's android.toolchain.cmake.
#
# The NDK toolchain sets CMAKE_FIND_ROOT_PATH to the NDK root with
# *_MODE_* = ONLY, which re-roots every explicit find_path()/find_library()
# PATHS entry (xmrig's cmake/FindUV.cmake uses exactly that pattern) and makes
# a dependency tree outside the NDK invisible. Switching the modes to BOTH keeps
# the NDK sysroot priority while letting XMRIG_DEPS be found.
include($ENV{ANDROID_NDK_ROOT}/build/cmake/android.toolchain.cmake)

set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY BOTH)
set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE BOTH)
set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM BOTH)
set(CMAKE_FIND_ROOT_PATH_MODE_PACKAGE BOTH)
