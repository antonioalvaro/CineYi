#!/usr/bin/env node
import fs from "fs";

const rtos = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/06_rtos_pri.bin");
const str = rtos.toString("latin1");

function dumpMatches(label, regex, limit = 50) {
  const hits = new Set();
  let m;
  while ((m = regex.exec(str)) !== null) {
    const s = m[0].replace(/[^\x20-\x7e]/g, " ").replace(/\s+/g, " ").trim();
    if (s.length >= 6) hits.add(s);
    if (hits.size >= limit) break;
  }
  console.log(`\n=== ${label} (${hits.size} shown) ===`);
  for (const h of hits) console.log("  " + h);
}

// 1. All "Usage: t ..." commands
dumpMatches("RTOS Usage: t ... commands", /Usage:\s*t\s+[^\x00]{3,140}/g, 80);

// 2. DSP config commands (around vdostrm10bit)
const dspPos = str.indexOf("vdointc2y10bit");
console.log("\n=== Around vdointc2y10bit (0x" + dspPos.toString(16) + ") -2500..+1500 ===");
const dspSlice = str.slice(Math.max(0, dspPos - 2500), dspPos + 1500)
  .replace(/[^\x20-\x7e\n]/g, "\n")
  .split("\n")
  .map(l => l.trim())
  .filter(l => l.length >= 3);
console.log(dspSlice.join("\n"));

// 3. Bitrate / GOP / encoder test commands
dumpMatches("Bitrate / GOP / Enc commands", /Usage:[^\x00]{0,120}(bitrate|gop|h265|hevc|10bit|enc|rec|video)[^\x00]{0,80}/gi, 50);

// 4. Image / IQ / CC / Gamma commands
dumpMatches("IQ / Gamma / CC commands", /Usage:[^\x00]{0,120}(gamma|tone|cc|lut|iq|adj|img|color)[^\x00]{0,80}/gi, 50);
