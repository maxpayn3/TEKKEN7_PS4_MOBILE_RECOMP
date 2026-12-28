// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <span>
#include "common/types.h"
#include "video_core/renderer_vulkan/vk_instance.h"
namespace Vulkan { class Scheduler; }
namespace VideoCore {
enum class MemoryUsage { Download };
class Buffer {
public:
    Buffer(const Vulkan::Instance& instance, Vulkan::Scheduler&, MemoryUsage, VAddr, vk::BufferUsageFlags usage, u64 size) : allocator{instance.GetAllocator()}, bytes{size} {
        const VkBufferCreateInfo info = vk::BufferCreateInfo{.size = size, .usage = usage};
        const VmaAllocationCreateInfo alloc{.flags = VMA_ALLOCATION_CREATE_MAPPED_BIT | VMA_ALLOCATION_CREATE_HOST_ACCESS_RANDOM_BIT, .usage = VMA_MEMORY_USAGE_AUTO};
        VmaAllocationInfo out;
        VkBuffer made;
        if (vmaCreateBuffer(allocator, &info, &alloc, &made, &buffer.allocation, &out) != VK_SUCCESS) std::abort();
        buffer.buffer = made;
        mapped_data = {static_cast<u8*>(out.pMappedData), size};
    }
    ~Buffer() { vmaDestroyBuffer(allocator, buffer.buffer, buffer.allocation); }
    vk::Buffer Handle() const { return buffer.buffer; }
    size_t SizeBytes() const { return bytes; }
    VmaAllocator allocator;
    u64 bytes;
    bool is_coherent{};
    std::span<u8> mapped_data;
    struct { vk::Buffer buffer; VmaAllocation allocation; } buffer;
};
} // namespace VideoCore
