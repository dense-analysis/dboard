# Build DBoard

Use JDK 21, Android SDK 35, build tools 35.0.0, NDK 28.2.13676358 and
CMake 3.22.1. Set ANDROID_HOME or use an untracked local.properties.
The wrapper pins Gradle 8.11.1 by SHA-256. Initial build dependencies
need network access on the development host. No model download is part
of application assembly.

    ./gradlew testDebugUnitTest assembleDebug assembleRelease lint

Debug builds are signed with a local debug key. Find the APK at
build/outputs/apk/debug/DBoard-debug.apk. The default release build
is unsigned. Keep release keys outside the repository.

## Application permissions

Debug and release include the same in-app downloader. Both builds
check for exactly INTERNET, RECORD_AUDIO, POST_NOTIFICATIONS,
FOREGROUND_SERVICE and FOREGROUND_SERVICE_DATA_SYNC. The manifest gate
requires a private dataSync service and a permission-protected IME.
Release builds require standard Android certificate trust. There is
no build flag for model setup. See [privacy](privacy.md) and
[testing](testing.md) before installing.

## Native language tests

On Linux install CMake, Ninja, a C++17 compiler and zlib development
headers. For dictionary tests only run

    cmake -S . -B build/host -G Ninja -DCMAKE_BUILD_TYPE=Release
    cmake --build build/host
    ctest --test-dir build/host --output-on-failure

## Swipe benchmark

Also install nlohmann-json3-dev, GNU Make and a Python environment
for the unmodified upstream ExecuTorch build. Get the [library][lib]
source at e8ade0e03bc18e9609e1f56afbd4394049185a99. Set SWIPE_ROOT to
its absolute path. Initialise its ExecuTorch submodule and dependencies.
Alternatively use the upstream source archive with ExecuTorch v1.2.0
at third_party/executorch. The tested build used the XNNPACK submodules,
flatbuffers, flatcc, gflags, googletest, json, pocketfft and pybind11.

    git -C "$SWIPE_ROOT" submodule update --init --recursive
    make -C "$SWIPE_ROOT" host
    cmake -S . -B build/host -G Ninja -DCMAKE_BUILD_TYPE=Release \
        -DSWIPE_ROOT="$SWIPE_ROOT"
    cmake --build build/host

Then follow [benchmarks](benchmarks.md). The phone uses the upstream
Android AAR. The Linux build is for testing only.

[lib]: https://gitlab.futo.org/keyboard/swipe-library
