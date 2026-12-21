include(FetchContent)
if(POLICY CMP0135)
    cmake_policy(SET CMP0135 NEW)
endif()
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
if(ANDROID)
    set(GGML_AVX OFF CACHE BOOL "" FORCE)
    set(GGML_BMI2 OFF CACHE BOOL "" FORCE)
    set(GGML_AVX2 OFF CACHE BOOL "" FORCE)
    set(GGML_FMA OFF CACHE BOOL "" FORCE)
    set(GGML_F16C OFF CACHE BOOL "" FORCE)
    if(ANDROID_ABI STREQUAL "x86_64")
        set(GGML_SSE42 ON CACHE BOOL "" FORCE)
    else()
        set(GGML_SSE42 OFF CACHE BOOL "" FORCE)
    endif()
endif()

FetchContent_Declare(whisper
    URL https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/2eeeba56e9edd762b4b38467bab96c2517163158
    URL_HASH SHA256=089b898aa83b24a8321e0fd554eeb0967fb03dd687e27f6374c72d3363b5b429)
FetchContent_Declare(vad
    URL https://codeload.github.com/wiseman/py-webrtcvad/tar.gz/e283ca41df3a84b0e87fb1f5cb9b21580a286b09
    URL_HASH SHA256=b46e4b0a5da453604b2dc6d6f34a6f999ab76b0b18245fca186e1b97121255b3)
# Archive sources have no .git. Avoid embedding the enclosing app's revision.
set(GIT_EXE "")
set(GGML_BUILD_COMMIT "whisper-2eeeba56")
FetchContent_MakeAvailable(whisper vad)
unset(GIT_EXE)
if(ANDROID)
    # Software emulation of unoptimised tensor loops makes real-audio
    # instrumentation impractical. Keep debug symbols and assertions.
    foreach(kernel ggml ggml-base ggml-cpu whisper)
        target_compile_options(${kernel} PRIVATE $<$<CONFIG:Debug>:-O2>)
    endforeach()
endif()

set(WEBRTC "${vad_SOURCE_DIR}/cbits/webrtc")
file(GLOB VAD_SOURCES
    "${WEBRTC}/common_audio/signal_processing/*.c"
    "${WEBRTC}/common_audio/third_party/*.c"
    "${WEBRTC}/common_audio/vad/*.c")
add_library(vad STATIC ${VAD_SOURCES} "${WEBRTC}/rtc_base/checks.cc")
target_include_directories(vad PUBLIC "${vad_SOURCE_DIR}/cbits")
target_compile_definitions(vad PRIVATE WEBRTC_POSIX)
add_library(dboard_audio SHARED ${CORE}/audio_jni.cpp)
target_link_libraries(dboard_audio PRIVATE whisper vad)
if(ANDROID)
    target_link_libraries(dboard_audio PRIVATE log)
else()
    find_package(JNI REQUIRED COMPONENTS JVM)
    target_include_directories(dboard_audio PRIVATE ${JNI_INCLUDE_DIRS})
endif()
