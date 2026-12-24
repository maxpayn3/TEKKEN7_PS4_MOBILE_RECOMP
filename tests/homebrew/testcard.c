// SPDX-License-Identifier: GPL-2.0-or-later
// Our own tiny PS4 program: opens the screen and flips two buffers with a moving bar at 60 Hz.
// It lets the whole chain be tested (loader, code translation, system calls, Vulkan, the Android
// surface) without anybody's game. Built freestanding, linked by make_game.py.
typedef unsigned int u32;
typedef unsigned long long u64;
typedef long long s64;

struct imports {
    int (*video_open)(int user, int bus, int index, const void* param);
    int (*video_register)(int handle, int start, void* const* addresses, int count, const void* attr);
    int (*video_flip_rate)(int handle, int rate);
    int (*video_flip)(int handle, int index, int mode, s64 arg);
    int (*usleep)(u32 us);
    int (*dmem_alloc)(s64 start, s64 end, u64 len, u64 align, int type, s64* out);
    int (*dmem_map)(void** addr, u64 len, int prot, int flags, s64 phys, u64 align);
};

extern volatile struct imports imports __attribute__((visibility("hidden")));

enum { W = 1280, H = 720, SIZE = (W * H * 4 + 0xFFFF) & ~0xFFFF };

__attribute__((section(".text.start"), noreturn, force_align_arg_pointer)) void start(void) {
    void* buffers[2];
    s64 phys = 0;
    void* base = 0;
    imports.dmem_alloc(0, 0x100000000ll, 2 * SIZE, 0x200000, 3, &phys);
    imports.dmem_map(&base, 2 * SIZE, 0x33, 0, phys, 0x200000);
    buffers[0] = base;
    buffers[1] = (char*)base + SIZE;

    u32 attr[10] = {0x80000000u, 1 /* linear */, 0, W, H, W, 0, 0, 0, 0};
    const int video = imports.video_open(0xFF, 0, 0, 0);
    imports.video_register(video, 0, buffers, 2, attr);
    imports.video_flip_rate(video, 0);

    for (u32 frame = 0;; ++frame) {
        u32* pixels = buffers[frame & 1];
        const u32 bar = (frame * 8) % W;
        // Floating point on purpose: SSE code goes through a different part of the translator.
        const float pulse = 0.5f + 0.5f * (float)(frame % 120) / 120.0f;
        const u32 back = (u32)(40.0f * pulse) << 8;
        for (u32 y = 0; y < H; ++y) {
            for (u32 x = 0; x < W; ++x) {
                const u32 in_bar = x - bar < 64u;
                pixels[y * W + x] = 0xFF000000u | (in_bar ? 0x97D700u : back);
            }
        }
        imports.video_flip(video, frame & 1, 1, frame);
        imports.usleep(16000);
    }
}
