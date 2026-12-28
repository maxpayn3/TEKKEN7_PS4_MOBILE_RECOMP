// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
namespace Common {
enum class ThreadPriority { Low };
inline void SetCurrentThreadPriority(ThreadPriority) {}
inline void SetCurrentThreadName(const char*) {}
} // namespace Common
