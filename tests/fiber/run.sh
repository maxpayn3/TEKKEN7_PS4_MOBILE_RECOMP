#!/usr/bin/env bash
# Needs the core's code translator built for arm64 and qemu-aarch64-static.
# Usage: run.sh <core> <build of the translator> <arm64 Android clang++>
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); S=$1/src; BUILD=$2; CXX=$3; T=$(mktemp -d)
${CC:-gcc} -O2 -ffreestanding -fno-stack-protector -fno-asynchronous-unwind-tables -fcf-protection=none -fpie \
    -mno-red-zone -nostdlib -static -Wl,--build-id=none -Wl,-e,probe -Wl,-T,"$HERE/guest.ld" -o "$T/guest.elf" "$HERE/guest.c"
objcopy -O binary -j .text "$T/guest.elf" "$T/guest.bin"
for f in "$HERE/fiber_test.cpp" "$S/core/libraries/fiber/fiber.cpp"; do
    "$CXX" -std=c++23 -O2 -DARCH_ARM64 -DSHADPS4_ENABLE_FEX_GUEST_CPU -ffunction-sections -I "$HERE/stubs" -I "$S" -c "$f" \
        -o "$T/$(basename "$f").o"
done
cd "$BUILD"
# The link line of the translator's own test, with our program in place of its.
ninja -t commands fexcore-guest-harness | tail -1 | sed "s/^: && //; s/ && :\$//; s#[^ ]*fexcore-guest-harness.cpp.o#$T/fiber_test.cpp.o $T/fiber.cpp.o#; s#-o Bin/fexcore-guest-harness#-static -o $T/fiber_test#" > "$T/link.sh"
bash "$T/link.sh"
qemu-aarch64-static -cpu cortex-a710 "$T/fiber_test" "$T/guest.bin"
rm -rf "$T"
