# TEKKEN 7 PS4 - Android ARM64 static recompilation (private)

CATONIX project. Private because `game/` holds files from the owner's own PS4 copy,
and everything generated from them is game-derived code. Never make this repo public.

## Approach
Static ahead-of-time recompilation of the PS4 x86-64 `eboot.bin` to ARM64, no emulator and
no runtime CPU translation. Base: PS4Recomp (wie-project, GPL-2.0), which already does
x86-64 -> ARM64 AOT for macOS with a Metal backend. The Android work is mainly:
- an ELF/Android target for its ARM64 output,
- a Vulkan backend in place of Metal (its shader path already produces SPIR-V),
- Android replacements for the macOS audio, video, input and window layers.

## Stages
1. Audit game files (this workflow): format check, file list, param.sfo, PS4Recomp analyze.
2. Recompile eboot.bin with PS4Recomp; measure coverage and failures. GATE.
3. Android target for the generated ARM64 code + runtime builds with the NDK.
4. Vulkan backend, first frame.
5. Title screen and menus.
6. Offline gameplay (Arcade, Versus).
7. CATONIX app: launcher, game data installer, touch controls, drivers, log zip.
8. Performance on Nothing Phone 3a.
9. Release.

## Status (2026-12-20)
- Done: repo, Stage 1 workflow, audit script (tested on synthetic files only).
- Not started: everything from Stage 1's real run onward. Waiting for game/ files.
