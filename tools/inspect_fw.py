#!/usr/bin/env python3
"""
Inspect and unpack Ambarella / Yi 4K+ firmware (.bin) files.
"""
import os
import re
import struct
import sys

FW_PATH = sys.argv[1] if len(sys.argv) > 1 else "/config/workspace/yi4kplus-mod/firmware/1530090343873_fw.bin"
OUT_DIR = sys.argv[2] if len(sys.argv) > 2 else "/config/workspace/yi4kplus-mod/firmware/unpacked"

# Standard Ambarella partition names (order in header table)
PART_NAMES = [
    "bst", "ptb", "bld", "hal", "pba", "pri", "sec", "bak",
    "rmd", "rom", "dsp", "lnx", "swp", "add", "adc", "raw",
    "stg2", "stg", "prf", "cal", "dt", "rfs"
]

def main():
    with open(FW_PATH, "rb") as f:
        data = f.read()

    print(f"File: {FW_PATH}")
    print(f"Size: {len(data):,} bytes ({len(data)/1024/1024:.2f} MB)")
    print(f"First 64 bytes: {data[:64].hex()}")
    print(f"First 64 ascii: {''.join(chr(b) if 32 <= b < 127 else '.' for b in data[:64])}")

    # Check for model / version strings in first 4KB and whole file
    for pat in [rb"Z18[^\x00]{0,40}", rb"Z16[^\x00]{0,40}", rb"YDXJ[^\x00]{0,40}", rb"1\.\d+\.\d+[^\x00]{0,30}", rb"Ambarella[^\x00]{0,50}"]:
        matches = list(set(m.group(0).decode("ascii", errors="ignore") for m in re.finditer(pat, data[:2_000_000])))
        if matches:
            print(f"Matches ({pat.decode()}): {matches[:10]}")

    # Find Ambarella partition headers: magic 0x8732dfe6 (LE: e6 df 32 87)
    magic = struct.pack("<I", 0x8732dfe6)
    offsets = [m.start() for m in re.finditer(re.escape(magic), data)]
    print(f"\nFound {len(offsets)} occurrences of Ambarella partition magic 0x8732dfe6:")

    os.makedirs(OUT_DIR, exist_ok=True)
    # In Ambarella firmware, each partition header is 256 bytes:
    # uint32 crc32, uint32 ver_num, uint32 ver_date, uint32 img_len,
    # uint32 mem_addr, uint32 flag, uint32 magic (0x8732dfe6 at offset +24)
    parts = []
    for pos in offsets:
        hdr_start = pos - 24
        if hdr_start < 0:
            continue
        crc32, ver_num, ver_date, img_len, mem_addr, flag, mval = struct.unpack_from("<7I", data, hdr_start)
        payload_start = hdr_start + 256
        if img_len == 0 or payload_start + img_len > len(data):
            print(f"  [skip] hdr@0x{hdr_start:08x}: len=0x{img_len:08x} mem=0x{mem_addr:08x}")
            continue
        parts.append((hdr_start, payload_start, img_len, mem_addr, ver_num, ver_date, flag, crc32))

    # Also check header at offset 0 for Yi/Ambarella firmware table
    # Standard Ambarella FW header is 2048 bytes (0x800), partition table pointers or sizes
    for i, (hdr_start, payload_start, img_len, mem_addr, ver_num, ver_date, flag, crc32) in enumerate(parts):
        payload = data[payload_start:payload_start + img_len]
        # Identify partition type heuristically
        sig = payload[:16]
        kind = "bin"
        if sig.startswith(b"hsqs") or sig.startswith(b"sqsh"):
            kind = "squashfs"
        elif sig.startswith(b"\x1f\x8b"):
            kind = "gzip"
        elif sig.startswith(b"\x27\x05\x19\x56"):
            kind = "uImage"
        elif b"orccode.bin" in payload[:4096] or b"orcme.bin" in payload[:4096]:
            kind = "dsp_ucode"
        elif b"ROMFS" in payload[:64] or b".bin" in payload[:128] or b"cc_3d" in payload[:65536]:
            kind = "romfs_or_iq"
        elif b"Ambarella" in payload[:65536] and b"ThreadX" in payload[:500000]:
            kind = "rtos_pri"
        elif b"Linux version" in payload[:500000]:
            kind = "linux"

        out_name = f"part_{i:02d}_{kind}_0x{hdr_start:08x}.bin"
        out_path = os.path.join(OUT_DIR, out_name)
        with open(out_path, "wb") as out:
            out.write(payload)
        print(f"  part {i:02d}: hdr=0x{hdr_start:08x} payload=0x{payload_start:08x} size={img_len:10,d} ({img_len/1024/1024:5.2f} MB) mem=0x{mem_addr:08x} ver=0x{ver_num:x} date=0x{ver_date:x} -> {out_name}")

if __name__ == "__main__":
    main()
