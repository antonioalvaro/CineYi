#!/usr/bin/env node
import fs from "fs";
import path from "path";

const dir = "/config/workspace/yi4kplus-mod/firmware/unpacked";

function listAmbaRomfs(binPath, label) {
  const buf = fs.readFileSync(binPath);
  const magic = buf.readUInt32LE(0);
  const count = buf.readUInt32LE(4);
  console.log(`\n=== ${label} (${path.basename(binPath)}) magic=0x${magic.toString(16)} count=${count} ===`);
  // Entry format in Ambarella ROMFS (0x66fc328a):
  // Let's detect entry stride (usually 128 bytes: 64-116 bytes name + offset + size, or 128-byte fixed struct)
  // First filename starts at offset 8? Let's inspect first 256 bytes!
  // Actually let's find all null-terminated filenames + their size/offset
  const headerSample = buf.subarray(0, 512);
  // Check where second filename starts
  // Entry struct in AmbaROMFS: char name[116], uint32 offset, uint32 size, uint32 magic (0x66fc328a) => 128 bytes!
  let stride = 0;
  for (const s of [128, 76, 80, 96, 132, 136, 256]) {
    if (8 + s + 4 <= buf.length && buf.readUInt32LE(8 + s - 4) === magic) {
      stride = s;
      break;
    }
  }
  if (!stride) {
    // fallback: print first 320 bytes ascii
    const asc = [...buf.subarray(0, 320)].map(b => (b >= 32 && b < 127 ? String.fromCharCode(b) : ".")).join("");
    console.log("  Could not auto-detect stride; first 320 bytes:", asc);
    return [];
  }
  console.log(`  Detected entry stride: ${stride} bytes`);
  const files = [];
  for (let i = 0; i < count; i++) {
    const off = 8 + i * stride;
    const nameRaw = buf.subarray(off, off + stride - 12);
    const nul = nameRaw.indexOf(0);
    const name = nameRaw.subarray(0, nul === -1 ? nameRaw.length : nul).toString("ascii");
    const fsize = buf.readUInt32LE(off + stride - 12);
    const foff = buf.readUInt32LE(off + stride - 8);
    files.push({ name, foff, fsize });
    console.log(`  [${String(i).padStart(2, "0")}] ${name.padEnd(48)} size=${String(fsize).padStart(10)} off=0x${foff.toString(16)}`);
  }
  return files;
}

listAmbaRomfs(path.join(dir, "07_dsp_ucode.bin"), "DSP UCODE");
listAmbaRomfs(path.join(dir, "08_romfs.bin"), "ROMFS");

function grepStrings(binPath, label, patterns) {
  const buf = fs.readFileSync(binPath);
  const str = buf.toString("latin1");
  console.log(`\n=== String scan: ${label} (${(buf.length/1024/1024).toFixed(2)} MB) ===`);
  for (const [name, re, limit] of patterns) {
    const hits = new Set();
    let m;
    while ((m = re.exec(str)) !== null) {
      const cleaned = m[0].replace(/[^\x20-\x7e]/g, "").trim();
      if (cleaned.length >= 4) hits.add(cleaned);
      if (hits.size >= limit) break;
    }
    console.log(`  [${name}] (${hits.size} shown):`);
    for (const h of hits) console.log(`    ${h}`);
  }
}

grepStrings(path.join(dir, "07_dsp_ucode.bin"), "07_dsp_ucode.bin", [
  ["UCODE Version/Build", /[\x20-\x7e]{0,30}(H2|hevc|h265|avc|h264|10bit|main10|ucode|svn|rev)[\x20-\x7e]{0,50}/gi, 25],
]);

grepStrings(path.join(dir, "06_rtos_pri.bin"), "06_rtos_pri.bin", [
  ["HEVC / H.265 / 10-bit", /[\x20-\x7e]{0,25}(hevc|h265|h\.265|main10|10bit|10_bit|10-bit|hdr10)[\x20-\x7e]{0,40}/gi, 40],
  ["GOP / Intra", /[\x20-\x7e]{0,25}(gop_n|gop_m|idr_interval|all_i|intra_refresh|gop_struct|h264_gop|hevc_gop)[\x20-\x7e]{0,35}/gi, 25],
  ["Gamma / Tone / Log", /[\x20-\x7e]{0,25}(tone_curve|gamma|log_curve|flat_color|color_style|cc_3d|ia2)[\x20-\x7e]{0,35}/gi, 25],
]);
