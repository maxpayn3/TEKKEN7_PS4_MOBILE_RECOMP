#!/usr/bin/env bash
# Usage: tests/cores/run.sh <core source>
set -euo pipefail
S=$1; D=$(dirname "$0"); W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
${CXX:-clang++} -std=c++23 -O1 -Wall -Wno-unknown-warning-option -DFMT_HEADER_ONLY -I "$S/src" -isystem "$S/externals/fmt/include" \
    "$D/cores_test.cpp" "$S/src/platform/catonix/core_choice.cpp" -o "$W/test" -ldl -lpthread
"$W/test"
