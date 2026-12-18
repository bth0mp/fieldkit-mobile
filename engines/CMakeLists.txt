cmake_minimum_required(VERSION 3.22)
project(fieldkit_cpu LANGUAGES C CXX)
include(FetchContent)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set_property(GLOBAL PROPERTY JOB_POOLS workers=5)
set(CMAKE_JOB_POOL_COMPILE workers)
if(ANDROID)
    set(CMAKE_C_FLAGS_DEBUG "-O2 -g0 -DNDEBUG")
    set(CMAKE_CXX_FLAGS_DEBUG "-O2 -g0 -DNDEBUG")
endif()
foreach(opt BUILD_SHARED_LIBS GGML_NATIVE GGML_OPENMP GGML_LLAMAFILE GGML_BUILD_TESTS GGML_BUILD_EXAMPLES
        GGML_CPU_KLEIDIAI GGML_BACKEND_DL GGML_ALL_WARNINGS LLAMA_BUILD_COMMON LLAMA_BUILD_TOOLS LLAMA_BUILD_SERVER
        LLAMA_BUILD_EXAMPLES LLAMA_BUILD_TESTS LLAMA_BUILD_APP WHISPER_BUILD_SERVER WHISPER_BUILD_EXAMPLES WHISPER_BUILD_TESTS)
    set(${opt} OFF CACHE BOOL "" FORCE)
endforeach()
# Keep this ggml isolated from the diffusion runtime. Both speech and chat use llama's copy.
FetchContent_Declare(text_engine
    URL https://codeload.github.com/ggml-org/llama.cpp/tar.gz/0c93da0d76cbbb62489684e048407cfeff73bd31
    URL_HASH SHA256=cc167f4585c7953ce26d81f749b9985a1cecfc5c6c7ef4b0b202972270c36b18 TLS_VERIFY TRUE)
FetchContent_Declare(voice_engine
    URL https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/96ec4d9823e9d0211944172da35f9f29134af990
    URL_HASH SHA256=4d46e659151f31535b3947e322a58b0c604d3cbe93dfb284294e989a19d25ad7 TLS_VERIFY TRUE)
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE)
set(MTMD_VIDEO OFF CACHE BOOL "" FORCE)
set(LLAMA_SUBPROCESS OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(text_engine voice_engine)
add_library(fieldkit_cpu SHARED bridge.cpp)
target_compile_features(fieldkit_cpu PRIVATE cxx_std_17)
target_link_libraries(fieldkit_cpu PRIVATE llama whisper mtmd)
if(ANDROID)
    target_link_options(fieldkit_cpu PRIVATE -Wl,--exclude-libs,ALL)
else()
    find_package(JNI REQUIRED)
    target_include_directories(fieldkit_cpu PRIVATE ${JNI_INCLUDE_DIRS})
endif()
