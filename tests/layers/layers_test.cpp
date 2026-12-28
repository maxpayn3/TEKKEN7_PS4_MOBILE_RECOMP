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

#include "video_core/renderer_vulkan/layer_check.h"
#include "video_core/renderer_vulkan/pipeline_store.h"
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
    vk::PhysicalDeviceVulkan13Features v13{.synchronization2 = true, .dynamicRendering = true};
    vk::PhysicalDeviceVulkan12Features v12{.pNext = &v13, .shaderOutputLayer = true};
    const vk::PhysicalDeviceFeatures2 features{.pNext = &v12, .features = {.independentBlend = true, .geometryShader = true}};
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

    // The pipeline file: made, read back, and a broken one left alone.
    const std::filesystem::path file = std::filesystem::path{argv[1]} / "pipelines.bin";
    const auto save = [&] {
        Vulkan::PipelineStore store{instance, file};
        store.NoteNew();
        std::this_thread::sleep_for(std::chrono::milliseconds{8100});
        store.SaveWhenQuiet();
    };
    save();
    const auto size = std::filesystem::exists(file) ? std::filesystem::file_size(file) : 0;
    bool keeps = size > 32;
    {
        Vulkan::PipelineStore store{instance, file};
        keeps &= !std::filesystem::exists(file); // gone until this start has proved itself
    }
    save();
    std::filesystem::resize_file(file, size / 2);
    {
        Vulkan::PipelineStore store{instance, file};
        keeps &= std::filesystem::exists(file); // cut short, so not used and not removed either
    }
    const bool ok = works && keeps && validation_errors == 0;
    std::printf("%s: layers %s, pipeline file %s, %d validation errors\n", ok ? "PASS" : "FAIL", works ? "right" : "wrong",
                keeps ? "right" : "wrong", validation_errors);
    return ok ? 0 : 1;
}
