// SPDX-FileCopyrightText: Copyright 2026 CATONIX
// SPDX-License-Identifier: GPL-2.0-or-later

// Draws the same random pictures twice, once with commands that go to the driver at once and once
// through DrawWriter's thread. Both have to come out the same to the byte. Every list that a
// command got is overwritten right after the call, so a list that wasn't copied shows.

#include <algorithm>
#include <array>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <random>
#include <string>
#include <unistd.h>
#include <vector>

#include "video_core/renderer_vulkan/draw_writer.h"

using Vulkan::DrawWriter;

static int validation_errors = 0;

void assert_fail_impl() {
    std::abort();
}
[[noreturn]] void unreachable_impl() {
    std::abort();
}

static VKAPI_ATTR VkBool32 VKAPI_CALL OnMessage(VkDebugUtilsMessageSeverityFlagBitsEXT, VkDebugUtilsMessageTypeFlagsEXT,
                                                const VkDebugUtilsMessengerCallbackDataEXT* data, void*) {
    if (++validation_errors < 6) std::printf("VALIDATION %s\n", data->pMessage);
    return VK_FALSE;
}

constexpr u32 Side = 256;
constexpr const char* Vertex = R"(#version 450
layout(location=0) in vec2 place; layout(location=1) in vec4 colour; layout(location=0) out vec4 o;
void main() { gl_Position = vec4(place, 0.5, 1); o = colour; })";
constexpr const char* Fragment = R"(#version 450
layout(location=0) in vec4 colour; layout(location=0) out vec4 o;
layout(push_constant) uniform P { vec4 a; vec4 b[7]; } p;
layout(set=0, binding=0) uniform U { vec4 u; } u; layout(set=0, binding=1) uniform sampler2D t;
void main() { o = fract(colour * p.a + p.b[6] + u.u + texelFetch(t, ivec2(gl_FragCoord.xy) % 16, 0)); })";

struct Test {
    vk::PhysicalDevice physical;
    vk::Device device;
    vk::Queue queue;
    vk::CommandPool pool;
    vk::DescriptorSetLayout set_layout;
    vk::PipelineLayout layout;
    vk::Pipeline pipeline;
    vk::Image target, texture;
    vk::ImageView target_view, texture_view;
    vk::Sampler sampler;
    vk::Buffer upload, scratch, out;
    std::byte *upload_at{}, *scratch_at{}, *out_at{};

    vk::DeviceMemory Memory(vk::MemoryRequirements needs, bool seen) {
        const auto types = physical.getMemoryProperties();
        for (u32 i = 0; i < types.memoryTypeCount; ++i) {
            const auto flags = types.memoryTypes[i].propertyFlags;
            if ((needs.memoryTypeBits >> i & 1) && (!seen || (flags & vk::MemoryPropertyFlagBits::eHostCoherent))) {
                return device.allocateMemory({.allocationSize = needs.size, .memoryTypeIndex = i}).value;
            }
        }
        std::abort();
    }
    std::pair<vk::Buffer, std::byte*> Buffer(u32 size) {
        const auto buffer = device.createBuffer({.size = size, .usage = vk::BufferUsageFlagBits::eTransferSrc | vk::BufferUsageFlagBits::eTransferDst |
            vk::BufferUsageFlagBits::eVertexBuffer | vk::BufferUsageFlagBits::eIndexBuffer | vk::BufferUsageFlagBits::eUniformBuffer}).value;
        const auto memory = Memory(device.getBufferMemoryRequirements(buffer), true);
        (void)device.bindBufferMemory(buffer, memory, 0);
        return {buffer, static_cast<std::byte*>(device.mapMemory(memory, 0, size).value)};
    }
    std::pair<vk::Image, vk::ImageView> Image(u32 side) {
        const auto image = device.createImage({.imageType = vk::ImageType::e2D, .format = vk::Format::eR8G8B8A8Unorm, .extent = {side, side, 1},
            .mipLevels = 1, .arrayLayers = 1, .samples = vk::SampleCountFlagBits::e1, .usage = vk::ImageUsageFlagBits::eColorAttachment |
            vk::ImageUsageFlagBits::eTransferSrc | vk::ImageUsageFlagBits::eTransferDst | vk::ImageUsageFlagBits::eSampled}).value;
        (void)device.bindImageMemory(image, Memory(device.getImageMemoryRequirements(image), false), 0);
        return {image, device.createImageView({.image = image, .viewType = vk::ImageViewType::e2D, .format = vk::Format::eR8G8B8A8Unorm,
            .subresourceRange = {vk::ImageAspectFlagBits::eColor, 0, 1, 0, 1}}).value};
    }
    vk::ShaderModule Shader(const char* code, const char* kind) {
        const auto file = std::filesystem::temp_directory_path() / ("writer-" + std::to_string(getpid()) + "." + kind);
        std::ofstream{file} << code;
        if (std::system(("glslangValidator -V --quiet --target-env vulkan1.3 -o " + file.string() + ".spv " + file.string()).c_str()) != 0) std::abort();
        std::ifstream in{file.string() + ".spv", std::ios::binary};
        std::string spirv{std::istreambuf_iterator<char>{in}, {}};
        return device.createShaderModule({.codeSize = spirv.size(), .pCode = reinterpret_cast<const u32*>(spirv.data())}).value;
    }

    void Prepare();
    void Record(vk::CommandBuffer cmdbuf, u32 seed);
};

void Test::Prepare() {
    pool = device.createCommandPool({.flags = vk::CommandPoolCreateFlagBits::eResetCommandBuffer}).value;
    std::tie(target, target_view) = Image(Side);
    std::tie(texture, texture_view) = Image(16);
    std::tie(upload, upload_at) = Buffer(1 << 20);
    std::tie(scratch, scratch_at) = Buffer(1 << 20);
    std::tie(out, out_at) = Buffer(Side * Side * 4);
    std::mt19937 random{7};
    for (u32 i = 0; i < 1 << 18; ++i) {
        const float value = float(random() % 2048) / 1024.0f - 1.0f;
        std::memcpy(upload_at + i * 4, &value, 4);
    }
    sampler = device.createSampler({}).value;
    const std::array bindings{
        vk::DescriptorSetLayoutBinding{.binding = 0, .descriptorType = vk::DescriptorType::eUniformBuffer, .descriptorCount = 1, .stageFlags = vk::ShaderStageFlagBits::eFragment},
        vk::DescriptorSetLayoutBinding{.binding = 1, .descriptorType = vk::DescriptorType::eCombinedImageSampler, .descriptorCount = 1, .stageFlags = vk::ShaderStageFlagBits::eFragment}};
    set_layout = device.createDescriptorSetLayout({.flags = vk::DescriptorSetLayoutCreateFlagBits::ePushDescriptorKHR, .bindingCount = 2, .pBindings = bindings.data()}).value;
    const vk::PushConstantRange range{vk::ShaderStageFlagBits::eFragment, 0, 128};
    layout = device.createPipelineLayout({.setLayoutCount = 1, .pSetLayouts = &set_layout, .pushConstantRangeCount = 1, .pPushConstantRanges = &range}).value;
    const std::array stages{
        vk::PipelineShaderStageCreateInfo{.stage = vk::ShaderStageFlagBits::eVertex, .module = Shader(Vertex, "vert"), .pName = "main"},
        vk::PipelineShaderStageCreateInfo{.stage = vk::ShaderStageFlagBits::eFragment, .module = Shader(Fragment, "frag"), .pName = "main"}};
    const std::array inputs{vk::VertexInputBindingDescription{0, 8}, vk::VertexInputBindingDescription{1, 16}};
    const std::array attributes{vk::VertexInputAttributeDescription{0, 0, vk::Format::eR32G32Sfloat}, vk::VertexInputAttributeDescription{1, 1, vk::Format::eR32G32B32A32Sfloat}};
    const vk::PipelineVertexInputStateCreateInfo vertex_input{.vertexBindingDescriptionCount = 2, .pVertexBindingDescriptions = inputs.data(), .vertexAttributeDescriptionCount = 2, .pVertexAttributeDescriptions = attributes.data()};
    const vk::PipelineInputAssemblyStateCreateInfo assembly{.topology = vk::PrimitiveTopology::eTriangleList};
    const vk::PipelineViewportStateCreateInfo viewport{};
    const vk::PipelineRasterizationStateCreateInfo raster{.lineWidth = 1};
    const vk::PipelineMultisampleStateCreateInfo samples{.rasterizationSamples = vk::SampleCountFlagBits::e1};
    const vk::PipelineColorBlendAttachmentState blend{.blendEnable = true, .srcColorBlendFactor = vk::BlendFactor::eConstantColor, .dstColorBlendFactor = vk::BlendFactor::eOneMinusConstantColor,
        .srcAlphaBlendFactor = vk::BlendFactor::eOne, .colorWriteMask = vk::ColorComponentFlags{0xf}};
    const vk::PipelineColorBlendStateCreateInfo blending{.attachmentCount = 1, .pAttachments = &blend};
    const std::array dynamic{vk::DynamicState::eViewportWithCount, vk::DynamicState::eScissorWithCount, vk::DynamicState::eBlendConstants, vk::DynamicState::eCullMode,
                             vk::DynamicState::eFrontFace, vk::DynamicState::eLineWidth, vk::DynamicState::eVertexInputBindingStride};
    const vk::PipelineDynamicStateCreateInfo dynamics{.dynamicStateCount = u32(dynamic.size()), .pDynamicStates = dynamic.data()};
    const vk::Format format = vk::Format::eR8G8B8A8Unorm;
    const vk::PipelineRenderingCreateInfo rendering{.colorAttachmentCount = 1, .pColorAttachmentFormats = &format};
    pipeline = device.createGraphicsPipeline({}, {.pNext = &rendering, .stageCount = 2, .pStages = stages.data(), .pVertexInputState = &vertex_input, .pInputAssemblyState = &assembly,
        .pViewportState = &viewport, .pRasterizationState = &raster, .pMultisampleState = &samples, .pColorBlendState = &blending, .pDynamicState = &dynamics, .layout = layout}).value;
}

template <typename T>
static void Spoil(T& list) {
    std::memset(static_cast<void*>(&list), 0xee, sizeof(list));
}

void Test::Record(vk::CommandBuffer cmdbuf, u32 seed) {
    std::mt19937 random{seed};
    const auto below = [&](u32 n) { return u32(random() % n); };
    const auto part = [&] { return float(random() % 1000) / 1000.0f; };
    const vk::ImageSubresourceRange all{vk::ImageAspectFlagBits::eColor, 0, 1, 0, 1};
    const auto barrier = [&](vk::Image image, vk::ImageLayout from, vk::ImageLayout to) {
        std::array barriers{vk::ImageMemoryBarrier2{.srcStageMask = vk::PipelineStageFlagBits2::eAllCommands, .srcAccessMask = vk::AccessFlagBits2::eMemoryWrite,
            .dstStageMask = vk::PipelineStageFlagBits2::eAllCommands, .dstAccessMask = vk::AccessFlagBits2::eMemoryRead | vk::AccessFlagBits2::eMemoryWrite,
            .oldLayout = from, .newLayout = to, .image = image, .subresourceRange = all}};
        cmdbuf.pipelineBarrier2(vk::DependencyInfo{.imageMemoryBarrierCount = 1, .pImageMemoryBarriers = barriers.data()});
        Spoil(barriers);
    };
    (void)cmdbuf.begin(vk::CommandBufferBeginInfo{.flags = vk::CommandBufferUsageFlagBits::eOneTimeSubmit});
    barrier(target, vk::ImageLayout::eUndefined, vk::ImageLayout::eTransferDstOptimal);
    barrier(texture, vk::ImageLayout::eUndefined, vk::ImageLayout::eTransferDstOptimal);
    cmdbuf.clearColorImage(target, vk::ImageLayout::eTransferDstOptimal, vk::ClearColorValue{std::array{part(), part(), part(), 1.0f}}, all);
    // More pieces than fit into one block, in random order.
    cmdbuf.fillBuffer(scratch, 0, VK_WHOLE_SIZE, seed);
    const auto memory = [&] {
        cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eAllCommands, vk::PipelineStageFlagBits::eAllCommands, {},
            vk::MemoryBarrier{.srcAccessMask = vk::AccessFlagBits::eMemoryWrite, .dstAccessMask = vk::AccessFlagBits::eMemoryRead | vk::AccessFlagBits::eMemoryWrite}, {}, {});
    };
    memory();
    std::vector<vk::BufferCopy> pieces;
    for (u32 i = 0; i < (seed % 30 == 0 ? 9000u : 40u); ++i) pieces.push_back({below(1 << 14) * 32ull, i * 64ull, 32});
    cmdbuf.copyBuffer(upload, scratch, pieces);
    std::memset(static_cast<void*>(pieces.data()), 0xee, pieces.size() * sizeof(pieces[0]));
    memory();
    std::vector<vk::BufferImageCopy> tiles;
    for (u32 i = 0; i < 16; ++i) tiles.push_back({.bufferOffset = i * 64ull * 4, .imageSubresource = {vk::ImageAspectFlagBits::eColor, 0, 0, 1}, .imageOffset = {s32(i % 4 * 4), s32(i / 4 * 4), 0}, .imageExtent = {4, 4, 1}});
    cmdbuf.copyBufferToImage(scratch, texture, vk::ImageLayout::eTransferDstOptimal, tiles);
    std::memset(static_cast<void*>(tiles.data()), 0xee, tiles.size() * sizeof(tiles[0]));
    barrier(texture, vk::ImageLayout::eTransferDstOptimal, vk::ImageLayout::eShaderReadOnlyOptimal);
    barrier(target, vk::ImageLayout::eTransferDstOptimal, vk::ImageLayout::eColorAttachmentOptimal);
    cmdbuf.bindPipeline(vk::PipelineBindPoint::eGraphics, pipeline);
    for (u32 scope = 0; scope < 6; ++scope) {
        std::array attachments{vk::RenderingAttachmentInfo{.imageView = target_view, .imageLayout = vk::ImageLayout::eColorAttachmentOptimal, .loadOp = vk::AttachmentLoadOp::eLoad, .storeOp = vk::AttachmentStoreOp::eStore}};
        cmdbuf.beginRendering({.renderArea = {{0, 0}, {Side, Side}}, .layerCount = 1, .colorAttachmentCount = 1, .pColorAttachments = attachments.data()});
        Spoil(attachments);
        std::array clear{vk::ClearAttachment{.aspectMask = vk::ImageAspectFlagBits::eColor, .clearValue = {.color = vk::ClearColorValue{std::array{part(), part(), part(), 1.0f}}}}};
        std::array area{vk::ClearRect{.rect = {{s32(below(200)), s32(below(200))}, {1 + below(56), 1 + below(56)}}, .layerCount = 1}};
        cmdbuf.clearAttachments(clear, area);
        Spoil(clear);
        Spoil(area);
        for (u32 draw = 0; draw < 120; ++draw) {
            std::array ports{vk::Viewport{part() * 100, part() * 100, 20 + part() * 130, 20 + part() * 130, 0, 1}};
            std::array scissors{vk::Rect2D{{s32(below(100)), s32(below(100))}, {1 + below(150), 1 + below(150)}}};
            std::array<float, 4> weights{part(), part(), part(), part()};
            std::array<float, 32> constants;
            for (auto& value : constants) value = part();
            cmdbuf.setViewportWithCount(ports);
            cmdbuf.setScissorWithCount(scissors);
            cmdbuf.setBlendConstants(weights.data());
            cmdbuf.setCullMode(vk::CullModeFlags{below(3)});
            cmdbuf.setFrontFace(below(2) ? vk::FrontFace::eClockwise : vk::FrontFace::eCounterClockwise);
            cmdbuf.setLineWidth(1);
            cmdbuf.pushConstants(layout, vk::ShaderStageFlagBits::eFragment, 0, 128, constants.data());
            std::array uniform{vk::DescriptorBufferInfo{scratch, below(1000) * 256ull, 16}};
            std::array image{vk::DescriptorImageInfo{sampler, texture_view, vk::ImageLayout::eShaderReadOnlyOptimal}};
            // The list of the other kind points nowhere, as it does in our own code.
            std::array writes{vk::WriteDescriptorSet{.dstBinding = 0, .descriptorCount = 1, .descriptorType = vk::DescriptorType::eUniformBuffer, .pBufferInfo = uniform.data()},
                              vk::WriteDescriptorSet{.dstBinding = 1, .descriptorCount = 1, .descriptorType = vk::DescriptorType::eCombinedImageSampler, .pImageInfo = image.data(), .pBufferInfo = reinterpret_cast<vk::DescriptorBufferInfo*>(16)}};
            cmdbuf.pushDescriptorSetKHR(vk::PipelineBindPoint::eGraphics, layout, 0, writes);
            std::array<vk::Buffer, 2> buffers{upload, upload};
            std::array<vk::DeviceSize, 2> offsets{below(4096) * 8ull, below(4096) * 16ull}, sizes{4096, 8192}, strides{8, 16};
            cmdbuf.bindVertexBuffers2(0, buffers, offsets, sizes, strides);
            Spoil(ports), Spoil(scissors), Spoil(weights), Spoil(constants), Spoil(uniform), Spoil(image), Spoil(writes);
            Spoil(buffers), Spoil(offsets), Spoil(sizes), Spoil(strides);
            cmdbuf.draw(3 + below(4) * 3, 1, below(60) * 3, 0);
        }
        cmdbuf.endRendering();
        barrier(target, vk::ImageLayout::eColorAttachmentOptimal, vk::ImageLayout::eColorAttachmentOptimal);
    }
    barrier(target, vk::ImageLayout::eColorAttachmentOptimal, vk::ImageLayout::eTransferSrcOptimal);
    std::array copy{vk::BufferImageCopy{.imageSubresource = {vk::ImageAspectFlagBits::eColor, 0, 0, 1}, .imageExtent = {Side, Side, 1}}};
    cmdbuf.copyImageToBuffer(target, vk::ImageLayout::eTransferSrcOptimal, out, copy);
    Spoil(copy);
    memory();
    (void)cmdbuf.end();
}

int main() {
    VULKAN_HPP_DEFAULT_DISPATCHER.init();
    const vk::ApplicationInfo app{.apiVersion = VK_API_VERSION_1_3};
    const char* const layer = "VK_LAYER_KHRONOS_validation";
    const char* const debug = VK_EXT_DEBUG_UTILS_EXTENSION_NAME;
    const auto root = vk::createInstance({.pApplicationInfo = &app, .enabledLayerCount = 1, .ppEnabledLayerNames = &layer, .enabledExtensionCount = 1, .ppEnabledExtensionNames = &debug}).value;
    VULKAN_HPP_DEFAULT_DISPATCHER.init(root);
    (void)root.createDebugUtilsMessengerEXT({.messageSeverity = vk::DebugUtilsMessageSeverityFlagBitsEXT::eError, .messageType = vk::DebugUtilsMessageTypeFlagBitsEXT::eValidation,
        .pfnUserCallback = reinterpret_cast<decltype(vk::DebugUtilsMessengerCreateInfoEXT::pfnUserCallback)>(OnMessage)});
    Test test;
    test.physical = root.enumeratePhysicalDevices().value.at(0);
    const float priority = 1.0f;
    const vk::DeviceQueueCreateInfo queue{.queueFamilyIndex = 0, .queueCount = 1, .pQueuePriorities = &priority};
    vk::PhysicalDeviceVulkan13Features v13{.synchronization2 = true, .dynamicRendering = true};
    vk::PhysicalDeviceVulkan12Features v12{.pNext = &v13, .timelineSemaphore = true};
    const char* const push = VK_KHR_PUSH_DESCRIPTOR_EXTENSION_NAME;
    test.device = test.physical.createDevice({.pNext = &v12, .queueCreateInfoCount = 1, .pQueueCreateInfos = &queue, .enabledExtensionCount = 1, .ppEnabledExtensionNames = &push}).value;
    VULKAN_HPP_DEFAULT_DISPATCHER.init(test.device);
    auto& writer = DrawWriter::Instance();
    writer.Install();
    if (!writer.IsOn()) return 1;
    test.queue = test.device.getQueue(0, 0);
    test.Prepare();
    const auto cmdbufs = test.device.allocateCommandBuffers({.commandPool = test.pool, .commandBufferCount = 2}).value;
    const vk::SemaphoreTypeCreateInfo timeline{.semaphoreType = vk::SemaphoreType::eTimeline};
    const auto semaphore = test.device.createSemaphore({.pNext = &timeline}).value;
    std::vector<std::byte> first(Side * Side * 4);
    u32 different = 0, plain = 0;
    constexpr u32 Rounds = 60;
    for (u32 round = 0; round < Rounds; ++round) {
        writer.SetBuffers(nullptr, nullptr);
        test.Record(cmdbufs[0], round);
        (void)test.queue.submit(vk::SubmitInfo{.commandBufferCount = 1, .pCommandBuffers = &cmdbufs[0]});
        (void)test.queue.waitIdle();
        std::memcpy(first.data(), test.out_at, first.size());
        plain += std::ranges::count(first, first[0]) > int(first.size() / 2);
        std::memset(test.out_at, 0, first.size());

        // As the scheduler does it: the submission goes through the writer too, and this thread
        // waits for the GPU while it may not have been made yet.
        writer.SetBuffers(cmdbufs[1], nullptr);
        test.Record(cmdbufs[1], round);
        writer.PutAlone([queue = test.queue, cmdbuf = cmdbufs[1], semaphore, tick = u64{round} + 1] {
            const vk::TimelineSemaphoreSubmitInfo ticks{.signalSemaphoreValueCount = 1, .pSignalSemaphoreValues = &tick};
            (void)queue.submit(vk::SubmitInfo{.pNext = &ticks, .commandBufferCount = 1, .pCommandBuffers = &cmdbuf, .signalSemaphoreCount = 1, .pSignalSemaphores = &semaphore});
            DrawWriter::Instance().NoteSubmitted(tick);
        });
        writer.Send();
        const u64 tick = round + 1;
        if (round % 2) writer.WaitUntilSubmitted(tick);
        if (round % 3 == 0) (void)test.queue.waitIdle(); // has to see the submission
        else (void)test.device.waitSemaphores({.semaphoreCount = 1, .pSemaphores = &semaphore, .pValues = &tick}, ~u64{0});
        different += std::memcmp(first.data(), test.out_at, first.size()) != 0;
    }
    (void)test.device.waitIdle();
    writer.Stop();
    const bool right = different == 0 && plain == 0 && validation_errors == 0;
    std::printf("CHECK %s second drawing thread: %u of %u pictures differ, %u empty ones, %d validation errors\n", right ? "PASS" : "FAIL", different, Rounds, plain, validation_errors);
    std::fflush(stdout);
    std::_Exit(right ? 0 : 1);
}
