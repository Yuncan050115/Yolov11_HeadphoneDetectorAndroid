cmake_minimum_required(VERSION 3.22.1)

project(headphone_ncnn)

set(ncnn_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/ncnn-20260526-android-vulkan/${ANDROID_ABI}/lib/cmake/ncnn")
find_package(ncnn REQUIRED)

add_library(headphone_ncnn SHARED native-lib.cpp)

target_link_libraries(
    headphone_ncnn
    ncnn
    android
    jnigraphics
    log
)
