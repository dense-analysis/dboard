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

## Universal APK size

DBoard compresses DEX and native libraries in the APK using the Android
Gradle plugin's legacy packaging options. It keeps both supported ABIs,
the complete language and speech runtimes, layouts, assets and licence
texts. There is no runtime pack to obtain for ordinary typing. Dictionaries
remain individually gzip-compressed. Signing and ELF checks still run
separately. Android [extracts native libraries][pages] during installation.
Allow room for the APK and the extracted device libraries. The download
size reduction does not predict installed size or startup time.

[pages]: https://developer.android.com/guide/practices/page-sizes

## Application permissions

Debug and release include the same in-app downloader. Both builds
check for exactly INTERNET, RECORD_AUDIO, POST_NOTIFICATIONS,
FOREGROUND_SERVICE and FOREGROUND_SERVICE_DATA_SYNC. The manifest gate
requires a private dataSync service and a permission-protected IME.
Release builds require standard Android certificate trust. See
[privacy](privacy.md) and [testing](testing.md) before installing.

### APK without Internet permission

    ./gradlew :assembleOffline

This optional release build requests only RECORD_AUDIO. The manifest
omits the model download service. Only debug and release include the
HTTP client, service and permissions from `src/downloads`. Gradle
checks the merged manifest, final APK permissions and absence of
the two downloader classes in offline DEX files. Find the unsigned
APK in `build/outputs/apk/offline/`. Keep your original signing key
and package ID for an in-place update.

Use models already installed in DBoard or [restore local copies][copy].
There is no Download or Resume action in this build. A paused transfer
can be resumed with the normal release. Gradle's own `--offline`
switch controls dependency resolution on the build host.

On 27 December 2026 the standard debug and release APKs declared
all five expected permissions. The offline APK declared RECORD_AUDIO
alone. An initial attempt removed only the manifest declarations.
Lint identified the remaining foreground service calls. Separating
the downloader sources resolved those errors. The offline host suite
passed 206 tests with 14 optional checks skipped.

[copy]: features/model-management.md#keep-an-offline-copy

## Release inputs

Gradle checks [runtime artifacts](../gradle/runtime.sha256) and every
[packaged asset](../gradle/assets.sha256) in all three builds. It also
compares the GPL and Apache licence files with the repository copies.
Check new inputs against the [component register][reg] and update the
notices first. On Linux regenerate the asset list only after review.

    (
        cd src/main/assets
        find . -type f -printf '%P\0' | LC_ALL=C sort -z |
            xargs -0 sha256sum
    ) > gradle/assets.sha256
    git diff -- gradle/assets.sha256
    ./gradlew assembleDebug assembleRelease

Gradle's --offline flag covers Gradle resolution. A new CMake build
still fetches two hash-checked source archives. The [release guide][rel]
lists their sources and the other third-party code to make available.

[reg]: technical/dependency-licences.md
[rel]: release.md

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

For the optional [sentence replay](technical/typing-evidence.md),
also build the host JNI bridge and public data converter. The
Android build does not include the host logging shim.

    cmake -S . -B build/host -DTRAIN=ON -DSWIPE_ROOT="$SWIPE_ROOT"
    cmake --build build/host --target swipe_jni dboard_language \
        gesture_samples

[lib]: https://gitlab.futo.org/keyboard/swipe-library
