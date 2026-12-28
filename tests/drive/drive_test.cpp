// SPDX-FileCopyrightText: Copyright 2026 CATONIX
// SPDX-License-Identifier: GPL-2.0-or-later

// Pulls a make-believe drive out while threads read from it. No read may fail or give wrong bytes.
// Build with the folder of stand-in headers first: see the workflow.

#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <filesystem>
#include <random>
#include <thread>
#include <vector>

#include "common/io_file.h"

namespace fs = std::filesystem;
using Common::FS::FileAccessMode;
using Common::FS::IOFile;

namespace {

constexpr size_t FileSize = 3 * 1024 * 1024 + 123;
std::atomic<int> lost{0}, back{0}, wrong{0}, reads{0};

unsigned char ByteAt(size_t i) {
    return static_cast<unsigned char>(i * 2654435761u >> 13);
}

void Reader(const fs::path& path, unsigned seed, const std::atomic<bool>& stop) {
    std::mt19937 random{seed};
    IOFile file{path, FileAccessMode::Read};
    if (!file.IsOpen() || file.GetSize() != FileSize) {
        ++wrong;
        return;
    }
    std::vector<unsigned char> data(200'000);
    while (!stop) {
        if (random() % 16 == 0) {
            file.Open(path, FileAccessMode::Read);
        }
        const size_t at = random() % (FileSize + 1000);
        const size_t want = random() % data.size();
        const size_t due = at >= FileSize ? 0 : std::min(want, FileSize - at);
        // Two reads in a row, so that the second one goes on where the first one stopped.
        const size_t first = want / 3;
        if (!file.Seek(at)) {
            ++wrong;
        }
        size_t got = file.ReadRaw<unsigned char>(data.data(), first);
        got += file.ReadRaw<unsigned char>(data.data() + got, want - first);
        bool same = got == due && file.Tell() == static_cast<long>(at + got);
        for (size_t i = 0; i < got && same; ++i) {
            same = data[i] == ByteAt(at + i);
        }
        wrong += !same;
        ++reads;
    }
}

} // namespace

int main(int, char** argv) {
    const fs::path base = argv[1];
    const fs::path drive = base / "drive", gone = base / "gone";
    fs::create_directories(drive);
    for (const char* name : {"eboot.bin", "data.bin"}) {
        std::vector<unsigned char> bytes(FileSize);
        for (size_t i = 0; i < bytes.size(); ++i) {
            bytes[i] = ByteAt(i);
        }
        std::FILE* f = std::fopen((drive / name).c_str(), "wb");
        std::fwrite(bytes.data(), 1, bytes.size(), f);
        std::fclose(f);
    }
    Common::FS::SetDriveWatch({drive, [](int error) { return error == EIO; },
                               [](bool is_lost, int) { ++(is_lost ? lost : back); }});
    if (Common::FS::WaitIfDriveGone() || lost != 0) {
        std::puts("FAIL: a drive that is there counts as gone");
        return 1;
    }
    IOFile missing{drive / "no-such-file", FileAccessMode::Read};
    if (missing.IsOpen() || lost != 0) {
        std::puts("FAIL: a missing file");
        return 1;
    }

    std::atomic<bool> stop{false};
    std::vector<std::thread> threads;
    for (unsigned i = 0; i < 6; ++i) {
        threads.emplace_back(Reader, drive / (i % 2 ? "data.bin" : "eboot.bin"), i, std::cref(stop));
    }
    constexpr int Pulls = 4;
    for (int i = 0; i < Pulls; ++i) {
        std::this_thread::sleep_for(std::chrono::milliseconds{150});
        fs::rename(drive, gone);
        std::thread finds{[] { Common::FS::WaitIfDriveGone(); }};
        std::this_thread::sleep_for(std::chrono::milliseconds{400});
        const int before = reads;
        std::this_thread::sleep_for(std::chrono::milliseconds{200});
        if (reads != before) {
            std::puts("FAIL: reads go on without the drive");
            return 1;
        }
        fs::rename(gone, drive);
        finds.join();
        const int resumed = reads;
        for (int waited = 0; reads < resumed + 50; ++waited) {
            std::this_thread::sleep_for(std::chrono::milliseconds{100});
            if (waited == 100) {
                std::puts("FAIL: reads did not go on");
                return 1;
            }
        }
    }
    stop = true;
    for (auto& thread : threads) {
        thread.join();
    }
    std::printf("%s: %d reads, %d wrong, lost %d times, back %d times\n",
                wrong == 0 && lost == Pulls && back == Pulls ? "PASS" : "FAIL", reads.load(),
                wrong.load(), lost.load(), back.load());
    return wrong == 0 && lost == Pulls && back == Pulls ? 0 : 1;
}
