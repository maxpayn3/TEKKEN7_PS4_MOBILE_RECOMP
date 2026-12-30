// SPDX-FileCopyrightText: Copyright 2026 CATONIX
// SPDX-License-Identifier: GPL-2.0-or-later
// Does the check tell flying pieces from memory that holds something else?
#include <cstdio>
#include <random>
#include <vector>

#include "video_core/renderer_vulkan/mesh_particles.h"

using Vulkan::MeshParticle;

int main() {
    std::mt19937 random{7};
    std::uniform_real_distribution<float> some{-1.f, 1.f}, share{0.f, 1.f};
    const auto make = [&] {
        // A turn from a quaternion, a size, and a place far out on the stage.
        float q[4], length = 0.f;
        for (float& part : q) {
            part = some(random);
            length += part * part;
        }
        for (float& part : q) {
            part /= std::sqrt(length);
        }
        const auto [x, y, z, w] = q;
        const float turn[3][3] = {
            {1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)},
            {2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)},
            {2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)},
        };
        MeshParticle piece{};
        const float sizes[3] = {share(random) * 200, share(random) * 200, share(random) * 200};
        for (int row = 0; row < 3; ++row) {
            for (int column = 0; column < 3; ++column) {
                piece.rows[row][column] = turn[row][column] * sizes[column];
            }
            piece.rows[row][3] = some(random) * 30000;
        }
        for (float& value : piece.colour) {
            value = share(random) * 20;
        }
        for (float& value : piece.velocity) {
            value = some(random) * 300;
        }
        piece.life = share(random);
        return piece;
    };
    int failed = 0;
    std::vector<MeshParticle> pieces(20000);
    for (auto& piece : pieces) {
        piece = make();
        failed += !Vulkan::IsMeshParticle(piece);
    }
    std::printf("%d of %zu right ones refused\n", failed, pieces.size());
    failed += !Vulkan::AreMeshParticles(pieces.data(), 512);
    // The same memory, read from the wrong place.
    const auto* const bytes = reinterpret_cast<const unsigned char*>(pieces.data());
    for (unsigned shift = 16; shift < sizeof(MeshParticle); shift += 16) {
        int taken = 0;
        for (std::size_t i = 0; i + 4 < pieces.size(); i += 2) {
            taken += Vulkan::AreMeshParticles(bytes + i * sizeof(MeshParticle) + shift, 2);
        }
        std::printf("%u bytes off: %d of 10000 taken\n", shift, taken);
        failed += taken > 50;
    }
    // Shrunk to nothing is right, numbers that are none are not.
    MeshParticle none{};
    failed += !Vulkan::IsMeshParticle(none);
    none.rows[1][1] = NAN;
    failed += Vulkan::IsMeshParticle(none);
    // One squeezed piece among many is still a draw of pieces.
    pieces[5].rows[0] = pieces[5].rows[1];
    failed += Vulkan::CountOthers(pieces.data(), 30) != 1;
    failed += !Vulkan::AreMeshParticles(pieces.data(), 30);
    std::puts(failed ? "CHECK FAIL flying pieces" : "CHECK PASS flying pieces");
    return failed != 0;
}
