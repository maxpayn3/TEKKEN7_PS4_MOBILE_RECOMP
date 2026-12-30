// SPDX-FileCopyrightText: Copyright 2026 CATONIX
// SPDX-License-Identifier: GPL-2.0-or-later

// How long a finished frame waits for its turn on the screen, and that a fast game keeps to 60.

#include <algorithm>
#include <cstdio>

#include "core/libraries/videoout/flip_pace.h"

using namespace std::chrono_literals;
using Pace = Libraries::VideoOut::FlipPace;
using Ms = std::chrono::duration<double, std::milli>;

/// Frames that take this long each, one after the other's turn. Returns the pace and the wait.
static std::pair<double, double> Play(Pace::Clock::duration work, int flip_rate) {
    constexpr int Frames = 1000;
    constexpr Pace::Clock::duration beat = 16666667ns;
    Pace pace{beat};
    auto now = Pace::Clock::time_point{} + 1h;
    pace.Note(now, flip_rate);
    const auto start = now;
    Ms waited{};
    for (int i = 0; i < Frames; ++i) {
        const auto ready = now + work;
        now = std::max(ready, pace.Next(flip_rate));
        waited += now - ready;
        pace.Note(now, flip_rate);
    }
    return {Ms(now - start).count() / Frames, waited.count() / Frames};
}

int main() {
    const auto [fast, fast_wait] = Play(5ms, 0);
    const auto [half, half_wait] = Play(5ms, 1);
    const auto [slow, slow_wait] = Play(41ms, 0);
    const auto [edge, edge_wait] = Play(17ms, 0);
    const bool right = std::abs(fast - 16.667) < 0.02 && std::abs(half - 33.333) < 0.02 && slow < 41.01 && slow_wait < 0.01 && edge < 17.01;
    std::printf("CHECK %s frame pace: 5 ms frames every %.2f ms, half rate %.2f, 41 ms frames every %.2f with %.2f ms wait, 17 ms frames every %.2f\n",
                right ? "PASS" : "FAIL", fast, half, slow, slow_wait, edge);
    return !right;
}
