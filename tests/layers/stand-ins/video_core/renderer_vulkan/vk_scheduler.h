// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <functional>
#include <utility>
#include <vector>
#include "video_core/renderer_vulkan/vk_common.h"
namespace Vulkan {
struct DynamicState {
    void Invalidate() {}
};
class Scheduler {
public:
    vk::Device device;
    vk::Queue queue;
    vk::CommandBuffer cmdbuf;
    DynamicState state;
    std::vector<std::function<void()>> later;
    template <typename Func>
    void DeferOperation(Func&& func) { later.emplace_back(std::forward<Func>(func)); }
    void Begin() { (void)cmdbuf.begin(vk::CommandBufferBeginInfo{.flags = vk::CommandBufferUsageFlagBits::eOneTimeSubmit}); }
    void EndRendering() {}
    vk::CommandBuffer CommandBuffer() { return cmdbuf; }
    DynamicState& GetDynamicState() { return state; }
    void Finish() {
        (void)cmdbuf.end();
        const vk::SubmitInfo info{.commandBufferCount = 1, .pCommandBuffers = &cmdbuf};
        (void)queue.submit(info);
        (void)device.waitIdle();
        Begin();
        for (const auto& func : std::exchange(later, {})) func();
    }
};
} // namespace Vulkan
