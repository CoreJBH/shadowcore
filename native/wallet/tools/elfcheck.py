#!/usr/bin/env python3
"""Independent ELF checks for the ShadowCore wallet PoC artefacts.

Parses the ELF headers itself (no binutils dependency) and reports:
  - 16 KB page compatibility: every PT_LOAD has p_align >= 0x4000 and
    (p_vaddr - p_offset) % 0x4000 == 0  (that is what Android 15+ 16 KB devices need)
  - DT_NEEDED / DT_SONAME
  - file size, and deflate ratio as an APK-size hint

Exit code 0 = all good for the given files.
"""

import struct
import sys
import zlib

PT_LOAD = 1
PAGE_16K = 0x4000
DT_NEEDED = 1
DT_SONAME = 14


def parse(path):
    data = open(path, "rb").read()
    if data[:4] != b"\x7fELF" or data[4] != 2 or data[5] != 1:
        raise SystemExit("%s: not a little-endian ELF64 file" % path)
    e_type, e_machine = struct.unpack_from("<HH", data, 16)
    e_phoff, = struct.unpack_from("<Q", data, 32)
    e_phentsize, e_phnum = struct.unpack_from("<HH", data, 54)
    loads = []
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        p_type, p_flags, p_offset, p_vaddr, p_paddr, p_filesz, p_memsz, p_align = \
            struct.unpack_from("<IIQQQQQQ", data, off)
        if p_type == PT_LOAD:
            loads.append(dict(offset=p_offset, vaddr=p_vaddr, filesz=p_filesz,
                              memsz=p_memsz, align=p_align,
                              flags=("R" if p_flags & 4 else "-") + ("W" if p_flags & 2 else "-") +
                                    ("X" if p_flags & 1 else "-")))
    # section headers -> find .dynamic to read NEEDED / SONAME
    e_shoff, = struct.unpack_from("<Q", data, 40)
    e_shentsize, e_shnum, e_shstrndx = struct.unpack_from("<HHH", data, 58)
    secs = []
    for i in range(e_shnum):
        off = e_shoff + i * e_shentsize
        secs.append(struct.unpack_from("<IIQQQQIIQQ", data, off))
    shstr = secs[e_shstrndx]
    strtab = data[shstr[4]:shstr[4] + shstr[5]]

    def name_at(blob, idx):
        end = blob.index(b"\x00", idx)
        return blob[idx:end].decode()

    needed, soname, dynsym_count = [], None, None
    for s in secs:
        sname = name_at(strtab, s[0])
        if sname == ".dynamic":
            base = s[4]
            for j in range(s[5] // 16):
                tag, val = struct.unpack_from("<qQ", data, base + j * 16)
                if tag == 0:
                    break
                if tag == DT_NEEDED:
                    needed.append(val)  # index into .dynstr, resolved below
        if sname == ".dynstr":
            dynstr = data[s[4]:s[4] + s[5]]
        if sname == ".dynsym":
            dynsym_count = s[5] // 24
    needed = [name_at(dynstr, v) for v in needed]
    for s in secs:
        if name_at(strtab, s[0]) == ".dynamic":
            for j in range(s[5] // 16):
                tag, val = struct.unpack_from("<qQ", data, s[4] + j * 16)
                if tag == DT_SONAME:
                    soname = name_at(dynstr, val)
    return dict(data=data, e_type=e_type, e_machine=e_machine, loads=loads,
                needed=needed, soname=soname, dynsym_count=dynsym_count)


MACHINES = {183: "AArch64", 40: "ARM", 62: "x86-64"}
TYPES = {3: "DYN (shared object)"}


def report(path, expect_needed=None, allow_wx=False):
    info = parse(path)
    data = info["data"]
    print("== %s" % path)
    print("   type=%s machine=%s size=%d bytes (%.1f MiB), deflate9=%d bytes" % (
        TYPES.get(info["e_type"], info["e_type"]),
        MACHINES.get(info["e_machine"], info["e_machine"]),
        len(data), len(data) / 1048576.0, len(zlib.compress(data, 9))))
    print("   SONAME: %s" % info["soname"])
    print("   DT_NEEDED: %s" % ", ".join(info["needed"]))
    ok = True
    for ld in info["loads"]:
        align_ok = ld["align"] >= PAGE_16K
        cong_ok = (ld["vaddr"] - ld["offset"]) % PAGE_16K == 0
        print("   LOAD off=0x%08x vaddr=0x%08x filesz=0x%08x memsz=0x%08x flags=%s align=0x%x  %s%s" % (
            ld["offset"], ld["vaddr"], ld["filesz"], ld["memsz"], ld["flags"], ld["align"],
            "16KB-OK" if align_ok else "16KB-FAIL", "" if cong_ok else " CONGRUENCE-FAIL"))
        ok = ok and align_ok and cong_ok
        if ld["flags"] == "RWX" and not allow_wx:
            print("   WARN: RWX segment")
    if expect_needed is not None:
        missing = [n for n in expect_needed if n not in info["needed"]]
        if missing:
            print("   FAIL: missing DT_NEEDED %s" % missing)
            ok = False
    if b"libc++_shared.so" in data:
        print("   WARN: references libc++_shared.so")
    for leak in (b"/workspace/", b"/home/"):
        if leak in data:
            print("   WARN: path leak %r" % leak)
    print("   => %s" % ("PASS" if ok else "FAIL"))
    return ok


if __name__ == "__main__":
    files = sys.argv[1:]
    if not files:
        raise SystemExit("usage: elfcheck.py <lib.so> [lib2.so ...]")
    results = [report(f) for f in files]
    sys.exit(0 if all(results) else 1)
