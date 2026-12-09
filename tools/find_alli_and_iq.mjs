#!/usr/bin/env node
import fs from "fs";
import path from "path";

const rtos = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/06_rtos_pri.bin");
const BASE = 0x20000;

// 1. Find where ConfigVideoEncH265Stream (around 0x204800..0x205300) writes [fp, #-0x302] (N) or [fp, #-0x303] (M)
console.log("=== Stores to [fp, #-0x300..-0x308] in 0x204800..0x205300 ===");
for (let va = 0x204800; va < 0x205300; va += 4) {
  const ins = rtos.readUInt32LE(va - BASE);
  const rn = (ins >>> 16) & 0xf;
  const rd = (ins >>> 12) & 0xf;
  if (rn !== 11) continue; // fp = r11
  // STRB imm: 0x054b_R_imm (u=0, b=1, l=0)
  if ((ins & 0x0ff00000) === 0x05400000) {
    const imm = ins & 0xfff;
    if (imm >= 0x2f8 && imm <= 0x318) {
      console.log(`  0x${va.toString(16)}: strb r${rd}, [fp, #-0x${imm.toString(16)}] (cmd+0x${(0x318 - imm).toString(16)})`);
    }
  }
  // STRH imm: 0x014b_R_immH_b_immL (u=0, l=0)
  if ((ins & 0x0fc000f0) === 0x014000b0) {
    const imm = (((ins >>> 8) & 0xf) << 4) | (ins & 0xf);
    // wait: strh imm is 8-bit max (0xff), so [fp, #-0x302] uses a base register!
  }
}

// Also find where "ConfigVideoEncH265Stream" string is referenced, and search for strh [r?, #+0x16] in 0x204800..0x205400
console.log("\n=== STRH [r?, #+0x16] (N) and STRB [r?, #+0x15] (M) in 0x204800..0x205400 ===");
for (let va = 0x204800; va < 0x205400; va += 4) {
  const ins = rtos.readUInt32LE(va - BASE);
  // STRH [rn, #+0x16]: (ins & 0x0fd00ff0) === 0x01c001b6
  if ((ins & 0x0fd00ff0) === 0x01c001b6) {
    console.log(`  0x${va.toString(16)}: strh r${(ins>>>12)&0xf}, [r${(ins>>>16)&0xf}, #+0x16]`);
  }
  // STRB [rn, #+0x15]: (ins & 0x0fd00fff) === 0x05c00015
  if ((ins & 0x0fd00fff) === 0x05c00015) {
    console.log(`  0x${va.toString(16)}: strb r${(ins>>>12)&0xf}, [r${(ins>>>16)&0xf}, #+0x15]`);
  }
}

// 2. Check where cc_flat_color_video.bin and adj_video_default_00_Imx377 are referenced, and dump t img / t ia2 commands
const s = rtos.toString("latin1");
console.log("\n=== t img / ituner / cc_3d load commands ===");
for (const k of ["cc_flat_color_video.bin", "cc_native_video.bin", "load_cc", "t img ", "ituner", "-cc ", "tone_curve"]) {
  let idx = 0, c = 0;
  while ((idx = s.indexOf(k, idx)) !== -1 && c < 3) {
    console.log(`  [${k} @0x${idx.toString(16)}]: ` + s.slice(Math.max(0, idx - 60), idx + 120).replace(/[^\x20-\x7e]/g, " ").replace(/ {2,}/g, " "));
    idx += k.length; c++;
  }
}

// 3. Unpack cc_flat_color_video.bin, cc_native_video.bin, cc3d_cc_bw_gamma_lin_video.bin from 08_romfs.bin!
const romfs = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/08_romfs.bin");
const iqDir = "/config/workspace/yi4kplus-mod/firmware/unpacked/iq";
fs.mkdirSync(iqDir, { recursive: true });
const p0 = romfs.indexOf("bitmaps_us.bin");
const p1 = romfs.indexOf("bitmaps_cn.bin");
const stride = p1 - p0;
const count = romfs.readUInt32LE(4);
console.log("\n=== Unpacking IQ/CC files from 08_romfs.bin ===");
for (let i = 0; i < count; i++) {
  const off = p0 + i * stride;
  const nameRaw = romfs.subarray(off, off + stride - 12);
  const nul = nameRaw.indexOf(0);
  const name = nameRaw.subarray(0, nul === -1 ? nameRaw.length : nul).toString("ascii");
  const fsize = romfs.readUInt32LE(off + stride - 12);
  const foff = romfs.readUInt32LE(off + stride - 8);
  if (/cc_|VideoCc|adj_video_default_00_Imx377|capture1_CC/i.test(name)) {
    fs.writeFileSync(path.join(iqDir, name), romfs.subarray(foff, foff + fsize));
    console.log(`  Extracted ${name} (${fsize} bytes)`);
  }
}
