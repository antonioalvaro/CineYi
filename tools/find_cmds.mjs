#!/usr/bin/env node
import fs from "fs";

const rtos = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/06_rtos_pri.bin");
const str = rtos.toString("latin1");

function showContext(needle, before = 250, after = 450, maxHits = 3) {
  let idx = 0, count = 0;
  while ((idx = str.indexOf(needle, idx)) !== -1 && count < maxHits) {
    const chunk = str.slice(Math.max(0, idx - before), Math.min(str.length, idx + after))
      .replace(/[^\x20-\x7e\n]/g, " ")
      .replace(/ {3,}/g, "\n  ");
    console.log(`\n=== "${needle}" @0x${idx.toString(16)} ===\n  ${chunk.trim()}`);
    idx += needle.length;
    count++;
  }
}

// 1. Check 10-bit DSP command usage
showContext("vdointc2y10bit", 400, 300, 1);
// 2. Check H.265 / bitrate / GOP test commands
showContext("t app test record", 50, 450, 1);
showContext("t ia2", 50, 500, 3);
// 3. Check DNG ColorMatrix / calibration
showContext("ColorMatrix", 100, 200, 2);
showContext("dng", 50, 200, 2);
