#!/usr/bin/env node
// CineYi Desktop Metadata Helper
// Reads cineyi_clips.jsonl (from Android/data/com.cineyi.monitor/files/cineyi_clips.jsonl)
// and renames + timestamps matching YI######.MP4 clips from your SD card folder!
//
// Usage:
//   node tools/apply_clip_meta.mjs <path-to-cineyi_clips.jsonl> <path-to-media-folder> [--ffmpeg]
//
// Options:
//   --dry-run       Preview renames without modifying files
//   --ffmpeg        Losslessly remux (-c copy) to embed creation_time, exposure comment,
//                   Apple-compatible hvc1 tag, and BT.2020 HLG / Rec.2020 VUI + MP4 colr tags!
//   --tag-hlg FILE  Standalone mode: losslessly tag any single Yi 4K+ HEVC MP4 as BT.2100 HLG
//                   so iOS Photos, LumaFusion, CapCut, YouTube & Android recognize it as HDR HLG!

import fs from "fs";
import path from "path";
import { execFileSync } from "child_process";

const args = process.argv.slice(2);
const dryRun = args.includes("--dry-run");
const useFfmpeg = args.includes("--ffmpeg");
const tagHlgIdx = args.indexOf("--tag-hlg");

if (tagHlgIdx !== -1) {
  const target = args[tagHlgIdx + 1];
  if (!target || !fs.existsSync(target)) {
    console.error("Usage: node tools/apply_clip_meta.mjs --tag-hlg <clip.mp4>");
    process.exit(1);
  }
  const out = target.replace(/(\.[^.]+)$/i, "_HLG$1");
  execFileSync("ffmpeg", [
    "-y", "-v", "error", "-i", target,
    "-c", "copy",
    "-tag:v", "hvc1",
    "-bsf:v", "hevc_metadata=colour_primaries=9:transfer_characteristics=18:matrix_coefficients=9:video_full_range_flag=1",
    "-color_primaries", "bt2020",
    "-color_trc", "arib-std-b67",
    "-colorspace", "bt2020nc",
    "-color_range", "pc",
    "-movflags", "+faststart",
    out
  ], { stdio: "inherit" });
  console.log(`Tagged HLG HDR (BT.2020 / ARIB STD-B67 / Full Range / hvc1): ${out}`);
  process.exit(0);
}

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
  const isHlg = (rec.color_profile || "").toUpperCase() === "HLG";
  const profileTag = isHlg ? "HLG Rec.2020" : "Apple Log Rec.2020";
  const comment = `CineYi | ${rec.resolution} | ${profileTag} | Shutter ${rec.shutter_angle} (${rec.shutter_yi}) | ISO ${rec.iso} | WB ${rec.wb} | EV ${rec.ev}`;

  console.log(`${file} -> ${rec.suggested_name}  [${rec.iso_time}]  (${comment})`);
  if (dryRun) continue;

  if (useFfmpeg) {
    const tmp = path.join(mediaDir, ".tmp_" + rec.suggested_name);
    const ffArgs = [
      "-y", "-v", "error", "-i", src, "-c", "copy",
      "-tag:v", "hvc1",
      "-metadata", `creation_time=${rec.iso_time}`,
      "-metadata", `comment=${comment}`,
      "-color_primaries", "bt2020",
      "-colorspace", "bt2020nc",
      "-color_range", "pc",
      "-movflags", "+faststart"
    ];
    if (isHlg) {
      ffArgs.push(
        "-bsf:v", "hevc_metadata=colour_primaries=9:transfer_characteristics=18:matrix_coefficients=9:video_full_range_flag=1",
        "-color_trc", "arib-std-b67"
      );
    } else {
      ffArgs.push(
        "-bsf:v", "hevc_metadata=colour_primaries=9:matrix_coefficients=9:video_full_range_flag=1"
      );
    }
    ffArgs.push(tmp);
    execFileSync("ffmpeg", ffArgs, { stdio: "inherit" });
    fs.renameSync(tmp, dst);
    fs.utimesSync(dst, ts, ts);
  } else {
    if (src !== dst) fs.renameSync(src, dst);
    fs.utimesSync(dst, ts, ts);
  }
}

console.log(`Done! Matched ${matched} of ${files.length} MP4 files${dryRun ? " (dry-run)" : ""}.`);
