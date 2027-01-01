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
    int (*fiber_init)(void* fiber, const char* name, void (*entry)(u64, u64), u64 arg, void* stack, u64 size,
                      const void* options, u32 version);
    int (*fiber_finalize)(void* fiber);
    int (*fiber_run)(void* fiber, u64 arg, u64* returned);
    int (*fiber_switch)(void* fiber, u64 arg, u64* arg_when_back);
    int (*fiber_self)(void** fiber);
    int (*fiber_return)(u64 value, u64* arg_when_back);
    int (*sound_create)(const void* options, const void* allocator, u64* handle);
    int (*not_there)(void); // a library function that doesn't exist: answers with an error
    int (*load_module)(int id);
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

// The launcher's settings for the game stand where the game looks for them, and can't be changed.
static u64 settings_work(unsigned char* room) {
    static const char name[] = "/app0/tekkengame/saved/config/ps4/engine.ini";
    static const char start[] = "[SystemSettings]\nr.StaticMeshLODDistanceScale=2\nr.ShadowQuality=2\n"; // Background quality: Low
    const int file = imports.open(name, 0, 0);
    if (file < 0) return 1;
    if (imports.read(file, room, sizeof(start) - 1) != sizeof(start) - 1) return 2;
    imports.close(file);
    for (u32 i = 0; i < sizeof(start) - 1; ++i) if (room[i] != start[i]) return 3;
    if (imports.open(name, 0x601, 0777) >= 0) return 4; // write, create, empty
    if (imports.open("/app0/tekkengame/saved/config/ps4/game.ini", 0, 0) >= 0) return 5;
    return 9;
}

enum { THREADS = 6, FILLS = 200 };

static void* worker(void* ran) {
    __atomic_add_fetch((u32*)ran, 1, __ATOMIC_SEQ_CST);
    return 0;
}

// Jobs on stacks of their own, the way big games split their work. A fiber has to find everything as it left
// it: its stack, its registers and its floating point numbers, also when another thread carries it on.
enum { FIBER = 256, STACK = 0x4000, TURNS = 300 };

struct fibers {
    _Alignas(16) char a[FIBER], b[FIBER], alone[FIBER];
    _Alignas(16) char stack_a[STACK], stack_b[STACK];
    u64 worker_result;
    int worker_status;
};

static __attribute__((noinline)) u64 deep_return(u64 depth, u64 value) {
    volatile u64 kept = value ^ depth;
    u64 next = 0;
    if (depth == 0) imports.fiber_return(value, &next);
    else next = deep_return(depth - 1, value);
    return next + (kept ^ depth) - value; // 0 is added when the stack is whole
}

// Gives back the running sum of what it was sent, from a few calls down.
static void adder(u64 start, u64 arg) {
    u64 sum = start;
    double half = 0.5 * (double)start;
    for (;;) {
        sum += arg;
        half += 0.5 * (double)arg;
        arg = deep_return(sum % 5, sum + ((u64)(2.0 * half) == sum ? 0 : 1000000));
    }
}

// a hands on to b, b hands back to a, a goes back to the thread.
static void first(u64 other, u64 arg) {
    for (;;) {
        u64 back = 0;
        imports.fiber_switch((void*)other, arg * 2, &back);
        void* self = 0;
        imports.fiber_self(&self);
        imports.fiber_return(self == (char*)other - FIBER ? back : 0, &arg);
    }
}

static void second(u64 other, u64 arg) {
    for (;;) imports.fiber_switch((void*)other, arg + 1, &arg);
}

static void without_stack(u64 start, u64 arg) {
    imports.fiber_return(start * arg, 0);
}

static void* fiber_worker(void* room) {
    struct fibers* const f = room;
    f->worker_status = imports.fiber_run(f->a, 7, &f->worker_result);
    return 0;
}

static int fibers_work(struct fibers* f) {
    u64 got = 0, want = 100;
    int ok = imports.fiber_init(f->a, "adder", adder, want, f->stack_a, STACK, 0, 0x05050001) == 0;
    for (u64 i = 1; ok && i <= TURNS; ++i) {
        want += i;
        ok &= imports.fiber_run(f->a, i, &got) == 0 && got == want;
    }
    if (!ok) return 1;
    void* thread = 0; // the paused fiber goes on in another thread
    imports.thread_create(&thread, 0, fiber_worker, f, "fibers");
    imports.thread_join(thread, 0);
    if (f->worker_status != 0 || f->worker_result != want + 7) return 2;
    if (imports.fiber_run(f->a, 1, &got) != 0 || got != want + 8) return 3;
    if (imports.fiber_finalize(f->a) != 0) return 4;

    ok = imports.fiber_init(f->a, "first", first, (u64)f->b, f->stack_a, STACK, 0, 0x05050001) == 0;
    ok &= imports.fiber_init(f->b, "second", second, (u64)f->a, f->stack_b, STACK, 0, 0x05050001) == 0;
    for (u64 i = 1; ok && i <= TURNS; ++i) ok &= imports.fiber_run(f->a, i, &got) == 0 && got == 2 * i + 1;
    if (!ok) return 5;

    ok = imports.fiber_init(f->alone, "alone", without_stack, 6, 0, 0, 0, 0x05050001) == 0;
    ok &= imports.fiber_run(f->alone, 7, &got) == 0 && got == 42;
    return ok ? 9 : 6;
}

// The sound library asks the game itself for its memory: library code that calls back into game code.
struct sound_buffer { void* at; u64 size, reserved[5], user; };

static int give_memory(struct sound_buffer* buffer) {
    imports.not_there();
    char* const room = (char*)buffer->user;
    *(u64*)room += 1;
    buffer->at = room + 0x100;
    return buffer->size <= 0x10000 ? 0 : -1;
}

static int take_memory(struct sound_buffer* buffer) {
    return buffer->at ? 0 : -1;
}

static int sound_works(void* room) {
    *(u64*)room = 0;
    if (imports.load_module(0xB) != 0) return 2; // the sound library is only there once a game asks for it
    const struct { int (*give)(struct sound_buffer*); int (*take)(struct sound_buffer*); u64 user; } allocator =
        {give_memory, take_memory, (u64)room};
    u64 handle = 0;
    const int result = imports.sound_create(0, &allocator, &handle);
    return result == 0 && handle != 0 && *(u64*)room == 1 ? 9 : 1;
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

    say('f', fibers_work(room)); // 9 when all of it works, else the step that didn't
    say('a', sound_works(room));
    say('c', settings_work(room));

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
