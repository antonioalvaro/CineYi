#!/usr/bin/env node
import fs from "fs";

const b = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/06_rtos_pri.bin");
const BASE = 0x20000;

// 1. Search for literal 0x0100000F (LE: 0f 00 00 01)
const lit = Buffer.from([0x0f, 0x00, 0x00, 0x01]);
console.log("=== Literal 0x0100000F occurrences ===");
let idx = 0;
while ((idx = b.indexOf(lit, idx)) !== -1) {
  if (idx % 4 === 0) console.log(`  file=0x${idx.toString(16)} va=0x${(BASE + idx).toString(16)}`);
  idx += 4;
}

// 2. Search for ARM32 MOV Rd, #0x01000000 (0xe3a0d401) or MOVW #0x000f (0xe300d00f) + MOVT #0x0100 (0xe340d100)
console.log("\n=== ARM32 MOVW #0x000F / MOVT #0x0100 or MOV #0x01000000 + ORR #0x0F ===");
for (let off = 0; off < b.length - 16; off += 4) {
  const ins = b.readUInt32LE(off);
  // MOVW: cond=1110, 0011 0000 imm4 Rd imm12 => (ins & 0xfff00fff) === 0xe300000f
  if ((ins & 0xfff00fff) === 0xe300000f && ((ins >>> 16) & 0xf) === 0) {
    // Check next 4 instructions for MOVT #0x0100: (ins2 & 0xfff00fff) === 0xe3400100
    for (let k = 4; k <= 16; k += 4) {
      const ins2 = b.readUInt32LE(off + k);
      if ((ins2 & 0xfff00fff) === 0xe3400100) {
        console.log(`  MOVW/MOVT 0x0100000F at file=0x${off.toString(16)} va=0x${(BASE + off).toString(16)}`);
      }
    }
  }
  // MOV Rd, #0x01000000: e3a0R401 => (ins & 0xffff0fff) === 0xe3a00401
  if ((ins & 0xffff0fff) === 0xe3a00401) {
    const rd = (ins >>> 12) & 0xf;
    for (let k = 4; k <= 24; k += 4) {
      const ins2 = b.readUInt32LE(off + k);
      // ORR Rd, Rd, #0x0f => e38RdRd00f
      if ((ins2 & 0xffff0fff) === (0xe380000f | (rd << 16)) && ((ins2 >>> 12) & 0xf) === rd) {
        console.log(`  MOV+ORR 0x0100000F (r${rd}) at file=0x${off.toString(16)} va=0x${(BASE + off).toString(16)}`);
      }
      // ADD Rd, Rd, #0x0f => e28RdRd00f
      if ((ins2 & 0xffff0fff) === (0xe280000f | (rd << 16)) && ((ins2 >>> 12) & 0xf) === rd) {
        console.log(`  MOV+ADD 0x0100000F (r${rd}) at file=0x${off.toString(16)} va=0x${(BASE + off).toString(16)}`);
      }
    }
  }
}
