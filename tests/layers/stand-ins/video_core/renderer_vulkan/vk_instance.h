// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include "video_core/renderer_vulkan/vk_common.h"
#include <vk_mem_alloc.h>
namespace Vulkan {
class Instance {
public:
    vk::Device device;
    vk::PhysicalDevice physical;
    VmaAllocator allocator{};
    vk::Device GetDevice() const { return device; }
    vk::PhysicalDevice GetPhysicalDevice() const { return physical; }
    u32 GetGraphicsQueueFamilyIndex() const { return 0; }
    VmaAllocator GetAllocator() const { return allocator; }
    bool IsShaderOutputLayerSupported() const { return true; }
    bool IsGeometryStageSupported() const { return true; }
};
} // namespace Vulkan
