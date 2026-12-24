#!/usr/bin/env bash
# Puts the pinned sources in place and applies our patches. Usage: fetch-sources.sh <work-dir>
set -euo pipefail
W=$(realpath -m "$1"); PORT=$(cd "$(dirname "$0")/.." && pwd)
FEX_COMMIT=f2b679f6028ce1c38875233aecfcf5d3f8ebecec
mkdir -p "$W"

fetch() { # dir commit url
    [ -f "$1/.fetched-$2" ] && return
    rm -rf "$1"; git init -q "$1"
    for try in 1 2 3; do
        git -C "$1" fetch -q --depth 1 "$3" "$2" && break
        [ $try = 3 ] && { echo "cannot fetch $3" >&2; return 1; }
        sleep $((try * 5))
    done
    git -C "$1" -c advice.detachedHead=false checkout -q FETCH_HEAD
    touch "$1/.fetched-$2"
}
export -f fetch

if [ ! -f "$W/core/.ready" ]; then
    rm -rf "$W/core"; mkdir -p "$W/core"
    tar -xJf "$PORT/upstream/shadps4-arm64-be6bc2e.tar.xz" -C "$W/core"
    grep -v '^#' "$PORT/upstream/submodules.txt" | (cd "$W/core" && xargs -P 8 -L 1 bash -c 'fetch "$0" "$1" "$2"')
    git -C "$W/core/externals/sirit" submodule update -q --init --depth 1 externals/SPIRV-Headers
    git -C "$W/core/externals/zydis" submodule update -q --init --depth 1 dependencies/zycore
    (cd "$W/core" && patch -p1 -s < "$PORT/patches/core-android.patch")
    (cd "$W/core/externals/sdl3" && patch -p1 -s < "$PORT/patches/sdl-android.patch")
    touch "$W/core/.ready"
fi
if [ ! -f "$W/fex/.ready" ]; then
    rm -rf "$W/fex"
    fetch "$W/fex" "$FEX_COMMIT" https://github.com/FEX-Emu/FEX.git
    git -C "$W/fex" submodule update -q --init --depth 1 External/rpmalloc External/unordered_dense \
        External/xxhash External/fmt External/range-v3 Source/Common/cpp-optparse
    (cd "$W/fex" && patch -p1 -s < "$PORT/patches/fex-android.patch")
    touch "$W/fex/.ready"
fi
echo "sources ready in $W"
