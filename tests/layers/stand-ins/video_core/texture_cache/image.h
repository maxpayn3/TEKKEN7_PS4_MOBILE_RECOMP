// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include "video_core/renderer_vulkan/vk_instance.h"
namespace VideoCore {
struct UniqueImage {
    UniqueImage(vk::Device device_, VmaAllocator allocator_) : device{device_}, allocator{allocator_} {}
    ~UniqueImage() { vmaDestroyImage(allocator, image, allocation); }
    void Create(const vk::ImageCreateInfo& info) {
        const VmaAllocationCreateInfo alloc{.usage = VMA_MEMORY_USAGE_AUTO};
        VkImage made{};
        const VkImageCreateInfo plain = info;
        if (vmaCreateImage(allocator, &plain, &alloc, &made, &allocation, nullptr) != VK_SUCCESS) std::abort();
        image = made;
    }
    operator vk::Image() const { return image; }
    vk::Device device;
    VmaAllocator allocator;
    VmaAllocation allocation{};
    vk::Image image{};
};
} // namespace VideoCore
