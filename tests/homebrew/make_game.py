#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0-or-later
"""Builds testcard.c into a folder laid out like a PS4 game: eboot.bin, sce_module, param.sfo.

Usage: make_game.py <out-dir>      (needs an x86-64 gcc or $CC, and binutils)
"""
import os, random, struct, subprocess, sys, tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
TEXT, DATA = 0x4000, 0x10000
# Order of struct imports: (name hash, library). Names are in testcard.c.
IMPORTS = [("Up36PTk687E", "libSceVideoOut"), ("w3BY+tAEiQY", "libSceVideoOut"),
           ("CBiu4mCE1DA", "libSceVideoOut"), ("U46NwOiJpys", "libSceVideoOut"),
           ("1jfXLRVzisc", "libkernel"), ("rTXw65xmLIA", "libkernel"), ("L-Q3LEjIbgA", "libkernel"),
           ("1G3lF1Gg1k8", "libkernel"), ("Cg4srZ6TKbU", "libkernel"), ("+r3rMFwItV4", "libkernel"),
           ("UK2Tl2DWUns", "libkernel"), ("zwY0YV91TTI", "libSceGnmDriver"),
           ("yvZ73uQUqrk", "libSceGnmDriver"), ("6UgtwV+0zb4", "libkernel"), ("onNY9Byn-W8", "libkernel"),
           ("4J2sUJmuHZQ", "libkernel"), ("hVYD7Ou2pCQ", "libSceFiber"), ("JeNX5F-NzQU", "libSceFiber"),
           ("a0LLrZWac0M", "libSceFiber"), ("PFT2S-tJ7Uk", "libSceFiber"), ("p+zLIOg27zU", "libSceFiber"),
           ("B0ZX2hx9DMw", "libSceFiber"), ("mPYgU4oYpuY", "libSceNgs2"), ("CATONIXnone", "libkernel"),
           ("g8cM39EUZ6o", "libSceSysmodule")]
LIBS = ["libkernel", "libSceVideoOut", "libSceGnmDriver", "libSceFiber", "libSceNgs2",
        "libSceSysmodule"]
PROC = DATA + 0x100
SCRIPT = f"""
SECTIONS {{
  . = {TEXT:#x};
  .text : {{ *(.text.start) *(.text*) *(.rodata*) }}
  imports = {DATA:#x};
  /DISCARD/ : {{ *(.note*) *(.comment*) *(.eh_frame*) }}
}}"""


def code() -> bytes:
    cc = os.environ.get("CC", "gcc")
    with tempfile.TemporaryDirectory() as t:
        t = Path(t)
        (t / "l.ld").write_text(SCRIPT)
        subprocess.run([cc, "-O2", "-ffreestanding", "-fno-stack-protector", "-fno-asynchronous-unwind-tables",
                        "-fcf-protection=none", "-fpie", "-mno-red-zone", "-nostdlib", "-static", "-Wl,--build-id=none",
                        "-Wl,-e,start", "-Wl,-T," + str(t / "l.ld"), "-o", t / "a.elf", HERE / "testcard.c"], check=True)
        subprocess.run(["objcopy", "-O", "binary", "-j", ".text", t / "a.elf", t / "a.bin"], check=True)
        return (t / "a.bin").read_bytes()


def eboot() -> bytes:
    text = code()
    assert len(text) < DATA - TEXT
    strings = bytearray(b"\0")

    def string(s: str) -> int:
        at = len(strings)
        strings.extend(s.encode() + b"\0")
        return at

    ids = {lib: i + 1 for i, lib in enumerate(LIBS)}
    letters = "ABCDEFGH"
    symbols, relocs = bytearray(24), bytearray()
    for i, (nid, lib) in enumerate(IMPORTS):
        tag = letters[ids[lib]]
        symbols += struct.pack("<IBBHQQ", string(f"{nid}#{tag}#{tag}"), 0x12, 0, 0, 0, 0)
        relocs += struct.pack("<QQq", DATA + 8 * i, ((i + 1) << 32) | 6, 0)
    names = {lib: string(lib) for lib in LIBS}
    dyn_data = bytearray()

    def place(blob) -> int:
        while len(dyn_data) % 16:
            dyn_data.append(0)
        at = len(dyn_data)
        dyn_data.extend(blob)
        return at

    str_at, sym_at, rel_at = place(strings), place(symbols), place(relocs)
    dyn = [(0x61000035, str_at), (0x61000037, len(strings)), (0x61000039, sym_at), (0x6100003F, len(symbols)),
           (0x6100003B, 0x18), (0x6100002F, rel_at), (0x61000031, len(relocs)), (0x61000033, 0x18)]
    for lib in LIBS:
        dyn.append((0x6100000F, names[lib] | 1 << 32 | 1 << 40 | ids[lib] << 48))
        dyn.append((0x61000015, names[lib] | 1 << 32 | ids[lib] << 48))
    dyn.append((0, 0))
    dynamic = b"".join(struct.pack("<QQ", *d) for d in dyn)

    data = bytearray(0x200)
    struct.pack_into("<QIIQ", data, PROC - DATA, 0x50, 0x4942524F, 1, 0x05050001)

    file = bytearray(0x4000)
    offsets = {}
    for name, blob in (("text", text), ("data", data), ("dynamic", dynamic), ("dyndata", dyn_data)):
        while len(file) % 0x4000:
            file.append(0)
        offsets[name] = len(file)
        file += blob
    ph = [(1, 5, offsets["text"], TEXT, len(text), len(text), 0x4000),
          (1, 6, offsets["data"], DATA, len(data), len(data), 0x4000),
          (0x61000001, 4, offsets["data"] + PROC - DATA, PROC, 0x50, 0x50, 8),
          (2, 4, offsets["dynamic"], 0, len(dynamic), len(dynamic), 8),
          (0x61000000, 4, offsets["dyndata"], 0, len(dyn_data), 0, 16)]
    header = b"\x7fELF" + bytes([2, 1, 1, 9, 0]) + bytes(7)
    header += struct.pack("<HHIQQQIHHHHHH", 0xFE10, 62, 1, TEXT, 64, 0, 0, 64, 56, len(ph), 0, 0, 0)
    for kind, flags, off, addr, filesz, memsz, align in ph:
        header += struct.pack("<IIQQQQQQ", kind, flags, off, addr, addr, filesz, memsz, align)
    file[:len(header)] = header
    return bytes(file)


def pattern() -> bytes:
    """Bytes that repeat nowhere near a page, then their sum forwards and backwards for testcard.c."""
    data = random.Random(7).randbytes(24 * 0x10000)
    sums = []
    for order in (data, reversed(data)):
        total = 0
        for b in order:
            total = (total * 31 + b) & 0xFFFFFFFFFFFFFFFF
        sums.append(total)
    return data + struct.pack("<QQ", *sums)


def sfo(entries: dict) -> bytes:
    keys, values, table = bytearray(), bytearray(), bytearray()
    for key in sorted(entries):
        v = entries[key]
        raw = struct.pack("<I", v) if isinstance(v, int) else v.encode() + b"\0"
        room = (len(raw) + 3) & ~3
        table += struct.pack("<HHIII", len(keys), 0x0404 if isinstance(v, int) else 0x0204, len(raw), room, len(values))
        keys += key.encode() + b"\0"
        values += raw.ljust(room, b"\0")
    while len(keys) % 4:
        keys.append(0)
    at = 20 + len(table)
    return struct.pack("<4sIIII", b"\0PSF", 0x101, at, at + len(keys), len(entries)) + table + keys + values


if __name__ == "__main__":
    out = Path(sys.argv[1])
    (out / "sce_module").mkdir(parents=True, exist_ok=True)
    (out / "sce_module/empty.txt").write_text("copy tools skip empty folders\n")
    (out / "data").mkdir(exist_ok=True)
    (out / "data/pattern.bin").write_bytes(pattern())
    (out / "sce_sys").mkdir(exist_ok=True)
    (out / "eboot.bin").write_bytes(eboot())
    (out / "sce_sys/param.sfo").write_bytes(sfo({
        "TITLE": "CATONIX TEST CARD", "TITLE_ID": "CATX00001", "APP_VER": "01.00", "VERSION": "01.00",
        "CATEGORY": "gd", "CONTENT_ID": "XX0000-CATX00001_00-TESTCARD00000000", "ATTRIBUTE": 0, "SYSTEM_VER": 0x05050001}))
    print(out)
