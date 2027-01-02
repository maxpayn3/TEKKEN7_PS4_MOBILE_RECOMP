// SPDX-FileCopyrightText: Copyright 2026 CATONIX
// SPDX-License-Identifier: GPL-2.0-or-later

// Runs the app's start-up test for layered draws, and the file that keeps compiled pipelines, on a
// Vulkan driver of this computer (Mesa's lavapipe has layered draws, the emulated phone has not).

#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <thread>

#include <fmt/format.h>
#include <unistd.h>

#include "platform/catonix/drop_form.h"
#include "video_core/renderer_vulkan/depth_check.h"
#include "video_core/renderer_vulkan/layer_check.h"
#include "video_core/renderer_vulkan/pass_clock.h"
#include "video_core/renderer_vulkan/pipeline_store.h"
#include "video_core/renderer_vulkan/seen_watch.h"
#include "video_core/renderer_vulkan/vk_instance.h"
#include "video_core/renderer_vulkan/vk_scheduler.h"
#include "video_core/renderer_vulkan/vk_shader_util.h"

static int validation_errors = 0;

void assert_fail_impl() {
    std::abort();
}
[[noreturn]] void unreachable_impl() {
    std::abort();
}

vk::ShaderModule Vulkan::Compile(std::string_view code, vk::ShaderStageFlagBits stage, vk::Device device,
                                 std::vector<std::string> defines) {
    const std::string kind = stage == vk::ShaderStageFlagBits::eVertex ? "vert" : "frag";
    const auto dir = std::filesystem::temp_directory_path() / fmt::format("layers-{}", getpid());
    std::filesystem::create_directories(dir);
    std::ofstream{dir / "in"} << code;
    std::string command = "glslangValidator -V --quiet --target-env vulkan1.3 -S " + kind;
    for (const auto& define : defines) command += " -D" + define;
    command += fmt::format(" -o {}/out {}/in", dir.string(), dir.string());
    if (std::system(command.c_str()) != 0) std::abort();
    std::ifstream in{dir / "out", std::ios::binary};
    std::string spirv{std::istreambuf_iterator<char>{in}, {}};
    return device.createShaderModule({.codeSize = spirv.size(), .pCode = reinterpret_cast<const u32*>(spirv.data())}).value;
}

static VKAPI_ATTR VkBool32 VKAPI_CALL OnMessage(VkDebugUtilsMessageSeverityFlagBitsEXT, VkDebugUtilsMessageTypeFlagsEXT,
                                                const VkDebugUtilsMessengerCallbackDataEXT* data, void*) {
    std::printf("VALIDATION %s\n", data->pMessage);
    ++validation_errors;
    return VK_FALSE;
}

/// Times clears of an image over a few rounds of three command buffers, as the scheduler does it.
static bool TimesPasses(const Vulkan::Instance& instance, vk::CommandPool pool, vk::Queue queue) {
    const vk::Device device = instance.device;
    const VmaAllocationCreateInfo memory{.usage = VMA_MEMORY_USAGE_AUTO};
    const VkImageCreateInfo info = vk::ImageCreateInfo{
        .imageType = vk::ImageType::e2D, .format = vk::Format::eR8G8B8A8Unorm, .extent = {1024, 1024, 1},
        .mipLevels = 1, .arrayLayers = 1, .samples = vk::SampleCountFlagBits::e1,
        .usage = vk::ImageUsageFlagBits::eTransferDst};
    VkImage image{};
    VmaAllocation allocation{};
    if (vmaCreateImage(instance.allocator, &info, &memory, &image, &allocation, nullptr) != VK_SUCCESS) return false;
    const vk::ImageSubresourceRange all{vk::ImageAspectFlagBits::eColor, 0, 1, 0, 1};
    int asked = 0, reports = 0;
    bool right = true;
    {
        Vulkan::PassClock clock{instance, std::chrono::milliseconds{0}};
        for (u64 tick = 1; tick <= 24; ++tick) {
            const auto cmdbuf = device.allocateCommandBuffers({.commandPool = pool, .commandBufferCount = 1}).value.at(0);
            (void)cmdbuf.begin(vk::CommandBufferBeginInfo{.flags = vk::CommandBufferUsageFlagBits::eOneTimeSubmit});
            clock.StartCommands(cmdbuf);
            const vk::ImageMemoryBarrier barrier{.dstAccessMask = vk::AccessFlagBits::eTransferWrite,
                .oldLayout = vk::ImageLayout::eUndefined, .newLayout = vk::ImageLayout::eGeneral, .image = image, .subresourceRange = all};
            cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eAllCommands, vk::PipelineStageFlagBits::eTransfer, {}, {}, {}, barrier);
            // More of them than there is room for, in some rounds. The last one is left open.
            const int passes = tick > 12 ? 400 : 4;
            for (int i = 0; i < passes; ++i) {
                clock.Start(cmdbuf, [&] { ++asked; return std::string{i % 2 ? "odd" : "even"}; });
                if (i < 8) cmdbuf.clearColorImage(vk::Image{image}, vk::ImageLayout::eGeneral, vk::ClearColorValue{}, all);
                if (i + 1 < passes) clock.Stop(cmdbuf);
            }
            clock.EndCommands(cmdbuf, tick);
            right &= clock.Collect(tick - 1).empty(); // the GPU is not there yet
            (void)cmdbuf.end();
            (void)queue.submit(vk::SubmitInfo{.commandBufferCount = 1, .pCommandBuffers = &cmdbuf});
            (void)queue.waitIdle();
            if (const auto text = clock.Collect(tick); !text.empty()) {
                if (++reports == 1) std::printf("pass clock: %s\n", text.c_str());
                const bool full = tick > 12;
                right &= tick % 3 == 0 && text.find(full ? " in 512 passes:" : " in 12 passes:") != std::string::npos &&
                         text.find(full ? "[even]" : "/6 [") != std::string::npos && !text.starts_with("0.0 ms");
            }
        }
    }
    vmaDestroyImage(instance.allocator, image, allocation);
    std::printf("pass clock: %d reports, names asked %d times\n", reports, asked);
    return right && reports == 8;
}

/// Draws triangles that are in view, behind those, and beside the view, and lets them be counted.
static bool CountsWhatIsSeen(const Vulkan::Instance& instance, Vulkan::Scheduler& scheduler) {
    using enum vk::DynamicState;
    const vk::Device device = instance.device;
    const VmaAllocationCreateInfo memory{.usage = VMA_MEMORY_USAGE_AUTO};
    const VkImageCreateInfo info = vk::ImageCreateInfo{
        .imageType = vk::ImageType::e2D, .format = vk::Format::eD32Sfloat, .extent = {64, 64, 1},
        .mipLevels = 1, .arrayLayers = 1, .samples = vk::SampleCountFlagBits::e1,
        .usage = vk::ImageUsageFlagBits::eDepthStencilAttachment};
    VkImage image{};
    VmaAllocation allocation{};
    if (vmaCreateImage(instance.allocator, &info, &memory, &image, &allocation, nullptr) != VK_SUCCESS) return false;
    const vk::ImageSubresourceRange all{vk::ImageAspectFlagBits::eDepth, 0, 1, 0, 1};
    const auto view = device.createImageViewUnique({.image = image, .viewType = vk::ImageViewType::e2D,
                                                    .format = vk::Format::eD32Sfloat, .subresourceRange = all}).value;
    const vk::UniqueShaderModule vertex{Vulkan::Compile(R"(#version 450
void main() {
    vec2 at = vec2(gl_VertexIndex & 1, gl_VertexIndex >> 1) * 4.0 - 1.0;
    float beside = gl_InstanceIndex == 2 ? 9.0 : 0.0;
    gl_Position = vec4(at.x + beside, at.y, gl_InstanceIndex == 1 ? 0.9 : 0.1, 1.0);
})", vk::ShaderStageFlagBits::eVertex, device), device};
    const vk::PipelineShaderStageCreateInfo stage{.stage = vk::ShaderStageFlagBits::eVertex, .module = *vertex, .pName = "main"};
    const auto layout = device.createPipelineLayoutUnique({}).value;
    const vk::PipelineRenderingCreateInfo targets{.depthAttachmentFormat = vk::Format::eD32Sfloat};
    const vk::PipelineVertexInputStateCreateInfo input{};
    const vk::PipelineInputAssemblyStateCreateInfo assembly{.topology = vk::PrimitiveTopology::eTriangleList};
    const vk::Viewport viewport{0, 0, 64, 64, 0, 1};
    const vk::Rect2D area{{0, 0}, {64, 64}};
    const vk::PipelineViewportStateCreateInfo viewports{.viewportCount = 1, .pViewports = &viewport, .scissorCount = 1, .pScissors = &area};
    const vk::PipelineRasterizationStateCreateInfo raster{.lineWidth = 1.0f};
    const vk::PipelineMultisampleStateCreateInfo samples{.rasterizationSamples = vk::SampleCountFlagBits::e1};
    const vk::PipelineDepthStencilStateCreateInfo depth{.depthTestEnable = true, .depthWriteEnable = true, .depthCompareOp = vk::CompareOp::eLessOrEqual};
    const auto pipeline = device.createGraphicsPipelineUnique({}, {.pNext = &targets, .stageCount = 1, .pStages = &stage,
        .pVertexInputState = &input, .pInputAssemblyState = &assembly, .pViewportState = &viewports, .pRasterizationState = &raster,
        .pMultisampleState = &samples, .pDepthStencilState = &depth, .layout = *layout}).value;
    bool right = true;
    {
        Vulkan::SeenWatch watch{instance, scheduler, std::chrono::milliseconds{0}};
        // A picture is looked at after the first call.
        for (int picture = 0; picture < 4; ++picture) {
            const auto cmdbuf = scheduler.CommandBuffer();
            const vk::ImageMemoryBarrier barrier{.dstAccessMask = vk::AccessFlagBits::eDepthStencilAttachmentWrite,
                .oldLayout = vk::ImageLayout::eUndefined, .newLayout = vk::ImageLayout::eDepthAttachmentOptimal, .image = image, .subresourceRange = all};
            cmdbuf.pipelineBarrier(vk::PipelineStageFlagBits::eAllCommands, vk::PipelineStageFlagBits::eAllGraphics, {}, {}, {}, barrier);
            const vk::RenderingAttachmentInfo target{.imageView = *view, .imageLayout = vk::ImageLayout::eDepthAttachmentOptimal,
                .loadOp = vk::AttachmentLoadOp::eClear, .storeOp = vk::AttachmentStoreOp::eStore, .clearValue = {.depthStencil = {1.0f, 0}}};
            cmdbuf.beginRendering({.renderArea = area, .layerCount = 1, .pDepthAttachment = &target});
            cmdbuf.bindPipeline(vk::PipelineBindPoint::eGraphics, *pipeline);
            for (int i = 0; i < 60; ++i) {
                const u32 which = i % 3;
                const auto draw = [&] { cmdbuf.draw(3, 1, 0, which); };
                const int num_targets = i < 30 ? 6 : 0;
                // Every tenth has no depth test and is not looked at.
                if (watch.WantsToLookAt({num_targets, i % 10 != 9, 1136, 640, 3})) {
                    watch.Look(cmdbuf, draw);
                } else {
                    draw();
                }
            }
            cmdbuf.endRendering();
            watch.NextPicture();
            scheduler.Finish();
            if (picture == 0) right &= watch.LastReport().empty();
        }
        // Of each thirty, three are left out, one of each sort.
        right &= watch.LastReport() == " surfaces: draws=27 no_pixel=18 off_camera=9 corners=81 no_pixel_corners=54"
                                       " depth: draws=27 no_pixel=18 off_camera=9 corners=81 no_pixel_corners=54"
                                       " shadows: draws=0 no_pixel=0 off_camera=0 corners=0 no_pixel_corners=0"
                                       " others: draws=0 no_pixel=0 off_camera=0 corners=0 no_pixel_corners=0";
    }
    vmaDestroyImage(instance.allocator, image, allocation);
    return right;
}

int main(int, char** argv) {
    VULKAN_HPP_DEFAULT_DISPATCHER.init();
    const vk::ApplicationInfo app{.apiVersion = VK_API_VERSION_1_3};
    const char* const layer = "VK_LAYER_KHRONOS_validation";
    const char* const debug = VK_EXT_DEBUG_UTILS_EXTENSION_NAME;
    const auto root = vk::createInstance({.pApplicationInfo = &app, .enabledLayerCount = 1, .ppEnabledLayerNames = &layer,
                                          .enabledExtensionCount = 1, .ppEnabledExtensionNames = &debug}).value;
    VULKAN_HPP_DEFAULT_DISPATCHER.init(root);
    (void)root.createDebugUtilsMessengerEXT({.messageSeverity = vk::DebugUtilsMessageSeverityFlagBitsEXT::eError,
                                             .messageType = vk::DebugUtilsMessageTypeFlagBitsEXT::eValidation,
                                             .pfnUserCallback = reinterpret_cast<decltype(vk::DebugUtilsMessengerCreateInfoEXT::pfnUserCallback)>(OnMessage)});
    Vulkan::Instance instance;
    instance.physical = root.enumeratePhysicalDevices().value.at(0);
    std::printf("driver: %s\n", instance.physical.getProperties().deviceName.data());
    const float priority = 1.0f;
    const vk::DeviceQueueCreateInfo queue{.queueFamilyIndex = 0, .queueCount = 1, .pQueuePriorities = &priority};
    vk::PhysicalDeviceVulkan13Features v13{.shaderDemoteToHelperInvocation = true, .synchronization2 = true, .dynamicRendering = true};
    vk::PhysicalDeviceVulkan12Features v12{.pNext = &v13, .hostQueryReset = true, .shaderOutputLayer = true};
    const vk::PhysicalDeviceFeatures2 features{.pNext = &v12, .features = {.independentBlend = true, .geometryShader = true, .pipelineStatisticsQuery = true}};
    instance.device = instance.physical.createDevice({.pNext = &features, .queueCreateInfoCount = 1, .pQueueCreateInfos = &queue}).value;
    VULKAN_HPP_DEFAULT_DISPATCHER.init(instance.device);
    const VmaVulkanFunctions functions{.vkGetInstanceProcAddr = VULKAN_HPP_DEFAULT_DISPATCHER.vkGetInstanceProcAddr,
                                       .vkGetDeviceProcAddr = VULKAN_HPP_DEFAULT_DISPATCHER.vkGetDeviceProcAddr};
    const VmaAllocatorCreateInfo allocator{.physicalDevice = instance.physical, .device = instance.device,
                                           .pVulkanFunctions = &functions, .instance = root, .vulkanApiVersion = VK_API_VERSION_1_3};
    if (vmaCreateAllocator(&allocator, &instance.allocator) != VK_SUCCESS) return 1;
    Vulkan::Scheduler scheduler;
    scheduler.device = instance.device;
    scheduler.queue = instance.device.getQueue(0, 0);
    const auto pool = instance.device.createCommandPool({.flags = vk::CommandPoolCreateFlagBits::eResetCommandBuffer}).value;
    scheduler.cmdbuf = instance.device.allocateCommandBuffers({.commandPool = pool, .commandBufferCount = 1}).value.at(0);
    scheduler.Begin();
    const bool works = Vulkan::DrawsIntoAllLayers(instance, scheduler);
    Vulkan::ChooseDropForm(instance, scheduler);
    const bool drops = Platform::Catonix::DropFormSwitch() == Platform::Catonix::DropForm::OwnDepth;

    // The pipeline file: made, read back, kept through starts that end early, and a broken one
    // left alone.
    const std::filesystem::path dir = std::filesystem::path{argv[1]} / "kept";
    std::filesystem::create_directories(dir);
    const auto name = dir / "pipelines.bin";
    const auto save = [&] {
        Vulkan::PipelineStore store{instance, name};
        store.NoteNew();
        std::this_thread::sleep_for(std::chrono::milliseconds{8100});
        store.SaveWhenQuiet();
    };
    save();
    std::filesystem::path file;
    for (const auto& entry : std::filesystem::directory_iterator{dir}) {
        file = entry.path();
    }
    const auto size = file.empty() ? 0 : std::filesystem::file_size(file);
    bool keeps = size > 32;
    const auto start = [&](bool builds) {
        Vulkan::PipelineStore store{instance, name};
        if (builds) {
            store.NoteNew();
        }
        return std::filesystem::exists(file);
    };
    keeps &= !start(false); // has another name until this start has proved itself
    keeps &= start(true);   // still found, and proved now
    keeps &= !start(false) && !start(false) && !start(true); // the driver got it twice, so no more
    save();
    std::filesystem::resize_file(file, size / 2);
    keeps &= start(false); // cut short, so not used and not removed either
    const bool times = TimesPasses(instance, pool, scheduler.queue);
    const bool sees = CountsWhatIsSeen(instance, scheduler);
    const bool ok = works && drops && keeps && times && sees && validation_errors == 0;
    std::printf("%s: layers %s, dropped pixels %s, pipeline file %s, pass clock %s, what is seen %s, %d validation errors\n", ok ? "PASS" : "FAIL", works ? "right" : "wrong", drops ? "right" : "wrong",
                keeps ? "right" : "wrong", times ? "right" : "wrong", sees ? "right" : "wrong", validation_errors);
    return ok ? 0 : 1;
}
