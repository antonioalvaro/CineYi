#!/usr/bin/env node
import fs from "fs";

const b = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/06_rtos_pri.bin");
const BASE = 0x20000;

function findMovwMovt(va) {
  const regs = new Array(16).fill(null);
  const hits = [];
  for (let off = 0; off < b.length - 4; off += 4) {
    const ins = b.readUInt32LE(off);
    if ((ins >>> 28) !== 0xe) continue;
    const op = (ins >>> 20) & 0xff;
    if (op === 0x30) {
      const rd = (ins >>> 12) & 0xf;
      regs[rd] = { lo: (((ins >>> 16) & 0xf) << 12) | (ins & 0xfff), off };
    } else if (op === 0x34) {
      const rd = (ins >>> 12) & 0xf;
      const hi = (((ins >>> 16) & 0xf) << 12) | (ins & 0xfff);
      if (regs[rd] && off - regs[rd].off <= 32) {
        const val = ((hi << 16) | regs[rd].lo) >>> 0;
        if (val === va) hits.push({ off: regs[rd].off, va: BASE + regs[rd].off, rd });
      }
    }
  }
  return hits;
}

// 1. Check shell memory poke commands in RTOS
const str = b.toString("latin1");
console.log("=== Shell memory read/write commands ===");
for (const cmd of ["writel", "writew", "writeb", "readl", "readw", "readb", "memtest", "poke", "mw "]) {
  const p = str.indexOf(cmd);
  if (p !== -1) console.log(`  ${cmd.padEnd(8)} @0x${p.toString(16)}: ${str.slice(Math.max(0, p - 20), p + 60).replace(/[^\x20-\x7e]/g, " ")}`);
}

// 2. Find code refs to key strings
for (const needle of [
  "vdostrm10bit",
  "CMD_DSP_ENC_FLOW_MAX_CFG",
  "== PRIMARY: H265 ==",
  "H.265 Bits 0x%x size %d Desc 0x%x size %d",
  "Not Support 10Bits AVC",
  "enctype",
]) {
  const off = b.indexOf(needle);
  if (off === -1) continue;
  // Walk back to null terminator to get exact string start
  let s = off;
  while (s > 0 && b[s - 1] !== 0) s--;
  const va = BASE + s;
  const refs = findMovwMovt(va);
  console.log(`\n"${needle}" (str va=0x${va.toString(16)}): refs=${refs.map(r => `0x${r.va.toString(16)}(r${r.rd})`).join(", ")}`);
}
