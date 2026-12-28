// SPDX-License-Identifier: GPL-2.0-or-later
// The parts of the test program that switch fibers and get called back, with an entry for fiber_test.cpp.
#include "../homebrew/testcard.c"

__attribute__((section(".text.first"))) u64 probe(void* room) {
    u64 result = 0;
    for (int i = 0; i < 40; ++i) { // often enough to run over the translator's own stack, if any of it leaked
        result = (u64)fibers_work(room);
        if (result != 9) return result;
    }
    return result * 10 + (u64)sound_works(room);
}
