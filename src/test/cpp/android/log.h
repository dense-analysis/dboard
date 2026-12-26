// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <cstdio>

// Only on the host swipe_jni target. Forward Android log calls to stderr.
#define __android_log_print(level, tag, ...) std::fprintf(stderr, __VA_ARGS__)

// Upstream 0.5.2 defines this helper inside extern "C" after declaring it
// outside the block. GCC needs the first declaration to have C linkage.
extern "C" {
static int pin_to_cores(const char*);
}
