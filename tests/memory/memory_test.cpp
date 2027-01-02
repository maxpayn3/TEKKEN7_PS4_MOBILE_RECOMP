// SPDX-FileCopyrightText: Copyright 2026 CATONIX
// SPDX-License-Identifier: GPL-2.0-or-later

#include <cstdio>

#include "platform/catonix/gone_picture.h"
#include "platform/catonix/memory_watch.h"

using Platform::Catonix::GonePicture;
using Platform::Catonix::PictureInMemory;

static int failures = 0;

static void Check(bool is_right, const char* what) {
    std::printf("%s %s\n", is_right ? "ok  " : "FAIL", what);
    failures += !is_right;
}

int main() {
    constexpr u64 MB = 1 << 20;
    const PictureInMemory old{.address = 100 * MB, .size = 8 * MB, .made_tick = 10, .used_tick = 50};
    const auto gone_after = [&](auto... others) {
        GonePicture gone{old};
        (gone.NotePaintedOver(others), ...);
        return gone.IsGone();
    };
    using P = PictureInMemory;
    Check(!gone_after(), "nothing over it: it stays");
    Check(gone_after(P{100 * MB, 8 * MB, 51, 60}), "a newer one over all of it: gone");
    Check(gone_after(P{96 * MB, 6 * MB, 51, 60}), "a newer one over a quarter: gone");
    Check(gone_after(P{102 * MB, 2 * MB, 51, 60}), "a newer one inside, a quarter: gone");
    Check(!gone_after(P{100 * MB, 8 * MB, 50, 60}), "made while the old one was in use: it stays");
    Check(!gone_after(P{100 * MB, 8 * MB, 5, 60}), "an older one, still in use: it stays");
    Check(!gone_after(P{107 * MB, 8 * MB, 51, 60}), "a neighbour that touches its end: it stays");
    Check(!gone_after(P{93 * MB, 8 * MB, 51, 60}), "a neighbour that touches its start: it stays");
    Check(!gone_after(P{108 * MB, 8 * MB, 51, 60}), "a neighbour beside it: it stays");
    Check(!gone_after(P{100 * MB, MB, 51, 60}, P{100 * MB, MB, 52, 60}, P{100 * MB, MB, 53, 60}),
          "several over one small spot: it stays");
    Check(!GonePicture{PictureInMemory{}}.IsGone(), "no size: it stays");
    Platform::Catonix::TakeSwapWaits();
    Check(Platform::Catonix::TakeSwapWaits() < 1000, "waits are counted from the last call");
    Check(Platform::Catonix::SwappedOutMb() < 100000, "the packed away part can be read");
    std::puts(failures == 0 ? "PASS" : "FAILED");
    return failures != 0;
}
