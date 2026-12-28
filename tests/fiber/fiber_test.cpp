// SPDX-License-Identifier: GPL-2.0-or-later
// Runs the fiber part of the test program with the core's own translator and fiber library, on a
// simulated phone CPU: fiber_test <guest code>. Prints PASS or FAIL.
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iterator>
#include <string>
#include <thread>
#include <vector>
#include <sys/mman.h>

#include "core/guest_cpu/fex_guest_cpu.h"
#include "core/guest_cpu/fex_hle_bridge.h"
#include "core/libraries/fiber/fiber.h"
#include "core/loader/symbols_resolver.h"
#include "core/tls.h"

using namespace Core;
using namespace Libraries::Fiber;

void assert_fail_impl() { std::puts("FAIL fibers: assertion"); std::_Exit(1); }
void unreachable_impl() { std::puts("FAIL fibers: unreachable"); std::_Exit(1); }

namespace {
GuestCpu::HleCallRegistry registry;
GuestCpu::HleVeneerAllocator veneers;
FexGuestCpuBackend* backend;
GuestExecutionRange code;

std::optional<GuestExecutionRange> Executable(void*, std::uintptr_t address) {
    return veneers.QueryExecutableRange(address);
}
bool Readable(void*, std::uintptr_t, std::size_t, bool) { return true; }
void Failed(void*, const GuestCpu::HleCallFailure& failure) {
    std::printf("call without an answer: %.*s, error %d\n", int(failure.name.size()), failure.name.data(),
                failure.error);
}

void* Map(std::size_t size) {
    void* const at = mmap(nullptr, size, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (at == MAP_FAILED) std::abort();
    return at;
}

u64 RunOnThisThread(u64 entry, u64 argument) {
    constexpr std::size_t Stack = 0x40000;
    static thread_local Tcb tcb{};
    SetTcbBase(&tcb);
    const u64 stack = reinterpret_cast<u64>(Map(Stack));
    GuestExecutionRequest request;
    request.Rip = entry;
    request.Rsp = stack + Stack - 0x108;
    *reinterpret_cast<u64*>(request.Rsp) = backend->ReturnAddress();
    request.Rflags = 2;
    request.Gpr[7] = argument;
    request.MappedRanges = veneers.GetExecutableRanges();
    request.MappedRanges.push_back(code);
    request.MappedRanges.push_back({stack, Stack, false, true});
    request.MappedRanges.push_back(backend->ReturnRange());
    request.MappedRanges.push_back(backend->CallbackReturnRange());
    const auto result = backend->Run(request);
    if (const auto* failure = std::get_if<GuestExecutionFailure>(&result)) {
        std::printf("FAIL fibers: stage %d error %d\n", int(failure->Stage), failure->Error);
        std::_Exit(1);
    }
    return std::get<GuestExecutionState>(result).Gpr[0];
}

s32 ThreadCreate(void** thread, const void*, u64 entry, u64 argument, const char*) {
    *thread = new std::thread{[=] { RunOnThisThread(entry, argument); }};
    return 0;
}
s32 ThreadJoin(void* thread, void**) {
    static_cast<std::thread*>(thread)->join();
    return 0;
}

s32 LoadModule(s32) { return 0; }

struct Allocator { u64 give, take, user; };
struct Buffer { void* at; u64 size, reserved[5], user; };
/// As the sound library does it: the memory comes from a function of the game.
s32 SoundCreate(const void*, const Allocator* allocator, u64* handle) {
    Buffer buffer{.size = 0x1000, .user = allocator->user};
    const std::array<u64, 1> arguments{reinterpret_cast<u64>(&buffer)};
    const auto result = backend->CallGuest(allocator->give, arguments);
    const auto* state = std::get_if<GuestExecutionState>(&result);
    if (state == nullptr || state->Gpr[0] != 0 || buffer.at == nullptr) return -1;
    *handle = 1;
    return 0;
}

template <typename Function>
u64 Veneer(Function function, const char* name) {
    return GuestCpu::AddGuestEntryPoint(GuestCpu::MakeHleCallAdapter(function), name);
}
} // namespace

namespace Core {
static thread_local Tcb* current_tcb;
void SetTcbBase(void* image_address) { current_tcb = static_cast<Tcb*>(image_address); }
Tcb* GetTcbBase() { return current_tcb; }
u64 GuestCpu::AddGuestEntryPoint(std::shared_ptr<HleCallAdapter> adapter, std::string_view name) {
    return std::get<u64>(veneers.Allocate(*registry.Register(std::move(adapter), name)));
}
void Loader::SymbolsResolver::AddFunction(const SymbolResolver&, std::shared_ptr<GuestCpu::HleCallAdapter>) {}
} // namespace Core

int main(int argc, char** argv) {
    if (argc != 2) return 2;
    std::ifstream file{argv[1], std::ios::binary};
    const std::string blob{std::istreambuf_iterator<char>{file}, {}};
    constexpr std::size_t ImportsAt = 0xC000, Size = 0x10000; // as guest.ld lays it out
    if (blob.empty() || blob.size() > ImportsAt) return 2;
    auto* const at = static_cast<unsigned char*>(Map(Size));
    std::memcpy(at, blob.data(), blob.size());

    // In the order of struct imports; what a test here never calls stays empty.
    auto* const imports = reinterpret_cast<u64*>(at + ImportsAt);
    imports[13] = Veneer(ThreadCreate, "thread_create");
    imports[14] = Veneer(ThreadJoin, "thread_join");
    imports[16] = Veneer(sceFiberInitialize, "sceFiberInitialize");
    imports[17] = Veneer(sceFiberFinalize, "sceFiberFinalize");
    imports[18] = Veneer(sceFiberRun, "sceFiberRun");
    imports[19] = Veneer(sceFiberSwitch, "sceFiberSwitch");
    imports[20] = Veneer(sceFiberGetSelf, "sceFiberGetSelf");
    imports[21] = Veneer(sceFiberReturnToThread, "sceFiberReturnToThread");
    imports[22] = Veneer(SoundCreate, "sceNgs2SystemCreateWithAllocator");
    imports[23] = GuestCpu::AddGuestEntryPoint(GuestCpu::MakeUnsupportedHleCallAdapter(), "not_there");
    imports[24] = Veneer(LoadModule, "sceSysmoduleLoadModule");
    __builtin___clear_cache(reinterpret_cast<char*>(at), reinterpret_cast<char*>(at + Size));
    mprotect(at, Size, PROT_READ);
    code = {reinterpret_cast<std::uintptr_t>(at), Size, true, false};

    GuestCpu::HleGuestBridge bridge{registry, Readable, nullptr, Failed, nullptr, Executable, nullptr};
    auto created = FexGuestCpuBackend::Create(bridge);
    if (std::holds_alternative<GuestExecutionFailure>(created)) return 1;
    const auto owner = std::move(std::get<std::unique_ptr<FexGuestCpuBackend>>(created));
    backend = owner.get();

    const u64 result = RunOnThisThread(code.Begin, reinterpret_cast<u64>(Map(0x10000)));
    std::printf(result == 99 ? "PASS fibers and callbacks\n" : "FAIL fibers and callbacks: %llu\n",
                static_cast<unsigned long long>(result));
    return result == 99 ? 0 : 1;
}
