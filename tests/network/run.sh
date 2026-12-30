#!/usr/bin/env bash
# Usage: run.sh CORE_FOLDER
set -euo pipefail
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
"${CXX:-c++}" -std=c++20 -O1 -pthread -Wl,--wrap=getaddrinfo -I "$1/src" "$(dirname "$0")/network_test.cpp" "$1/src/platform/catonix/close_network.cpp" -o "$W/t"
"$W/t"
