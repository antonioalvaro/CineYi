#!/usr/bin/env node
import fs from "fs";

const dngPath = process.argv[2] || "/config/workspace/yi4kplus-mod/firmware/Y0020384.DNG";
const buf = fs.readFileSync(dngPath);
const le = buf.toString("ascii", 0, 2) === "II";
const u16 = off => (le ? buf.readUInt16LE(off) : buf.readUInt16BE(off));
const u32 = off => (le ? buf.readUInt32LE(off) : buf.readUInt32BE(off));
const i32 = off => (le ? buf.readInt32LE(off) : buf.readInt32BE(off));

const TAGS = {
  0x0100: "ImageWidth",
  0x0101: "ImageLength",
  0x0102: "BitsPerSample",
  0x010f: "Make",
  0x0110: "Model",
  0x0131: "Software",
  0x014a: "SubIFDs",
  0x8769: "ExifIFD",
  0xc612: "DNGVersion",
  0xc614: "UniqueCameraModel",
  0xc61a: "BlackLevel",
  0xc61d: "WhiteLevel",
  0xc621: "ColorMatrix1",
  0xc622: "ColorMatrix2",
  0xc623: "CameraCalibration1",
  0xc624: "CameraCalibration2",
  0xc628: "AsShotNeutral",
  0xc62a: "BaselineExposure",
  0xc65a: "CalibrationIlluminant1",
  0xc65b: "CalibrationIlluminant2",
  0xc68d: "ActiveArea",
  0xc714: "ForwardMatrix1",
  0xc715: "ForwardMatrix2",
};

const TYPE_SIZE = { 1: 1, 2: 1, 3: 2, 4: 4, 5: 8, 6: 1, 7: 1, 8: 2, 9: 4, 10: 8, 11: 4, 12: 8 };

function readVal(type, count, valOff) {
  const sz = (TYPE_SIZE[type] || 1) * count;
  const off = sz <= 4 ? valOff : u32(valOff);
  if (type === 2) return buf.toString("ascii", off, off + count).replace(/\0+$/, "");
  const out = [];
  for (let i = 0; i < Math.min(count, 16); i++) {
    if (type === 1 || type === 7) out.push(buf[off + i]);
    else if (type === 3) out.push(u16(off + i * 2));
    else if (type === 4) out.push(u32(off + i * 4));
    else if (type === 5) out.push(u32(off + i * 8) / (u32(off + i * 8 + 4) || 1));
    else if (type === 10) out.push(i32(off + i * 8) / (i32(off + i * 8 + 4) || 1));
  }
  return count === 1 ? out[0] : out;
}

function dumpIFD(ifdOff, name) {
  const n = u16(ifdOff);
  console.log(`\n=== ${name} @0x${ifdOff.toString(16)} (${n} entries) ===`);
  const subIfds = [];
  for (let i = 0; i < n; i++) {
    const e = ifdOff + 2 + i * 12;
    const tag = u16(e);
    const type = u16(e + 2);
    const count = u32(e + 4);
    const tname = TAGS[tag];
    if (tname) {
      const val = readVal(type, count, e + 8);
      if (Array.isArray(val) && typeof val[0] === "number") {
        console.log(`  ${tname.padEnd(24)}: [${val.map(v => Number.isInteger(v) ? v : v.toFixed(5)).join(", ")}]`);
      } else {
        console.log(`  ${tname.padEnd(24)}: ${JSON.stringify(val)}`);
      }
      if (tag === 0x014a) {
        for (const s of (Array.isArray(val) ? val : [val])) subIfds.push(s);
      }
    }
  }
  subIfds.forEach((s, idx) => dumpIFD(s, `SubIFD[${idx}]`));
}

console.log(`DNG: ${dngPath} (${(buf.length / 1024 / 1024).toFixed(2)} MB, endian=${le ? "LE" : "BE"})`);
dumpIFD(u32(4), "IFD0");
