// SPDX-License-Identifier: GPL-2.0-or-later
// Crashes on purpose, four calls deep, and lets the core's own crash report describe it. Then runs into a
// fault that never ends, which has to be named too. Build it
// static for arm64 with frame pointers and run it with qemu-aarch64-static: it prints PASS or FAIL.
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <pthread.h>
#include <sys/wait.h>
#include <unistd.h>

#include "platform/catonix/catonix_android.h"
#include "platform/catonix/crash_report.h"

namespace Platform::Catonix {
void ReportError(std::string_view code, std::string_view detail) {
    std::printf("status error=%.*s detail=%.*s\n", int(code.size()), code.data(), int(detail.size()),
                detail.data());
    std::fflush(stdout);
}
} // namespace Platform::Catonix

__attribute__((noinline)) int Inner(volatile int* p) {
    return p[0xbc / 4] + 1;
}
__attribute__((noinline)) int Middle(volatile int* p) {
    const int r = Inner(p);
    asm volatile("");
    return r + 2;
}
__attribute__((noinline)) int Outer(volatile int* p) {
    const int r = Middle(p);
    asm volatile("");
    return r + 3;
}

static void OnSignal(int signal, siginfo_t* info, void* context) {
    Platform::Catonix::ReportFatalSignal(signal, info, context);
    Platform::Catonix::ReportFatalSignal(signal, info, context); // a second one must stay silent
    _exit(7);
}

static void* Crash(void*) {
    pthread_setname_np(pthread_self(), "present");
    std::printf("%d", Outer(nullptr));
    return nullptr;
}

// What a library call straight into game code does: the handler says all is well, every time.
static void OnHandled(int, siginfo_t* info, void* context) {
    static int faults = 0;
    Platform::Catonix::CountHandledFault(info, context);
    if (++faults == 12000) {
        _exit(7);
    }
}

static void* RunGameCode(void*) {
    pthread_setname_np(pthread_self(), "sound");
    alignas(16) static unsigned char game_code[16] = {0xc3};
    reinterpret_cast<void (*)()>(game_code)();
    return nullptr;
}

static std::string RunChild(void (*handler)(int, siginfo_t*, void*), void* (*body)(void*), int& status) {
    int pipes[2];
    if (pipe(pipes) != 0) {
        std::exit(1);
    }
    std::fflush(stdout);
    const pid_t child = fork();
    if (child == 0) {
        dup2(pipes[1], STDOUT_FILENO);
        struct sigaction action{};
        action.sa_sigaction = handler;
        action.sa_flags = SA_SIGINFO;
        sigaction(SIGSEGV, &action, nullptr);
        pthread_t thread;
        pthread_create(&thread, nullptr, body, nullptr);
        pthread_join(thread, nullptr);
        _exit(0);
    }
    close(pipes[1]);
    std::string text;
    char buffer[512];
    ssize_t got;
    while ((got = read(pipes[0], buffer, sizeof(buffer))) > 0) {
        text.append(buffer, static_cast<std::size_t>(got));
    }
    close(pipes[0]);
    waitpid(child, &status, 0);
    std::fputs(text.c_str(), stdout);
    return text;
}

// The converted code is not part of this test, so it has no last steps to tell.
namespace Core::Fex::Converted {
void SaySteps(void (*say)(const char* line)) {
    say("CATONIX_STEP none\n");
}
} // namespace Core::Fex::Converted

int main() {
    int status = 0;
    const std::string repeated = RunChild(OnHandled, RunGameCode, status);
    const auto line = repeated.find("CATONIX_REPEATED_FAULT thread sound cannot go on, it runs game code");
    const bool named = status == 7 << 8 && line != std::string::npos &&
                       repeated.find("CATONIX_REPEATED_FAULT", line + 1) == std::string::npos;
    std::puts(named ? "PASS repeated fault" : "FAIL repeated fault");

    const std::string text = RunChild(OnSignal, Crash, status);

    // The first three places must be in Inner, then just after the calls in Middle and Outer.
    unsigned long at[3]{};
    for (int i = 0; i < 3; ++i) {
        const auto line = text.find("CATONIX_CRASH #" + std::to_string(i) + " ");
        const auto plus = line == std::string::npos ? line : text.find('+', line);
        if (plus != std::string::npos) {
            at[i] = std::stoul(text.substr(plus + 1), nullptr, 16);
        }
    }
    const auto distance = [](auto* a, auto* b) {
        return static_cast<long>(reinterpret_cast<std::intptr_t>(a) - reinterpret_cast<std::intptr_t>(b));
    };
    const long from_inner_1 = static_cast<long>(at[1] - at[0]) - distance(&Middle, &Inner);
    const long from_inner_2 = static_cast<long>(at[2] - at[0]) - distance(&Outer, &Inner);
    const bool right = status == 7 << 8 && at[0] != 0 && from_inner_1 >= -64 && from_inner_1 <= 64 &&
                       from_inner_2 >= -64 && from_inner_2 <= 64 &&
                       text.find("thread present, address 0xbc") != std::string::npos &&
                       text.find("status error=CRASH", 1) == std::string::npos;
    std::puts(right ? "PASS crash report" : "FAIL crash report");
    return right && named ? 0 : 1;
}
