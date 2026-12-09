#!/usr/bin/env node
import fs from "fs";
import path from "path";

const fwPath = "/config/workspace/yi4kplus-mod/firmware/1530090343873_fw.bin";
const outDir = "/config/workspace/yi4kplus-mod/firmware/unpacked";
const data = fs.readFileSync(fwPath);

console.log(`Total file size: ${data.length} (0x${data.length.toString(16)})`);

// Dump header pairs starting at offset 0x20 (32)
console.log("\nHeader (crc32, size) table starting at 0x20:");
let totalSize = 0;
const entries = [];
for (let i = 0; i < 32; i++) {
  const off = 0x20 + i * 8;
  const crc = data.readUInt32LE(off);
  const sz = data.readUInt32LE(off + 4);
  if (crc !== 0 || sz !== 0) {
    console.log(`  slot ${String(i).padStart(2, "0")} @0x${off.toString(16)}: crc=0x${crc.toString(16).padStart(8, "0")} size=${String(sz).padStart(10)} (0x${sz.toString(16)})`);
    entries.push({ slot: i, crc, sz });
    totalSize += sz;
  }
}
console.log(`Sum of slot sizes: ${totalSize}`);
console.log(`File size - sum:   ${data.length - totalSize} (0x${(data.length - totalSize).toString(16)})`);

// Also check ASCII strings around 0x100..0x800
const hdrRest = data.subarray(0x100, 0x900);
const ascii = [...hdrRest].map(b => (b >= 32 && b < 127 ? String.fromCharCode(b) : ".")).join("");
console.log("\nHeader 0x100..0x300 ascii:");
for (let i = 0; i < 512; i += 64) {
  console.log(`  0x${(0x100 + i).toString(16)}: ${ascii.slice(i, i + 64)}`);
}
