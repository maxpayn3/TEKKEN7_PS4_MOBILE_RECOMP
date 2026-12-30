#!/bin/bash
# Usage: run.sh <core source folder>
set -e
cd "$(dirname "$0")"
W=$(mktemp -d)
${CXX:-g++} -std=c++20 -O2 -I "$1/src" particles_test.cpp -o "$W/particles_test"
"$W/particles_test"
