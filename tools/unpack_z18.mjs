#!/usr/bin/env node
import fs from "fs";
import path from "path";

const fwPath = "/config/workspace/yi4kplus-mod/firmware/1530090343873_fw.bin";
const outDir = "/config/workspace/yi4kplus-mod/firmware/unpacked";
const data = fs.readFileSync(fwPath);

const KEY = Buffer.from("xiaoyi firmware--z18", "ascii"); // 20 bytes
const START_OFF = 0x8ac;
// At START_OFF + 14, raw zero bytes decrypt to "yi firmwar" => key index 4 at +14 => key index 10 at +0
const KEY_SHIFT = 10;

// Decrypt entire payload region from START_OFF
const dec = Buffer.alloc(data.length - START_OFF);
for (let i = 0; i < dec.length; i++) {
  dec[i] = data[START_OFF + i] ^ KEY[(i + KEY_SHIFT) % KEY.length];
}

const slots = [
  { idx: 0, name: "00_bst", size: data.readUInt32LE(0x20 + 0 * 8 + 4) },
  { idx: 1, name: "01_bld", size: data.readUInt32LE(0x20 + 1 * 8 + 4) },
  { idx: 2, name: "02_pba_or_sec", size: data.readUInt32LE(0x20 + 2 * 8 + 4) },
  { idx: 3, name: "03_dtb_or_hal", size: data.readUInt32LE(0x20 + 3 * 8 + 4) },
  { idx: 6, name: "06_rtos_pri", size: data.readUInt32LE(0x20 + 6 * 8 + 4) },
  { idx: 7, name: "07_dsp_ucode", size: data.readUInt32LE(0x20 + 7 * 8 + 4) },
  { idx: 8, name: "08_romfs", size: data.readUInt32LE(0x20 + 8 * 8 + 4) },
  { idx: 9, name: "09_linux", size: data.readUInt32LE(0x20 + 9 * 8 + 4) },
  { idx: 10, name: "10_rootfs", size: data.readUInt32LE(0x20 + 10 * 8 + 4) },
];

fs.mkdirSync(outDir, { recursive: true });
let cur = 0;
for (const s of slots) {
  const partRaw = dec.subarray(cur, cur + s.size);
  const crc32 = partRaw.readUInt32LE(0x00);
  const verNum = partRaw.readUInt32LE(0x04);
  const verDate = partRaw.readUInt32LE(0x08);
  const imgLen = partRaw.readUInt32LE(0x0c);
  const memAddr = partRaw.readUInt32LE(0x10);
  const flag = partRaw.readUInt32LE(0x14);
  const hdrMagic = partRaw.readUInt32LE(0x18);
  const payload = partRaw.subarray(0x100, 0x100 + Math.min(imgLen || (s.size - 0x100), s.size - 0x100));
  const sigHex = payload.subarray(0, 16).toString("hex");
  const sigAsc = [...payload.subarray(0, 16)].map(b => (b >= 32 && b < 127 ? String.fromCharCode(b) : ".")).join("");

  console.log(
    `${s.name.padEnd(15)} off=0x${(START_OFF + cur).toString(16).padStart(8, "0")} ` +
    `magic=0x${hdrMagic.toString(16).padStart(8, "0")} imgLen=${String(imgLen).padStart(10)} ` +
    `mem=0x${memAddr.toString(16).padStart(8, "0")} ver=0x${verNum.toString(16)} ` +
    `sig=${sigAsc} (${sigHex.slice(0, 16)})`
  );
  fs.writeFileSync(path.join(outDir, `${s.name}.bin`), payload);
  cur += s.size;
}
