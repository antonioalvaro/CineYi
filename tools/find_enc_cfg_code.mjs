#!/usr/bin/env node
import fs from "fs";

const b = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/06_rtos_pri.bin");
const BASE = 0x20000;

// Decode ARM32 MOVW (cond 0011 0000 imm4 Rd imm12) and MOVT (cond 0011 0100 imm4 Rd imm12)
function findArmMovwMovt(targetMin, targetMax) {
  const regs = new Array(16).fill(null);
  const hits = [];
  for (let off = 0; off < b.length - 4; off += 4) {
    const ins = b.readUInt32LE(off);
    const op = (ins >>> 20) & 0xff;
    if ((ins >>> 28) !== 0xe) continue;
    if (op === 0x30) {
      // MOVW
      const rd = (ins >>> 12) & 0xf;
      const imm16 = (((ins >>> 16) & 0xf) << 12) | (ins & 0xfff);
      regs[rd] = { lo: imm16, off };
    } else if (op === 0x34) {
      // MOVT
      const rd = (ins >>> 12) & 0xf;
      const hi = (((ins >>> 16) & 0xf) << 12) | (ins & 0xfff);
      if (regs[rd] && off - regs[rd].off <= 32) {
        const val = ((hi << 16) | regs[rd].lo) >>> 0;
        if (val >= targetMin && val <= targetMax) {
          hits.push({ off: regs[rd].off, va: BASE + regs[rd].off, rd, val });
        }
      }
    }
  }
  return hits;
}

console.log("=== ARM32 MOVW/MOVT refs to 0x00a08880..0x00a08d00 ===");
for (const h of findArmMovwMovt(0x00a08880, 0x00a08d00)) {
  console.log(`  code file=0x${h.off.toString(16)} va=0x${h.va.toString(16)} r${h.rd} = 0x${h.val.toString(16)}`);
}

// Also check for literal pointers to 0x00a08880..0x00a08d00
console.log("\n=== Literal pool refs to 0x00a08880..0x00a08d00 ===");
for (let off = 0; off < b.length - 4; off += 4) {
  const v = b.readUInt32LE(off);
  if (v >= 0x00a08880 && v <= 0x00a08d00 && (off < 0x9e8800 || off > 0x9e9000)) {
    console.log(`  lit file=0x${off.toString(16)} va=0x${(BASE + off).toString(16)} -> 0x${v.toString(16)}`);
  }
}

// Also find ARM32 MOVW/MOVT refs to string "H264[%d] H265[%d] Mjpg[%d]" (va=0x66c0cd) or "ResLimit"
const resOff = b.indexOf("ResLimit Piv[%d]");
if (resOff !== -1) {
  const resVa = BASE + resOff;
  console.log(`\n=== Refs to "ResLimit Piv[%d]" (va=0x${resVa.toString(16)}) ===`);
  for (const h of findArmMovwMovt(resVa - 0x40, resVa + 0x40)) {
    console.log(`  code file=0x${h.off.toString(16)} va=0x${h.va.toString(16)} r${h.rd} = 0x${h.val.toString(16)}`);
  }
}
