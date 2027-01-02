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
#include "platform/catonix/stage_quality.h"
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
    Check(IsHelper("TaskGraphThread") && !IsHelper("RenderThread 1") && !IsHelper("shadPS4:GpuComm"), "helpers");
    CrowdWatch crowd;
    for (int i = 0; i < 50; ++i) Check(crowd.KeepsHelpers(0.05), "nobody waits, so all stay together");
    Check(crowd.KeepsHelpers(0.3) && crowd.KeepsHelpers(0.01) && crowd.KeepsHelpers(0.3), "one bad look is not enough");
    Check(!crowd.KeepsHelpers(0.3), "two in a row send the helpers away");
    u32 apart = 1;
    while (!crowd.KeepsHelpers(0.0)) ++apart;
    Check(apart == CrowdWatch::LooksApart, "they come back after a while");
    Check(crowd.KeepsHelpers(0.3) && !crowd.KeepsHelpers(0.3), "no better: away again");
    for (apart = 1; !crowd.KeepsHelpers(0.0);) ++apart;
    Check(apart == 2 * CrowdWatch::LooksApart, "and longer this time");
    for (int i = 0; i < 9; ++i) { while (crowd.KeepsHelpers(0.3)) {} for (apart = 1; !crowd.KeepsHelpers(0.0);) ++apart; }
    Check(apart == 8 * CrowdWatch::LooksApart, "but never for good");
    {
        using std::chrono::milliseconds;
        StageOrFighter look;
        auto now = StageOrFighter::Clock::now();
        Check(!look.IsStage(false, now), "no fighter seen yet, so nothing is plain");
        Check(!look.IsStage(true, now), "a fighter is never plain");
        Check(look.IsStage(false, now + milliseconds{100}), "the stage beside a fighter is");
        Check(!look.IsStage(true, now + milliseconds{200}), "the next fighter isn't");
        Check(look.IsStage(false, now + milliseconds{600}), "a slow picture later, still the stage");
        Check(!look.IsStage(false, now + milliseconds{900}), "the fighters are gone, so nothing is plain");
        Check(!IsStagePlain(), "and only when the player wants it");
    }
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
