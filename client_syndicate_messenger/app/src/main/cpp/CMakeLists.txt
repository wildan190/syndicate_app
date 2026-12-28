cmake_minimum_required(VERSION 3.22.1)

project("syndic_security")
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Optimasi Kompilator Perangkat Keras Khusus Snapdragon (Qualcomm Kryo), Google Tensor (ARM Cortex-X/A7xx), & x86_64
if(ANDROID_ABI STREQUAL "arm64-v8a")
    # ARMv8-A + NEON SIMD + Crypto + CRC32 + DotProduct (Digunakan pada Snapdragon 8 Gen 1/2/3/4 & Tensor G1/G2/G3/G4)
    set(CPU_FLAGS "-march=armv8-a+crypto+crc+dotprod -moutline-atomics")
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    # ARMv7-A NEON SIMD Vectorization
    set(CPU_FLAGS "-march=armv7-a -mfpu=neon-vfpv4 -mfloat-abi=softfp")
elseif(ANDROID_ABI STREQUAL "x86_64")
    # x86_64 SSE4.2 + POPCNT Vectorization
    set(CPU_FLAGS "-march=x86-64 -msse4.2 -mpopcnt")
endif()

# Bendera Kompilasi Teroptimasi GPU (Qualcomm Adreno, ARM Mali, AMD Xclipse RDNA), CPU SIMD, & Security Hardening
# -Wl,-z,max-page-size=16384 wajib untuk kompatibilitas Kernel Android 17 (API 37 - 16KB Memory Page Size)
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -Oz -flto -ffast-math ${CPU_FLAGS} -fstack-protector-strong -D_FORTIFY_SOURCE=2 -fomit-frame-pointer -fstrict-aliasing -funroll-loops -fvisibility=hidden -fdata-sections -ffunction-sections")
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384 -Wl,--gc-sections -Wl,-O1 -Wl,--as-needed -Wl,--icf=all")

add_library(
    syndic_security
    SHARED
    syndic_security.cpp
    camera_image_optimizer.cpp
    camera_color_science.cpp
    HardwareProfiler.cpp
)

find_library(
    log-lib
    log
)

find_library(camera2ndk-lib camera2ndk REQUIRED)
find_library(vulkan-lib vulkan REQUIRED)
find_library(android-lib android REQUIRED)

target_link_libraries(
    syndic_security
    ${log-lib}
    jnigraphics
    ${camera2ndk-lib}
    ${vulkan-lib}
    ${android-lib}
)
