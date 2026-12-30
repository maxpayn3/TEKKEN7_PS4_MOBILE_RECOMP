#!/usr/bin/env bash
# Usage: tests/writer/run.sh <core source>
set -euo pipefail
S=$1; D=$(dirname "$0"); W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
python3 "$D/commands.py" "$S"
${CXX:-clang++} -std=c++23 -O1 -g -Wno-everything -DFMT_HEADER_ONLY ${SANITIZE:-} -I "$D/../layers/stand-ins" -I "$S/src" \
    -isystem "$S/externals/fmt/include" -isystem "$S/externals/vulkan-headers/include" -isystem "$S/externals/vma/include" \
    "$D/writer_test.cpp" "$S/src/video_core/renderer_vulkan/draw_writer.cpp" "$S/src/video_core/renderer_vulkan/vk_common.cpp" -x none -o "$W/test" -ldl -lpthread
VK_DRIVER_FILES=${VK_DRIVER_FILES:-/usr/share/vulkan/icd.d/lvp_icd.json} TMPDIR=$W "$W/test"
