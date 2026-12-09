#!/usr/bin/env node
// Upload an .ash script directly to the Yi 4K+ microSD root (/tmp/fuse_d/autoexec.ash)
// over 5 GHz Wi-Fi using the camera's built-in Ambarella put_file (msg_id 1286, port 7878 + 8787).
//
// Usage:
//   node tools/push_ash.mjs scripts/test16_10bit_wifi_dual1.ash

import fs from "fs";
import net from "net";
import crypto from "crypto";

const filePath = process.argv[2];
const host = process.argv[3] || "192.168.42.1";
const remotePath = "/tmp/fuse_d/autoexec.ash";

if (!filePath || !fs.existsSync(filePath)) {
  console.error("Usage: node tools/push_ash.mjs <path-to-script.ash> [camera-ip]");
  process.exit(1);
}

const data = fs.readFileSync(filePath);
const md5 = crypto.createHash("md5").update(data).digest("hex");
console.log(`Uploading ${filePath} (${data.length} bytes, md5=${md5}) -> ${host}:${remotePath}`);

const ctrl = net.createConnection({ host, port: 7878 });
let token = 0;
let buf = "";

ctrl.on("connect", () => {
  ctrl.write(JSON.stringify({ msg_id: 257, token: 0 }));
});

ctrl.on("data", chunk => {
  buf += chunk.toString("utf8");
  // Extract balanced JSON objects
  let depth = 0, start = -1, inStr = false, esc = false;
  for (let i = 0; i < buf.length; i++) {
    const ch = buf[i];
    if (start === -1) {
      if (ch === "{") { start = i; depth = 1; }
      continue;
    }
    if (esc) { esc = false; continue; }
    if (ch === "\\" && inStr) { esc = true; continue; }
    if (ch === '"') { inStr = !inStr; continue; }
    if (!inStr) {
      if (ch === "{") depth++;
      else if (ch === "}") {
        depth--;
        if (depth === 0) {
          const msg = JSON.parse(buf.slice(start, i + 1));
          buf = buf.slice(i + 1);
          i = -1; start = -1;
          handleMsg(msg);
        }
      }
    }
  }
});

function handleMsg(msg) {
  if (msg.msg_id === 257) {
    if (msg.rval !== 0) {
      console.error("Session rejected:", msg);
      process.exit(1);
    }
    token = msg.param;
    console.log("Connected (token=" + token + "). Requesting put_file...");
    ctrl.write(JSON.stringify({
      msg_id: 1286,
      token,
      param: remotePath,
      size: data.length,
      md5sum: md5,
      offset: 0
    }));
  } else if (msg.msg_id === 1286) {
    if (msg.rval !== 0) {
      console.error("put_file rejected:", msg);
      process.exit(1);
    }
    console.log("Streaming file over data port 8787...");
    const dataSock = net.createConnection({ host, port: 8787 }, () => {
      dataSock.end(data);
    });
    dataSock.on("error", err => {
      console.error("Data port error:", err.message);
      process.exit(1);
    });
  } else if (msg.msg_id === 7 && msg.type === "put_file_complete") {
    console.log("SUCCESS! autoexec.ash uploaded to SD card root. Reboot the Yi 4K+ to apply.");
    ctrl.write(JSON.stringify({ msg_id: 258, token }));
    setTimeout(() => { ctrl.end(); process.exit(0); }, 200);
  } else if (msg.msg_id === 7 && msg.type === "put_file_fail") {
    console.error("Upload failed:", msg);
    process.exit(1);
  }
}

ctrl.on("error", err => {
  console.error("Connection error (are you connected to the Yi 4K+ Wi-Fi?):", err.message);
  process.exit(1);
});
