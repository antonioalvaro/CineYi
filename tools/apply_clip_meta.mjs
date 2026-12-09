#!/usr/bin/env node
// CineYi Desktop Metadata Helper
// Reads cineyi_clips.jsonl (from Android/data/com.cineyi.monitor/files/cineyi_clips.jsonl)
// and renames + timestamps matching YI######.MP4 clips from your SD card folder!
//
// Usage:
//   node tools/apply_clip_meta.mjs <path-to-cineyi_clips.jsonl> <path-to-media-folder> [--ffmpeg]
//
// Options:
//   --dry-run   Preview renames without modifying files
//   --ffmpeg    Also remux (copy, zero quality loss) to embed creation_time & exposure comment in MP4 metadata

import fs from "fs";
import path from "path";
import { execFileSync } from "child_process";

const args = process.argv.slice(2);
const dryRun = args.includes("--dry-run");
const useFfmpeg = args.includes("--ffmpeg");
const positional = args.filter(a => !a.startsWith("--"));

const logPath = positional[0];
const mediaDir = positional[1];

if (!logPath || !mediaDir || !fs.existsSync(logPath) || !fs.existsSync(mediaDir)) {
  console.error("Usage: node tools/apply_clip_meta.mjs <cineyi_clips.jsonl> <media-folder> [--dry-run] [--ffmpeg]");
  process.exit(1);
}

const records = fs.readFileSync(logPath, "utf8")
  .split(/\r?\n/)
  .filter(l => l.trim())
  .map(l => JSON.parse(l));

const byName = new Map();
for (const r of records) {
  byName.set(r.clip_name.toUpperCase(), r);
}

const files = fs.readdirSync(mediaDir).filter(f => f.toUpperCase().endsWith(".MP4"));
let matched = 0;

for (const file of files) {
  const rec = byName.get(file.toUpperCase());
  if (!rec) continue;
  matched++;

  const src = path.join(mediaDir, file);
  const dst = path.join(mediaDir, rec.suggested_name);
  const ts = new Date(rec.timestamp_ms);
  const comment = `CineYi | ${rec.resolution} | Shutter ${rec.shutter_angle} (${rec.shutter_yi}) | ISO ${rec.iso} | WB ${rec.wb} | EV ${rec.ev}`;

  console.log(`${file} -> ${rec.suggested_name}  [${rec.iso_time}]  (${comment})`);
  if (dryRun) continue;

  if (useFfmpeg) {
    const tmp = path.join(mediaDir, ".tmp_" + rec.suggested_name);
    execFileSync("ffmpeg", [
      "-y", "-v", "error", "-i", src, "-c", "copy",
      "-metadata", `creation_time=${rec.iso_time}`,
      "-metadata", `comment=${comment}`,
      tmp
    ], { stdio: "inherit" });
    fs.renameSync(tmp, dst);
    fs.utimesSync(dst, ts, ts);
  } else {
    if (src !== dst) fs.renameSync(src, dst);
    fs.utimesSync(dst, ts, ts);
  }
}

console.log(`Done! Matched ${matched} of ${files.length} MP4 files${dryRun ? " (dry-run)" : ""}.`);
