// SPDX-FileCopyrightText: Copyright 2026 CATONIX
// SPDX-License-Identifier: GPL-2.0-or-later
// Which cores count as fast, and that the threads of the picture go there and no others.
#include <atomic>
#include <chrono>
#include <cstdio>
#include <pthread.h>
#include <sched.h>
#include <thread>
#include <vector>

#include "platform/catonix/core_choice.h"
using namespace Platform::Catonix;

static int bad = 0;
static void Check(bool is_right, const char* what) {
    if (!is_right) { ++bad; std::printf("wrong: %s\n", what); }
}

int main() {
    const std::vector<u32> phone{1804800, 1804800, 1804800, 1804800, 2400000, 2400000, 2400000, 2500000};
    Check(BigCores(phone) == 0xf0, "four small, three big, one bigger");
    Check(BigCores(std::vector<u32>(8, 2000000)) == 0, "all alike");
    Check(BigCores(std::vector<u32>{2, 2, 2, 2, 2, 2, 3, 3}) == 0, "too few fast ones");
    Check(BigCores(std::vector<u32>(8, 0)) == 0, "the phone tells nothing");
    Check(BigCores({}) == 0, "no cores");
    Check(IsPictureThread("Game:Main") && IsPictureThread("shadPS4:DrawWri"), "names");
    Check(!IsPictureThread("AK::EventManage") && !IsPictureThread("Game:Main2"), "other names");
    // It has to run where nothing can be read, and say so.
    std::atomic<bool> is_over{};
    std::thread main{[&] { pthread_setname_np(pthread_self(), "Game:Main"); while (!is_over) sched_yield(); }};
    std::this_thread::sleep_for(std::chrono::milliseconds{50});
    for (int i = 0; i < 20; ++i) ChooseCores(60.0, 50.0);
    const auto text = DescribeCores();
    Check(text.find("[Game:Main]") != std::string::npos, "finds the thread");
    is_over = true;
    main.join();
    std::printf("CHECK %s fast cores: %s\n", bad ? "FAIL" : "PASS", text.c_str());
    return bad != 0;
}
