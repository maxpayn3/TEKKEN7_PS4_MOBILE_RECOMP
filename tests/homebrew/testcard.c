// SPDX-License-Identifier: GPL-2.0-or-later
// Our own tiny PS4 program: reads a data file from the game folder, opens the screen and draws sixteen
// pictures of a moving bar, then flips through them at 60 Hz. The bar is lime when every byte of the
// file was right, and red when it wasn't.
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
    int (*open)(const char* path, int flags, int mode);
    s64 (*read)(int file, void* to, u64 bytes);
    s64 (*pread)(int file, void* to, u64 bytes, s64 offset);
    int (*close)(int file);
};

extern volatile struct imports imports __attribute__((visibility("hidden")));

enum { COUNT = 16, W = 1280, H = 720, SIZE = (W * H * 4 + 0xFFFF) & ~0xFFFF };

enum { CHUNK = 0x10000, CHUNKS = 24 };

// make_game.py writes the same sums behind the data. Read forwards, then once more from the back.
static int file_is_right(unsigned char* room) {
    const int file = imports.open("/app0/data/pattern.bin", 0, 0);
    if (file < 0) return 0;
    u64 sum = 0, back = 0, want = 0;
    int ok = 1;
    for (int i = 0; i < CHUNKS; ++i) {
        ok &= imports.read(file, room, CHUNK) == CHUNK;
        for (int k = 0; k < CHUNK; ++k) sum = sum * 31 + room[k];
    }
    ok &= imports.read(file, &want, 8) == 8;
    ok &= sum == want;
    for (int i = CHUNKS - 1; i >= 0; --i) {
        ok &= imports.pread(file, room, CHUNK, (s64)i * CHUNK) == CHUNK;
        for (int k = CHUNK - 1; k >= 0; --k) back = back * 31 + room[k];
    }
    ok &= imports.pread(file, &want, 8, (s64)CHUNKS * CHUNK + 8) == 8;
    ok &= back == want;
    imports.close(file);
    return ok;
}

__attribute__((section(".text.start"), noreturn, force_align_arg_pointer)) void start(void) {
    void* buffers[COUNT];
    s64 phys = 0;
    void* base = 0;
    imports.dmem_alloc(0, 0x100000000ll, COUNT * SIZE, 0x200000, 3, &phys);
    imports.dmem_map(&base, COUNT * SIZE, 0x33, 0, phys, 0x200000);
    for (int i = 0; i < COUNT; ++i) buffers[i] = (char*)base + (u64)i * SIZE;

    const u32 bar_colour = file_is_right(base) ? 0x97D700u : 0xE02020u;

    u32 attr[10] = {0x80000000u, 1 /* linear */, 0, W, H, W, 0, 0, 0, 0};
    const int video = imports.video_open(0xFF, 0, 0, 0);
    imports.video_register(video, 0, buffers, COUNT, attr);
    imports.video_flip_rate(video, 0);

    for (u32 frame = 0;; ++frame) {
        const u32 index = frame % COUNT;
        // Each buffer is written once. Writing one again that the GPU has read makes the core catch a
        // write to a protected page, which the translator in Android's x86 emulator can't do.
        if (frame < COUNT) {
            u32* pixels = buffers[index];
            const u32 bar = index * (W / COUNT);
            // Floating point on purpose: SSE code goes through a different part of the translator.
            const float pulse = 0.5f + 0.5f * (float)index / (float)COUNT;
            const u32 back = (u32)(80.0f * pulse) << 8;
            for (u32 y = 0; y < H; ++y) {
                for (u32 x = 0; x < W; ++x) {
                    const u32 in_bar = x - bar < (u32)(W / COUNT);
                    pixels[y * W + x] = 0xFF000000u | (in_bar ? bar_colour : back);
                }
            }
        }
        imports.video_flip(video, index, 1, frame);
        imports.usleep(16000);
    }
}
