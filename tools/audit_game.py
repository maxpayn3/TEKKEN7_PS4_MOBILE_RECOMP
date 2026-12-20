#!/usr/bin/env python3
"""Stage 1 audit: inventory the game files in game/ and check eboot.bin's format.
Prints facts only (sizes, hashes, headers, param.sfo fields). Never copies game bytes."""
import hashlib, os, struct, sys

ELF_MAGIC = b"\x7fELF"
SELF_MAGIC = b"\x4f\x15\x3d\x1d"
PT = {0: "NULL", 1: "LOAD", 2: "DYNAMIC", 3: "INTERP", 4: "NOTE", 6: "PHDR", 7: "TLS",
      0x61000000: "SCE_DYNLIBDATA", 0x61000001: "SCE_PROCPARAM", 0x61000002: "SCE_MODULE_PARAM",
      0x61000010: "SCE_RELRO", 0x6FFFFF00: "SCE_COMMENT", 0x6FFFFF01: "SCE_LIBVERSION",
      0x6474E550: "GNU_EH_FRAME", 0x6474E551: "GNU_STACK"}
ET = {0xFE00: "SCE_EXEC", 0xFE10: "SCE_DYNEXEC", 0xFE18: "SCE_DYNAMIC", 2: "EXEC", 3: "DYN"}

def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()

def elf_report(buf, base, out):
    if buf[base:base + 4] != ELF_MAGIC:
        out.append("  embedded ELF header: NOT FOUND at expected offset 0x%x" % base)
        return False
    ei_class = buf[base + 4]
    if ei_class != 2:
        out.append("  ELF class %d (expected 2 = 64-bit)" % ei_class)
        return False
    e_type, e_machine = struct.unpack_from("<HH", buf, base + 16)
    e_entry, e_phoff = struct.unpack_from("<QQ", buf, base + 24)
    e_phentsize, e_phnum = struct.unpack_from("<HH", buf, base + 54)
    out.append("  ELF type: 0x%04x (%s), machine: %d (%s), entry: 0x%x" % (
        e_type, ET.get(e_type, "?"), e_machine, "x86-64" if e_machine == 62 else "?", e_entry))
    out.append("  program headers: %d" % e_phnum)
    for i in range(e_phnum):
        off = base + e_phoff + i * e_phentsize
        if off + 56 > len(buf):
            out.append("   (program header table runs past the bytes read)")
            break
        p_type, p_flags, p_offset, p_vaddr, _, p_filesz, p_memsz, _ = struct.unpack_from("<IIQQQQQQ", buf, off)
        perm = ("R" if p_flags & 4 else "-") + ("W" if p_flags & 2 else "-") + ("X" if p_flags & 1 else "-")
        out.append("   [%2d] %-16s %s vaddr=0x%010x filesz=%10d memsz=%10d" % (
            i, PT.get(p_type, "0x%x" % p_type), perm, p_vaddr, p_filesz, p_memsz))
    return True

def eboot_report(path, out):
    with open(path, "rb") as f:
        buf = f.read(64 * 1024)
    magic = buf[:4]
    if magic == ELF_MAGIC:
        out.append("  format: plain ELF")
        elf_report(buf, 0, out)
        out.append("  VERDICT: plain ELF, usable for recompilation")
        return
    if magic == SELF_MAGIC:
        seg_count = struct.unpack_from("<H", buf, 24)[0]
        out.append("  format: SELF container, %d segments" % seg_count)
        flagged = 0
        for i in range(seg_count):
            flags, off, csize, dsize = struct.unpack_from("<QQQQ", buf, 32 + i * 32)
            enc = bool(flags & 0x2)
            flagged += enc
            out.append("   seg %2d flags=0x%x encrypted_bit=%s compressed_bit=%s size=%d" % (
                i, flags, enc, bool(flags & 0x8), dsize))
        ok = elf_report(buf, 32 + seg_count * 32, out)
        if flagged:
            out.append("  VERDICT: %d segment(s) carry the encrypted flag. Cannot be recompiled as is." % flagged)
        elif ok:
            out.append("  VERDICT: SELF wrapper with no encrypted segments, ELF readable")
        else:
            out.append("  VERDICT: SELF wrapper, ELF header not readable")
        return
    out.append("  format: UNKNOWN (first bytes %s). Likely encrypted or not an eboot." % magic.hex())
    out.append("  VERDICT: not usable as is")

def sfo_report(path, out):
    data = open(path, "rb").read()
    if data[:4] != b"\x00PSF":
        out.append("  not a PSF file")
        return
    _, key_start, data_start, count = struct.unpack_from("<IIII", data, 4)
    want = {"TITLE_ID", "CONTENT_ID", "APP_VER", "VERSION", "CATEGORY", "TITLE", "SYSTEM_VER", "APP_TYPE"}
    for i in range(count):
        k_off, fmt, length, _, d_off = struct.unpack_from("<HHIII", data, 20 + i * 16)
        key = data[key_start + k_off:data.index(b"\x00", key_start + k_off)].decode("ascii", "replace")
        if key not in want:
            continue
        raw = data[data_start + d_off:data_start + d_off + length]
        if fmt == 0x0404:
            val = "0x%08x" % struct.unpack("<I", raw[:4])[0]
        else:
            val = raw.split(b"\x00")[0].decode("utf-8", "replace")
        out.append("  %-11s %s" % (key, val))

def main(root):
    out = ["# Tekken 7 PS4 - Stage 1 audit", ""]
    files = []
    for d, _, names in os.walk(root):
        for n in names:
            if n.startswith(".") or n == "README.md":
                continue
            p = os.path.join(d, n)
            files.append((os.path.relpath(p, root), os.path.getsize(p), p))
    files.sort()
    out.append("## Files (%d, %.1f MB)" % (len(files), sum(f[1] for f in files) / 1e6))
    for rel, size, p in files:
        out.append("  %-48s %12d  sha256=%s" % (rel, size, sha256(p)[:16]))
    out.append("")
    eboot = os.path.join(root, "eboot.bin")
    out.append("## eboot.bin")
    if os.path.exists(eboot):
        eboot_report(eboot, out)
    else:
        out.append("  MISSING")
    out.append("")
    mods = [f for f in files if f[0].startswith("sce_module" + os.sep)]
    out.append("## sce_module (%d files)" % len(mods))
    for rel, _, p in mods:
        with open(p, "rb") as f:
            m = f.read(4)
        kind = "ELF" if m == ELF_MAGIC else "SELF" if m == SELF_MAGIC else "unknown " + m.hex()
        out.append("  %-40s %s" % (os.path.basename(rel), kind))
    out.append("")
    sfo = os.path.join(root, "sce_sys", "param.sfo")
    out.append("## sce_sys/param.sfo")
    if os.path.exists(sfo):
        sfo_report(sfo, out)
    else:
        out.append("  MISSING")
    print("\n".join(out))

if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "game")
