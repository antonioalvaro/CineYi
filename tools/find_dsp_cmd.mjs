#!/usr/bin/env node
import fs from "fs";

const rtos = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/06_rtos_pri.bin");
const str = rtos.toString("latin1");

// Find the command table strings around "Setup DSP config" and "dsp"
const pos = str.indexOf("Setup DSP config");
console.log("=== Around 'Setup DSP config' ===");
const slice = str.slice(pos - 1200, pos + 1800)
  .replace(/[^\x20-\x7e\n]/g, "\n")
  .split("\n")
  .map(l => l.trim())
  .filter(l => l.length >= 2);
console.log(slice.slice(0, 120).join("\n"));

// Also check for "dsp" shell command registration strings
console.log("\n=== Matches for 'dsp' + 'cfg' or 'init' ===");
for (const needle of ["AmbaDSP_TestCmd", "dsp_test", "enc_cmd", "vproc_cmd", "set_cfg", "dspcfg", "t dsp"]) {
  const p = str.indexOf(needle);
  if (p !== -1) {
    const s = str.slice(Math.max(0, p - 150), p + 250).replace(/[^\x20-\x7e]/g, " ").replace(/ {2,}/g, " ");
    console.log(`  [${needle} @0x${p.toString(16)}]: ${s}`);
  }
}

// Check for "t img" / "t cal" / "t ia2" / "t is2" / "t enc" shell command names
console.log("\n=== Shell command table around 'audioenc' or 'imgproc' ===");
for (const needle of ["audioenc", "imgproc", "videorawenc"]) {
  const p = str.indexOf(needle);
  if (p !== -1) {
    const s = str.slice(Math.max(0, p - 100), p + 200).replace(/[^\x20-\x7e]/g, " ").replace(/ {2,}/g, " ");
    console.log(`  [${needle} @0x${p.toString(16)}]: ${s}`);
  }
}
