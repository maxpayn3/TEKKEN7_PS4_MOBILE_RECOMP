# Tekken 7 (PS4) on Android, CATONIX test build

An Android app that runs a player's own PS4 copy. The PS4's x86-64 game code is translated to ARM64
while it runs (FEX), and its system and graphics calls are handled by the shadPS4 core. **No game
files, game code or keys are in this repository or in the APK, and none may be added.**

| Path | What it is |
| --- | --- |
| `android/` | The app: launcher, touch pad, driver import, log export, and `build-apk.sh` |
| `port/patches/core-android.patch` | Our Android changes to the PS4 core |
| `port/patches/fex-android.patch` | Our Android changes to the code translator |
| `port/upstream/` | The exact core source and the list of pinned submodules |
| `port/scripts/` | Fetch the sources, build FFmpeg, build the native libraries |
| `tests/homebrew/` | Our own small PS4 program that draws a moving bar, for testing without a game |
| `tests/java/`, `tests/smoke/` | Launcher logic tests and the emulator smoke test |

Build on Linux with NDK 29, JDK 17, cmake, ninja and ccache:

    port/scripts/fetch-sources.sh work
    ANDROID_NDK_HOME=... port/scripts/build-native.sh work
    ANDROID_JAR=... BUILD_TOOLS=... android/build-apk.sh work/libs work/core/externals/sdl3 out.apk 1 0.1

## Licence

The app as a whole is under the GNU GPL version 2 (`LICENSE`). Anyone who receives an APK must be able
to get this source as well: everything in this branch, plus the sources that `fetch-sources.sh` downloads.
`NOTICE.md` lists the parts and their licences.
