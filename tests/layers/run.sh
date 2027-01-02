#!/usr/bin/env bash
# Usage: tests/layers/run.sh <core source> <folder with the generated host shader headers>
set -euo pipefail
S=$1; H=$2; D=$(dirname "$0"); W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
${CXX:-clang++} -std=c++23 -O1 -Wno-everything -DFMT_HEADER_ONLY -I "$D/stand-ins" -I "$S/src" -I "$H" \
    -isystem "$S/externals/fmt/include" -isystem "$S/externals/vulkan-headers/include" -isystem "$S/externals/vma/include" -isystem "$S/externals/xxhash" \
    "$D/layers_test.cpp" "$S"/src/video_core/renderer_vulkan/{depth_check,layer_check,pass_clock,pipeline_store,seen_watch,vk_common}.cpp "$S/externals/xxhash/xxhash.c" -x none -o "$W/test" -ldl -lpthread
VK_DRIVER_FILES=${VK_DRIVER_FILES:-/usr/share/vulkan/icd.d/lvp_icd.json} "$W/test" "$W"
