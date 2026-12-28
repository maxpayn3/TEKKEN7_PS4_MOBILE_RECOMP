// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <fmt/format.h>
#include <fmt/std.h>
#define LOG_INFO(c, ...) (fmt::print(__VA_ARGS__), fmt::print("\n"))
#define LOG_WARNING(c, ...) LOG_INFO(c, __VA_ARGS__)
#define LOG_ERROR(c, ...) LOG_INFO(c, __VA_ARGS__)
#define LOG_CRITICAL(c, ...) LOG_INFO(c, __VA_ARGS__)
