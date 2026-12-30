#!/usr/bin/env bash
# Usage: tests/pace/run.sh <core source>
set -euo pipefail
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
${CXX:-clang++} -std=c++20 -O1 -I "$1/src" "$(dirname "$0")/pace_test.cpp" -o "$W/test"
"$W/test"
