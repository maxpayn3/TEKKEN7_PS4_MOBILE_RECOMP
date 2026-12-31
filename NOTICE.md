# Parts and licences

| Part | Source | Licence |
| --- | --- | --- |
| PS4 core | shadPS4 Emulator Project, ARM64 version from github.com/zenithblue-oss/shadps4-arm64 | GPL-2.0-or-later |
| Code translator | github.com/FEX-Emu/FEX | MIT |
| Android hosting pattern, touch pad, driver import, FFmpeg script | github.com/tarek369/KytyPS5-Android | GPL-2.0 |
| Driver loading | libadrenotools, linkernsbypass (Billy Laws) | BSD-2-Clause |
| SDL 3 | libsdl.org | zlib |
| FFmpeg | ffmpeg.org, built with LGPL parts only | LGPL-2.1-or-later |
| AAC decoder | Fraunhofer FDK AAC Codec Library for Android | its own licence |
| OpenAL Soft | openal-soft.org | LGPL-2.0-or-later |
| Everything else | `port/upstream/submodules.txt` | licence file in each source |

Open point before any public release: the FDK AAC licence is generally seen as not compatible with the
GPL. The core uses it for one AAC library. Replace it with FFmpeg's own AAC decoder first.

The pictures `android/assets/art_*.webp` show characters of Tekken 7, which belongs to Bandai Namco Entertainment. They are not under this repository's licence. The font files `android/assets/InterDisplay-*.otf` are Inter Display, by The Inter Project Authors, cut down to the letters the launcher needs, under the SIL Open Font License 1.1 (`android/assets/Inter-OFL.txt`).
