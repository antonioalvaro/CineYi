#!/usr/bin/env node
import fs from "fs";
import path from "path";

const dir = "/config/workspace/yi4kplus-mod/firmware/unpacked";

// 1. Deep scan 07_dsp_ucode.bin specifically for hevc/h265/10bit/enc
const ucode = fs.readFileSync(path.join(dir, "07_dsp_ucode.bin"));
const ucodeStr = ucode.toString("latin1");
console.log("=== 07_dsp_ucode.bin: HEVC / H265 / 10bit / ENC strings ===");
for (const [label, re] of [
  ["HEVC/H265", /[\x20-\x7e]{0,30}(hevc|h265)[\x20-\x7e]{0,45}/gi],
  ["10bit", /[\x20-\x7e]{0,30}(10bit|10_bit|main10|is_10bit)[\x20-\x7e]{0,45}/gi],
  ["ENC_CODEC", /[\x20-\x7e]{0,25}(enc_type|coding_type|h265_enc|hevc_enc|avc_enc)[\x20-\x7e]{0,45}/gi],
]) {
  const hits = new Set();
  let m;
  while ((m = re.exec(ucodeStr)) !== null) {
    hits.add(m[0].trim());
    if (hits.size >= 40) break;
  }
  console.log(`\n  [${label}] (${hits.size} hits):`);
  for (const h of hits) console.log(`    ${h}`);
}

// 2. Inspect context around key RTOS strings in 06_rtos_pri.bin
const rtos = fs.readFileSync(path.join(dir, "06_rtos_pri.bin"));
const rtosStr = rtos.toString("latin1");
console.log("\n=== 06_rtos_pri.bin: Context around 10bit / H265 shell commands ===");
for (const needle of ["vdostrm10bit", "deType: 0 -> H264", "ConfigVideoEncH265Stream", "CMD_ENCODER_UPDATE_GOP_STRUCTURE"]) {
  const pos = rtosStr.indexOf(needle);
  if (pos !== -1) {
    const start = Math.max(0, pos - 300);
    const end = Math.min(rtosStr.length, pos + 500);
    const chunk = rtosStr.slice(start, end).replace(/[^\x20-\x7e\n]/g, " ");
    console.log(`\n--- Around "${needle}" (offset 0x${pos.toString(16)}) ---`);
    console.log(chunk.replace(/\s{3,}/g, "\n  "));
  }
}

// 3. List all files in 08_romfs.bin (detect stride from distance between bitmaps_us.bin and bitmaps_cn.bin)
const romfs = fs.readFileSync(path.join(dir, "08_romfs.bin"));
const p0 = romfs.indexOf("bitmaps_us.bin");
const p1 = romfs.indexOf("bitmaps_cn.bin");
const stride = p1 - p0;
const count = romfs.readUInt32LE(4);
console.log(`\n=== 08_romfs.bin (${count} files, stride=${stride}) ===`);
for (let i = 0; i < count; i++) {
  const off = p0 + i * stride;
  const nameRaw = romfs.subarray(off, off + stride - 12);
  const nul = nameRaw.indexOf(0);
  const name = nameRaw.subarray(0, nul === -1 ? nameRaw.length : nul).toString("ascii");
  const fsize = romfs.readUInt32LE(off + stride - 12);
  const foff = romfs.readUInt32LE(off + stride - 8);
  if (/cc_|iq_|gamma|tone|flat|video|imx377|lut|log/i.test(name)) {
    console.log(`  [${String(i).padStart(2, "0")}] ${name.padEnd(44)} size=${String(fsize).padStart(10)} off=0x${foff.toString(16)}`);
  }
}
