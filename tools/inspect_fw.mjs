#!/usr/bin/env node
import fs from "fs";
import path from "path";

const fwPath = process.argv[2] || "/config/workspace/yi4kplus-mod/firmware/1530090343873_fw.bin";
const outDir = process.argv[3] || "/config/workspace/yi4kplus-mod/firmware/unpacked";

const data = fs.readFileSync(fwPath);
console.log(`File: ${fwPath}`);
console.log(`Size: ${data.length.toLocaleString()} bytes (${(data.length / 1024 / 1024).toFixed(2)} MB)`);
console.log(`First 64 bytes hex: ${data.subarray(0, 64).toString("hex")}`);
const asciiHead = [...data.subarray(0, 64)].map(b => (b >= 32 && b < 127 ? String.fromCharCode(b) : ".")).join("");
console.log(`First 64 bytes asc: ${asciiHead}`);

// Helper to find ASCII strings matching a regex in a buffer
function findStrings(buf, regex, limit = 15) {
  const results = new Set();
  const str = buf.toString("latin1");
  let m;
  const re = new RegExp(regex.source, regex.flags.includes("g") ? regex.flags : regex.flags + "g");
  while ((m = re.exec(str)) !== null) {
    results.add(m[0]);
    if (results.size >= limit) break;
  }
  return [...results];
}

// Search header + early bytes for model/version
const headBuf = data.subarray(0, Math.min(data.length, 4 * 1024 * 1024));
for (const [label, re] of [
  ["Z18/Z16", /Z1[68][^\x00\r\n]{0,40}/g],
  ["Version", /1\.\d+\.\d+[^\x00\r\n]{0,30}/g],
  ["Ambarella", /Ambarella[^\x00\r\n]{0,60}/g],
  ["Model/Chip", /(A9SE|H2[ _-]|H22|IMX377|YDXJ)[^\x00\r\n]{0,40}/gi],
]) {
  const hits = findStrings(headBuf, re, 10);
  if (hits.length) console.log(`${label}:`, hits);
}

// Locate Ambarella partition header magic 0x8732dfe6 (LE: e6 df 32 87)
const magic = Buffer.from([0xe6, 0xdf, 0x32, 0x87]);
const offsets = [];
let idx = 0;
while ((idx = data.indexOf(magic, idx)) !== -1) {
  offsets.push(idx);
  idx += 4;
}
console.log(`\nFound ${offsets.length} occurrences of Ambarella partition magic 0x8732dfe6:`);

fs.mkdirSync(outDir, { recursive: true });
const parts = [];
for (const pos of offsets) {
  const hdrStart = pos - 24;
  if (hdrStart < 0 || hdrStart + 256 > data.length) continue;
  const crc32 = data.readUInt32LE(hdrStart + 0);
  const verNum = data.readUInt32LE(hdrStart + 4);
  const verDate = data.readUInt32LE(hdrStart + 8);
  const imgLen = data.readUInt32LE(hdrStart + 12);
  const memAddr = data.readUInt32LE(hdrStart + 16);
  const flag = data.readUInt32LE(hdrStart + 20);
  const payloadStart = hdrStart + 256;
  if (imgLen === 0 || payloadStart + imgLen > data.length) {
    console.log(`  [skip] hdr@0x${hdrStart.toString(16)}: len=0x${imgLen.toString(16)} mem=0x${memAddr.toString(16)}`);
    continue;
  }
  parts.push({ hdrStart, payloadStart, imgLen, memAddr, verNum, verDate, flag, crc32 });
}

parts.forEach((p, i) => {
  const payload = data.subarray(p.payloadStart, p.payloadStart + p.imgLen);
  const sig = payload.subarray(0, 16);
  let kind = "bin";
  if (sig.subarray(0, 4).toString("latin1") === "hsqs" || sig.subarray(0, 4).toString("latin1") === "sqsh") {
    kind = "squashfs";
  } else if (sig[0] === 0x1f && sig[1] === 0x8b) {
    kind = "gzip";
  } else if (sig.readUInt32BE(0) === 0x27051956) {
    kind = "uImage";
  } else if (payload.indexOf("orccode.bin") !== -1 || payload.indexOf("orcme.bin") !== -1) {
    kind = "dsp_ucode";
  } else if (payload.indexOf("ThreadX") !== -1 || payload.indexOf("AmbaShell") !== -1) {
    kind = "rtos_pri";
  } else if (payload.indexOf("cc_3d") !== -1 || payload.indexOf("iq_") !== -1 || payload.indexOf("tone_curve") !== -1) {
    kind = "romfs_iq";
  } else if (payload.indexOf("Linux version") !== -1) {
    kind = "linux";
  }

  const outName = `part_${String(i).padStart(2, "0")}_${kind}_0x${p.hdrStart.toString(16)}.bin`;
  fs.writeFileSync(path.join(outDir, outName), payload);
  console.log(
    `  part ${String(i).padStart(2, "0")}: hdr=0x${p.hdrStart.toString(16).padStart(8, "0")} ` +
    `size=${String(p.imgLen).padStart(10)} (${(p.imgLen / 1024 / 1024).toFixed(2).padStart(5)} MB) ` +
    `mem=0x${p.memAddr.toString(16).padStart(8, "0")} ver=0x${p.verNum.toString(16)} date=0x${p.verDate.toString(16)} -> ${outName}`
  );

  // Quick keyword scan on interesting partitions
  if (kind === "rtos_pri" || kind === "dsp_ucode" || kind === "romfs_iq") {
    for (const [k, re] of [
      ["HEVC/H265", /[^\x00-\x1f]{0,20}(hevc|h265|h\.265|main10|10bit|10-bit)[^\x00-\x1f]{0,30}/gi],
      ["UCODE", /[^\x00-\x1f]{0,10}(orccode|orcme|orcmdxf|ucode)[^\x00-\x1f]{0,30}/gi],
      ["GOP", /[^\x00-\x1f]{0,20}(gop_n|gop_m|idr_interval|all_intra|gop_size)[^\x00-\x1f]{0,20}/gi],
      ["GAMMA/LOG", /[^\x00-\x1f]{0,15}(tone_curve|gamma_table|cc_3d|slog|clog|log_curve)[^\x00-\x1f]{0,25}/gi],
    ]) {
      const hits = findStrings(payload, re, 8);
      if (hits.length) console.log(`    [${k}] (${hits.length}+):`, hits);
    }
  }
});
