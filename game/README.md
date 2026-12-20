# Game files for the recompiler (private, never public)

From your own Tekken 7 PS4 copy, after the v5.10 update is applied:

- `game/eboot.bin` - the update's eboot.bin (it replaces the base game's)
- `game/sce_module/` - every file in the game's sce_module folder
- `game/sce_sys/param.sfo` - title ID and version

Nothing else. The .pak data stays on the phone.
If eboot.bin is over 100 MB, it needs Git LFS (see the main README).
