// SPDX-License-Identifier: GPL-2.0-or-later
// Our own tiny PS4 program: reads a data file from the game folder, opens the screen and draws sixteen
// pictures of a moving bar, then flips through them at 60 Hz. The bar is lime when every byte of the
// file was right, and red when it wasn't.
// Before that it loads for a few seconds the way big games do: it starts threads and gives the GPU work
// while the screen isn't open yet, so the app is drawing its own black pictures at the same time.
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
    int (*submit)(u32 count, const u32** lists, u32* sizes, const u32** ccbs, u32* ccb_sizes);
    int (*submit_done)(void);
    int (*thread_create)(void** thread, const void* attr, void* (*entry)(void*), void* arg, const char* name);
    int (*thread_join)(void* thread, void** result);
    u64 (*time)(void); // microseconds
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

enum { THREADS = 6, FILLS = 200 };

static void* worker(void* ran) {
    __atomic_add_fetch((u32*)ran, 1, __ATOMIC_SEQ_CST);
    return 0;
}

// Opens a file that isn't there. The core's log then holds the name, and with it the number.
static void say(char tag, u64 number) {
    char name[] = "/app0/say_?_000000";
    name[10] = tag;
    for (int i = 17; i >= 12; --i, number /= 10) name[i] = '0' + (char)(number % 10);
    imports.open(name, 0, 0);
}

static void load(void* room) {
    void* threads[THREADS];
    volatile u32* ran = room;
    *ran = 0;
    const u64 begun = imports.time();
    for (int i = 0; i < THREADS; ++i) imports.thread_create(&threads[i], 0, worker, room, "worker");
    for (int i = 0; i < THREADS; ++i) imports.thread_join(threads[i], 0);
    say('t', (imports.time() - begun) / 1000); // how long the threads took, in ms
    say('n', *ran);

    // Fills of the GPU's small own memory: no picture, but each one records barriers and a copy.
    u32* const list = (u32*)room + 0x4000;
    for (u32 i = 0; i < FILLS; ++i) {
        u32* p = list + 7 * i;
        p[0] = 0xC0055000u;             // DMA_DATA, 7 words
        p[1] = 1u << 20 | 2u << 29;     // to that memory, from the value in the packet
        p[2] = i, p[3] = 0;
        p[4] = (i % 64) * 256, p[5] = 0;
        p[6] = 256;
    }
    u64 lists = 0;
    const u64 until = imports.time() + 12000000;
    while (imports.time() < until) {
        const u32* lists_at[1] = {list};
        u32 sizes[1] = {FILLS * 7 * 4};
        imports.submit(1, lists_at, sizes, 0, 0);
        imports.submit_done();
        imports.usleep(500);
        ++lists;
    }
    say('g', lists);
}

__attribute__((section(".text.start"), noreturn, force_align_arg_pointer)) void start(void) {
    void* buffers[COUNT];
    s64 phys = 0;
    void* base = 0;
    imports.dmem_alloc(0, 0x100000000ll, COUNT * SIZE, 0x200000, 3, &phys);
    imports.dmem_map(&base, COUNT * SIZE, 0x33, 0, phys, 0x200000);
    for (int i = 0; i < COUNT; ++i) buffers[i] = (char*)base + (u64)i * SIZE;

    const u32 bar_colour = file_is_right(base) ? 0x97D700u : 0xE02020u;

    load(base);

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
