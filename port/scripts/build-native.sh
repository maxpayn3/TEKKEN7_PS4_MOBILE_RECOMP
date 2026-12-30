#!/usr/bin/env bash
# Builds libmain.so and its companions for arm64 Android. Needs cmake, ninja, ccache, a host C++
# compiler, NDK 29 in ANDROID_NDK_HOME. Usage: build-native.sh <work-dir>   (after fetch-sources.sh)
# Result: <work-dir>/libs (stripped, for the APK) and <work-dir>/symbols (for reading crash logs).
set -euo pipefail
W=$(realpath "$1"); HERE=$(cd "$(dirname "$0")" && pwd)
N=${ANDROID_NDK_HOME:?}; C=$W/core; F=$W/fex
STRIP=$(echo "$N"/toolchains/llvm/prebuilt/*/bin/llvm-strip)
COMMON=(-G Ninja -DCMAKE_TOOLCHAIN_FILE="$N/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a
    -DANDROID_PLATFORM=android-31 -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON
    -DCMAKE_C_COMPILER_LAUNCHER=ccache -DCMAKE_CXX_COMPILER_LAUNCHER=ccache)

[ -f "$W/ffmpeg/install/lib/libavcodec.a" ] || bash "$HERE/build-ffmpeg.sh" "$W/ffmpeg" 31

cmake -S "$F" -B "$W/fex-build" "${COMMON[@]}" -DTUNE_CPU=none -DTUNE_ARCH=generic \
    -DBUILD_FEXCORE_ONLY=ON -DFEXCORE_PROJECT_SOURCE_DIR="$C/src" \
    -DFEXCORE_SMOKE_SOURCE="$C/runtime/probes/fexcore-smoke.cpp" \
    "-DFEXCORE_GUEST_HARNESS_SOURCES=$C/src/core/fex/by_hand.cpp;$C/src/core/fex/converted_code.cpp;$C/src/core/fex/fex_guest_engine.cpp;$C/src/core/guest_cpu/fex_guest_cpu.cpp;$C/src/core/guest_cpu/hle_call_adapter.cpp;$C/src/core/guest_cpu/fex_hle_bridge.cpp;$C/src/core/guest_cpu/thread_activity.cpp;$C/runtime/probes/fexcore-guest-harness.cpp" \
    -DBUILD_TESTING=OFF -DBUILD_FEX_LINUX_TESTS=OFF -DBUILD_THUNKS=OFF -DBUILD_FEXCONFIG=OFF -DENABLE_LTO=OFF \
    -DENABLE_JEMALLOC_GLIBC_ALLOC=OFF -DENABLE_FEX_ALLOCATOR=OFF -DENABLE_OFFLINE_TELEMETRY=OFF -DENABLE_CCACHE=OFF
ninja -C "$W/fex-build" fexcore-smoke fexcore-guest-harness

mkdir -p "$W/host"
[ -x "$W/host/fontembed" ] || c++ -O1 -o "$W/host/fontembed" "$C/externals/dear_imgui/misc/fonts/binary_to_compressed_c.cpp"
cmake -S "$C" -B "$W/core-build" "${COMMON[@]}" -DANDROID_STL=c++_static -DCMAKE_CXX_SCAN_FOR_MODULES=OFF \
    -DENABLE_CATONIX_ANDROID=ON -DENABLE_FEX_GUEST_CPU=ON -DFEXCORE_GUEST_CPU_SOURCE_DIR="$F" \
    -DFEXCORE_GUEST_CPU_BUILD_DIR="$W/fex-build" -DFFMPEG_PREBUILT_DIR="$W/ffmpeg/install" \
    -DENABLE_DISCORD_RPC=OFF -DENABLE_UPDATER=OFF -DENABLE_TESTS=OFF \
    -DIMGUI_FONT_EMBED_EXECUTABLE="$W/host/fontembed"
ninja -C "$W/core-build" shadps4 SDL3-shared adrenotools hook_impl main_hook file_redirect_hook gsl_alloc_hook

mkdir -p "$W/libs" "$W/symbols"
X=$W/core-build/externals
for so in "$W/core-build/libmain.so" "$X/sdl3/libSDL3.so" "$X/libadrenotools/libadrenotools.so" \
    "$X"/libadrenotools/src/hook/lib{hook_impl,main_hook,file_redirect_hook,gsl_alloc_hook}.so; do
    cp "$so" "$W/symbols/"
    "$STRIP" --strip-unneeded -o "$W/libs/$(basename "$so")" "$so"
done
ls -l "$W/libs"
