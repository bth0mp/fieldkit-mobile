cmake_minimum_required(VERSION 3.22)
project(picture LANGUAGES C CXX)
include(FetchContent)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set_property(GLOBAL PROPERTY JOB_POOLS workers=4)
set(CMAKE_JOB_POOL_COMPILE workers)
set(CMAKE_C_FLAGS_DEBUG "-O2 -g0 -DNDEBUG")
set(CMAKE_CXX_FLAGS_DEBUG "-O2 -g0 -DNDEBUG")
foreach(opt BUILD_SHARED_LIBS GGML_NATIVE GGML_OPENMP GGML_BUILD_TESTS GGML_BUILD_EXAMPLES SD_BUILD_EXAMPLES SD_BUILD_SHARED_LIBS)
    set(${opt} OFF CACHE BOOL "" FORCE)
endforeach()
FetchContent_Declare(sd
    URL https://codeload.github.com/leejet/stable-diffusion.cpp/tar.gz/dd75fc081c8dcb8208274d4ac86fa65c61308134
    URL_HASH SHA256=b7f2815247903c21b07a6fed90086c830018a465f4aca1c195ed8a191db017ae
    TLS_VERIFY TRUE)
FetchContent_Populate(sd)
FetchContent_Declare(tensors
    URL https://codeload.github.com/ggml-org/ggml/tar.gz/2d3876d554551d35c06dccc5852be50d5fd2a275
    URL_HASH SHA256=7f9dcdb304bebc086cb3039dff2c72af72134025664eb6b41867da52b8273b31
    SOURCE_DIR "${sd_SOURCE_DIR}/ggml" TLS_VERIFY TRUE)
FetchContent_Populate(tensors)
add_subdirectory(${sd_SOURCE_DIR} ${sd_BINARY_DIR} EXCLUDE_FROM_ALL)
add_library(picture SHARED picture.cpp)
target_link_libraries(picture PRIVATE stable-diffusion)
target_link_options(picture PRIVATE -Wl,--exclude-libs,ALL)
