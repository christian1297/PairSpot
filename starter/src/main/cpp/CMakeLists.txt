cmake_minimum_required(VERSION 3.22)
project(pairspotstarter C CXX)

# BoringSSL from the official repository at a pinned commit (git submodule
# starter/third_party/boringssl, SPEC 2.8.8). Only libcrypto is used, and of it only SPAKE2,
# HKDF and AES-128-GCM for pairing; no tests, so neither Go nor Perl is needed.
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(BORINGSSL_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../third_party/boringssl)
if(NOT EXISTS ${BORINGSSL_DIR}/CMakeLists.txt)
    message(FATAL_ERROR "BoringSSL missing: run 'git submodule update --init --depth 1'")
endif()
add_subdirectory(${BORINGSSL_DIR} boringssl EXCLUDE_FROM_ALL)

add_library(pairspotstarter SHARED pairing_jni.cpp)
target_link_libraries(pairspotstarter crypto)
target_link_options(pairspotstarter PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
