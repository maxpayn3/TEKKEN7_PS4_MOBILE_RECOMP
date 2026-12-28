// SPDX-License-Identifier: GPL-2.0-or-later
// Stands in for the core's logging, which would pull in most of the core.
#pragma once
#include <cstdio>
#define STUB_LOG(c, ...) std::fprintf(stderr, "log: %s\n", #__VA_ARGS__)
#define LOG_TRACE(c, ...) (void)0
#define LOG_DEBUG(c, ...) (void)0
#define LOG_INFO(c, ...) (void)0
#define LOG_WARNING(c, ...) STUB_LOG(c, __VA_ARGS__)
#define LOG_ERROR(c, ...) STUB_LOG(c, __VA_ARGS__)
#define LOG_CRITICAL(c, ...) STUB_LOG(c, __VA_ARGS__)
