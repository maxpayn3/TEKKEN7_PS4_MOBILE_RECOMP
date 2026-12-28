// SPDX-FileCopyrightText: Copyright 2026 CATONIX
// SPDX-License-Identifier: GPL-2.0-or-later

// The profile must live through any number in the frame register: libraries without frames keep
// whatever they like in it. Runs a while with each hard value and counts what was seen.

#include <csignal>
#include <cstdint>
#include <cstdio>
#include <ctime>
#include <initializer_list>
#include <thread>
#include <vector>

#include <dlfcn.h>

#include "platform/catonix/work_profile.h"

#ifdef STATIC_TEST
// A static program has no dynamic linker to ask.
extern "C" const char __ehdr_start[];
extern "C" int dladdr(const void*, Dl_info* info) {
    info->dli_fbase = const_cast<char*>(__ehdr_start);
    info->dli_fname = "test";
    return 1;
}
#endif

namespace {

std::uint64_t ThreadMs() {
    timespec now{};
    clock_gettime(CLOCK_THREAD_CPUTIME_ID, &now);
    return now.tv_sec * 1000ull + now.tv_nsec / 1000000;
}

/// Counts down with the given number in the frame register.
__attribute__((noinline)) void SpinWithFrame(std::uint64_t frame, std::uint64_t rounds) {
#if defined(__aarch64__)
    asm volatile("mov x9, x29\n mov x29, %0\n 1: subs %1, %1, #1\n b.ne 1b\n mov x29, x9\n"
                 : "+r"(frame), "+r"(rounds)::"x9", "cc", "memory");
#else
    asm volatile("mov %%rbp, %%r9\n mov %0, %%rbp\n 1: dec %1\n jnz 1b\n mov %%r9, %%rbp\n"
                 : "+r"(frame), "+r"(rounds)::"r9", "cc", "memory");
#endif
}

void Work() {
    Platform::Catonix::StartWorkProfile();
    std::uint64_t here = 0;
    const auto sp = reinterpret_cast<std::uint64_t>(&here);
    for (const std::uint64_t frame :
         {std::uint64_t{0}, ~std::uint64_t{0}, ~std::uint64_t{7}, ~std::uint64_t{15},
          ~std::uint64_t{31}, std::uint64_t{8}, sp & ~std::uint64_t{7}, sp | 1, sp + 64 * 1024 * 1024,
          sp - 64 * 1024 * 1024, std::uint64_t{1} << 63, std::uint64_t{0x7ffffffffff8}}) {
        const auto start = ThreadMs();
        while (ThreadMs() - start < 100) {
            SpinWithFrame(frame, 2000000);
        }
    }
}

} // namespace

int main() {
    std::thread worker{Work};
    worker.join();
    const auto lines = Platform::Catonix::TakeWorkProfile();
    for (const auto& line : lines) {
        std::printf("%s\n", line.substr(0, 160).c_str());
    }
    std::printf(lines.empty() ? "PROFILE FAIL nothing seen\n" : "PROFILE PASS\n");
    return lines.empty() ? 1 : 0;
}
