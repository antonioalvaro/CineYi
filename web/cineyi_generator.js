// ============================================================================
// CineYi Mod Customizer — Shared autoexec.ash Generator Engine (Z18V13L_1.4.14)
// Pure ES module: runs in both browser (Web Customizer) and Node.js.
// 100% RAM-only autoexec.ash patches (zero firmware flashing).
// ============================================================================

export const SCHEMA_VERSION = 2;

export const BITRATE_TIERS = {
  max:    { label: "Max",    mbps: 190 },
  high:   { label: "High",   mbps: 175 },
  medium: { label: "Medium", mbps: 120 },
  low:    { label: "Low",    mbps: 100 },
  lq:     { label: "LQ",     mbps: 75  },
  proxy:  { label: "Proxy",  mbps: 50  },
};

export const GOP_MODES = {
  all_i: { label: "ALL-I",     n: 1  },
  short: { label: "Short GOP", n: 8  },
  long:  { label: "Long GOP",  n: 24 },
};

export const RES_ROWS = [
  { key: "4k",      label: "4k",      ids: [0, 1, 6] },
  { key: "4k_hfr",  label: "4k HFR",  ids: [2, 3] },
  { key: "2.7k",    label: "2.7k",    ids: [10, 11, 14, 22] },
  { key: "2.7k_hfr",label: "2.7k HFR",ids: [9, 12, 20, 23] },
  { key: "fhd",     label: "FHD",     ids: [21, 29, 30, 62] },
  { key: "fhd_hfr", label: "FHD HFR", ids: [24, 26, 61, 75, 76] },
  { key: "hd",      label: "HD",      ids: [4] },
  { key: "hd_hfr",  label: "HD HFR",  ids: [78] },
];

export const HUD_TRIGGERS = [
  { value: "off",          label: "OFF" },
  { value: "double_tap",   label: "Double tap" },
  { value: "video_rotate", label: "Video Rotate" },
  { value: "video_stamp",  label: "Timestamp" },
  { value: "eis",          label: "EIS" },
];

export const DEFAULT_CONFIG = {
  schemaVersion: SCHEMA_VERSION,
  name: "CineYi Default",
  color: {
    flatSlot: "apple_log",
    yiSlot: "hlg_2020",
  },
  audio: {
    adaptiveGain: false, // false = OFF (fixed pre-ADC PGA 0x0e)
    audioEq: false,      // false = OFF (EQ bypass)
    codec: "aac",        // "aac"
    bitrateKbps: 320,    // 320 | 256 | 192 | 128
  },
  details: {
    sharpening: false,   // global OFF/ON
    spatialNr: false,    // global OFF/ON
    iso100_400:  { lumaTnr: "off", chromaTnr: "off" },
    iso800_1600: { lumaTnr: "off", chromaTnr: "medium" },
    iso3200_plus:{ lumaTnr: "low", chromaTnr: "medium" },
  },
  encoder: {
    videoCodec: "hevc",           // "hevc" | "h264"
    bitDepth: 10,                 // 10 | 8
    framerate: "non_fractional",  // "non_fractional" | "fractional"
    bitrates: {
      high: {
        "4k":       { tier: "max",    gop: "all_i" },
        "4k_hfr":   { tier: "max",    gop: "short" },
        "2.7k":     { tier: "max",    gop: "all_i" },
        "2.7k_hfr": { tier: "max",    gop: "short" },
        "fhd":      { tier: "high",   gop: "all_i" },
        "fhd_hfr":  { tier: "high",   gop: "short" },
        "hd":       { tier: "medium", gop: "all_i" },
        "hd_hfr":   { tier: "high",   gop: "short" },
      },
      medium: {
        "4k":       { tier: "max",    gop: "short" },
        "4k_hfr":   { tier: "max",    gop: "long" },
        "2.7k":     { tier: "max",    gop: "short" },
        "2.7k_hfr": { tier: "max",    gop: "long" },
        "fhd":      { tier: "high",   gop: "short" },
        "fhd_hfr":  { tier: "high",   gop: "long" },
        "hd":       { tier: "medium", gop: "short" },
        "hd_hfr":   { tier: "high",   gop: "long" },
      },
      low: {
        "4k":       { tier: "medium", gop: "long" },
        "4k_hfr":   { tier: "medium", gop: "long" },
        "2.7k":     { tier: "low",    gop: "long" },
        "2.7k_hfr": { tier: "low",    gop: "long" },
        "fhd":      { tier: "low",    gop: "long" },
        "fhd_hfr":  { tier: "low",    gop: "long" },
        "hd":       { tier: "low",    gop: "long" },
        "hd_hfr":   { tier: "low",    gop: "long" },
      },
    },
  },
  hud: {
    mfAssistant: "double_tap",
    desqueeze133: "video_rotate",
    wifiPreview: "hd_6m",
  },
};

export const BUILTIN_PRESETS = [
  DEFAULT_CONFIG,
  {
    ...structuredClone(DEFAULT_CONFIG),
    name: "Low-Light Cinema",
    color: { flatSlot: "apple_log", yiSlot: "rec709_filmic" },
    details: {
      sharpening: false,
      spatialNr: false,
      iso100_400:  { lumaTnr: "off", chromaTnr: "low" },
      iso800_1600: { lumaTnr: "low", chromaTnr: "medium" },
      iso3200_plus:{ lumaTnr: "medium", chromaTnr: "high" },
    },
  },
];

// --- Color Profiles (ToneCurve + IMX377->Target 3x3 Matrix + YUV Matrix) ---
const MAT_IMX_TO_REC2020 = [978, 89, -43, 100, 1151, -227, 69, -183, 1138];
const MAT_REC2020_TO_709 = [
  1.6605, -0.5876, -0.0728,
  -0.1246, 1.1329, -0.0083,
  -0.0182, -0.1006, 1.1187,
];
const MAT_REC2020_TO_P3 = [
  1.3436, -0.2822, -0.0614,
  -0.0653, 1.0758, -0.0105,
  0.0028, -0.0196, 1.0168,
];
const MAT_REC2020_TO_SGAMUT3CINE = [
  0.9037,  0.0725,  0.0238,
  -0.0772, 1.0457,  0.0315,
  0.0156,  0.0680,  0.9164,
];

function mulMat3(a, b) {
  const out = new Array(9).fill(0);
  for (let r = 0; r < 3; r++) {
    for (let c = 0; c < 3; c++) {
      out[r * 3 + c] = Math.round(
        a[r * 3 + 0] * b[0 * 3 + c] +
        a[r * 3 + 1] * b[1 * 3 + c] +
        a[r * 3 + 2] * b[2 * 3 + c]
      );
    }
  }
  return out;
}

const MAT_IMX_TO_709         = mulMat3(MAT_REC2020_TO_709, MAT_IMX_TO_REC2020);
const MAT_IMX_TO_P3          = mulMat3(MAT_REC2020_TO_P3, MAT_IMX_TO_REC2020);
const MAT_IMX_TO_SGAMUT3CINE = mulMat3(MAT_REC2020_TO_SGAMUT3CINE, MAT_IMX_TO_REC2020);
const MAT_IMX_TO_MONO        = [275, 709, 40, 275, 709, 40, 275, 709, 40];

function appleLogFwd(R) {
  const R0 = -0.05641088, Rt = 0.01, cAL = 47.28711236;
  const beta = 0.00964052, gamma = 0.08550479, delta = 0.69336945;
  if (R < R0) return 0;
  if (R < Rt) return cAL * (R - R0) * (R - R0);
  return gamma * Math.log2(R + beta) + delta;
}
function hlgFwd(lin) {
  const a = 0.17883277, b = 0.28466892, c = 0.55991073;
  const E = lin * 0.55;
  if (E <= 0) return 0;
  if (E <= 1 / 12) return Math.sqrt(3 * E);
  return a * Math.log(12 * E - b) + c;
}
function cineonFwd(lin) {
  const refWhite = 685 / 1023, refBlack = 95 / 1023;
  const gain = 1.0 / (1.0 - Math.pow(10, (refBlack - refWhite) * 0.002 / 0.6));
  const offset = gain - 1.0;
  const x = Math.max(1e-6, (lin + offset) / gain);
  return Math.max(0, Math.min(1, (Math.log10(x) * 300.0 / 1023.0) + refWhite));
}
function rec709FilmicFwd(lin) {
  const x = lin * 1.15;
  const mapped = (x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14);
  return Math.pow(Math.max(0, Math.min(1, mapped)), 1 / 2.2);
}
function slog3Fwd(lin) {
  if (lin >= 0.01125) return (420 + Math.log10((lin + 0.01) / (0.18 + 0.01)) * 261.5) / 1023;
  return (lin * (171.2102946929 - 95) / 0.01125 + 95) / 1023;
}
function bwTrixFwd(lin) {
  const s = Math.pow(Math.max(0, Math.min(1, lin)), 1 / 2.1);
  return Math.max(0, Math.min(1, s * s * (3 - 2 * s) * 0.92 + 0.04));
}
function linearFlatFwd(lin) {
  return Math.pow(Math.max(0, Math.min(1, lin)), 1 / 2.2);
}

export const COLOR_PROFILES = {
  apple_log:     { name: "Apple Log",               gamut: "Rec.2020", fn: appleLogFwd,     mat: MAT_IMX_TO_REC2020, yuv: "bt2020", chromaRolloff: true  },
  hlg_2020:      { name: "HLG / Rec. 2020",         gamut: "Rec.2020", fn: hlgFwd,          mat: MAT_IMX_TO_REC2020, yuv: "bt2020", chromaRolloff: false },
  cineon_p3:     { name: "Cineon Log / P3-D65",     gamut: "P3-D65",   fn: cineonFwd,       mat: MAT_IMX_TO_P3,      yuv: "bt709",  chromaRolloff: true  },
  cineon_2020:   { name: "Cineon Log / Rec.2020",   gamut: "Rec.2020", fn: cineonFwd,       mat: MAT_IMX_TO_REC2020, yuv: "bt2020", chromaRolloff: true  },
  slog3_sgamut3cine: { name: "S-Log3 / S-Gamut3.Cine", gamut: "S-Gamut3.Cine", fn: slog3Fwd, mat: MAT_IMX_TO_SGAMUT3CINE, yuv: "bt2020", chromaRolloff: true },
  rec709_filmic: { name: "Rec.709 Filmic",          gamut: "Rec.709",  fn: rec709FilmicFwd, mat: MAT_IMX_TO_709,     yuv: "bt709",  chromaRolloff: false },
  p3_filmic:     { name: "P3-D65 Filmic",           gamut: "P3-D65",   fn: rec709FilmicFwd, mat: MAT_IMX_TO_P3,      yuv: "bt709",  chromaRolloff: false },
  bw_trix:       { name: "B&W Tri-X 400",           gamut: "Mono",     fn: bwTrixFwd,       mat: MAT_IMX_TO_MONO,    yuv: "bt709",  chromaRolloff: false },
  bw_log:        { name: "B&W Apple Log",           gamut: "Mono",     fn: appleLogFwd,     mat: MAT_IMX_TO_MONO,    yuv: "bt709",  chromaRolloff: false },
  rec709_neutral:{ name: "Rec.709 Neutral",         gamut: "Rec.709",  fn: linearFlatFwd,   mat: MAT_IMX_TO_709,     yuv: "bt709",  chromaRolloff: false },
};

// --- ARMv7 Encoder Helpers ---
const hex = n => "0x" + (n >>> 0).toString(16).padStart(8, "0");
const bInsn = (pc, dst, cond = 0xe) =>
  (((cond << 28) | 0x0a000000 | (((dst - (pc + 8)) >> 2) & 0x00ffffff)) >>> 0);
const blInsn = (pc, dst, cond = 0xe) =>
  (((cond << 28) | 0x0b000000 | (((dst - (pc + 8)) >> 2) & 0x00ffffff)) >>> 0);
const movw = (rd, imm16) =>
  ((0xe3000000 | ((imm16 & 0xf000) << 4) | (rd << 12) | (imm16 & 0xfff)) >>> 0);
const movt = (rd, imm16) =>
  ((0xe3400000 | ((imm16 & 0xf000) << 4) | (rd << 12) | (imm16 & 0xfff)) >>> 0);
const movImm = (rd, imm8, rot = 0) =>
  ((0xe3a00000 | (rd << 12) | ((rot & 0xf) << 8) | (imm8 & 0xff)) >>> 0);
const ldrImm = (rt, rn, off) =>
  ((0xe5900000 | (rn << 16) | (rt << 12) | (off & 0xfff)) >>> 0);
const strImm = (rt, rn, off) =>
  ((0xe5800000 | (rn << 16) | (rt << 12) | (off & 0xfff)) >>> 0);
const strPost = (rt, rn, off) =>
  ((0xe4800000 | (rn << 16) | (rt << 12) | (off & 0xfff)) >>> 0);
const addImm = (rd, rn, imm8) =>
  ((0xe2800000 | (rn << 16) | (rd << 12) | (imm8 & 0xff)) >>> 0);
const subImm = (rd, rn, imm8) =>
  ((0xe2400000 | (rn << 16) | (rd << 12) | (imm8 & 0xff)) >>> 0);
const cmpImm = (rn, imm8) =>
  ((0xe3500000 | (rn << 16) | (imm8 & 0xff)) >>> 0);
const push = regMask => ((0xe92d0000 | regMask) >>> 0);
const pop  = regMask => ((0xe8bd0000 | regMask) >>> 0);

function floatHex(f) {
  const dv = new DataView(new ArrayBuffer(4));
  dv.setFloat32(0, f, true);
  return hex(dv.getUint32(0, true));
}

function packLut256(fn) {
  const u16 = [];
  for (let i = 0; i < 256; i++) {
    const lin = Math.pow(i / 255.0, 2.2);
    const v = Math.max(0, Math.min(1, fn(lin)));
    u16.push(Math.round(v * 4095));
  }
  const u32 = [];
  for (let i = 0; i < 256; i += 2) {
    u32.push(((u16[i + 1] << 16) | u16[i]) >>> 0);
  }
  return u32;
}

export function generateUvcAsh() {
  return [
    "# CineYi Premade: UVC Webcam Mode (Non-Editable)",
    "sleep 12",
    "t app test chg_usbmode uavc",
    "",
  ].join("\n");
}

// Cave Memory Map (dead debug-print region 0x245940..0x246474)
const TONE_CAVE_ADDR  = 0x245980;
const LOG_LUT_ADDR    = 0x245a00;
const CC_CAVE_ADDR    = 0x245c00;
const CC_DATA_ADDR    = 0x245d80;
const MODE_FLAG_ADDR  = 0x245db4;
const GOP_CAVE_ADDR   = 0x245dc0;
const HLG_LUT_ADDR    = 0x245e00;
const CS_CAVE_ADDR    = 0x246000;
const DZOOM_FLAG_ADDR = 0x24605c;
const DZOOM_CAVE_ADDR = 0x246060;
const DZOOM_RST_ADDR  = 0x2460d0;
const DESQ_FLAG_ADDR  = 0x246174;
const DESQ_CAVE_ADDR  = 0x246178;
const DESQ_TOG_ADDR   = 0x2461b8;
const MCTF_HI_ADDR    = 0x2461e0;
const ISO_PARSE_ADDR  = 0x246290;
const ISO_FIX_ADDR    = 0x246300;
const DGAIN_CAVE_ADDR = 0x246320;
const YUV_CAVE_ADDR   = 0x241960;

// Trigger hook addresses
const TRIGGER_HOOKS = {
  double_tap:   0x00085674,
  video_rotate: 0x000cab54,
  video_stamp:  0x000c9398,
  eis:          0x000c7a04,
};

export function generateCineYiAsh(userConfig = {}) {
  const cfg = {
    ...structuredClone(DEFAULT_CONFIG),
    ...userConfig,
    color:   { ...DEFAULT_CONFIG.color,   ...(userConfig.color   || {}) },
    audio:   { ...DEFAULT_CONFIG.audio,   ...(userConfig.audio   || {}) },
    details: {
      ...structuredClone(DEFAULT_CONFIG.details),
      ...(userConfig.details || {}),
    },
    encoder: {
      ...structuredClone(DEFAULT_CONFIG.encoder),
      ...(userConfig.encoder || {}),
      bitrates: {
        high:   { ...DEFAULT_CONFIG.encoder.bitrates.high,   ...(userConfig.encoder?.bitrates?.high   || {}) },
        medium: { ...DEFAULT_CONFIG.encoder.bitrates.medium, ...(userConfig.encoder?.bitrates?.medium || {}) },
        low:    { ...DEFAULT_CONFIG.encoder.bitrates.low,    ...(userConfig.encoder?.bitrates?.low    || {}) },
      },
    },
    hud: { ...DEFAULT_CONFIG.hud, ...(userConfig.hud || {}) },
  };

  const flatProf = COLOR_PROFILES[cfg.color.flatSlot] || COLOR_PROFILES.apple_log;
  const yiProf   = COLOR_PROFILES[cfg.color.yiSlot]   || COLOR_PROFILES.hlg_2020;
  const isHevc   = cfg.encoder.videoCodec !== "h264";
  const is10Bit  = isHevc && Number(cfg.encoder.bitDepth) === 10;

  const lines = ["sleep 12"];

  // 1. 10-bit HEVC patches
  if (is10Bit) {
    lines.push("writel 0x002104a8 0xea00012a");
    lines.push("writel 0x002102bc 0xe3833001");
  }

  // 2. 1440P 4:3 24p (ResID 22) -> 2.7K 4:3 Open-Gate (2720x2032)
  lines.push("writel 0x00ac2cfc 0x07f00aa0");
  lines.push("writel 0x00acb594 0x07f00aa0");

  // 3. HD Standby Live Viewfinder (1280x960 4:3, 1280x720 16:9)
  if (cfg.hud.wifiPreview === "hd_6m") {
    lines.push("writel 0x00ac31c4 0x03c00500");
    lines.push("writel 0x00acba5c 0x03c00500");
    lines.push("writel 0x00ac3194 0x02d00500");
    lines.push("writel 0x00acba2c 0x02d00500");
  }

  // 4. Non-Fractional Integer FPS (Tick 1001 -> 1000) + 4000x3008 & 2.7K 4:3 -> 24.000fps
  if (cfg.encoder.framerate !== "fractional") {
    lines.push(
      "writel 0x0072b150 0x00001577", "writel 0x0072b160 0x000003e8",
      "writel 0x0072b650 0x000029da", "writel 0x0072b660 0x000003e8",
      "writel 0x0072b6a0 0x00002c64", "writel 0x0072b6b0 0x000003e8",
      "writel 0x0072b6f0 0x00000f06", "writel 0x0072b700 0x000003e8"
    );
    for (const id of [6, 14]) {
      lines.push(`writel ${hex(0x00ac2aec + id * 0x18 + 12)} 0x00005dc0`);
      lines.push(`writel ${hex(0x00acb384 + id * 0x18 + 12)} 0x00005dc0`);
    }
    for (const id of [0, 1, 2, 3, 4, 6, 9, 10, 11, 12, 13, 14, 20, 21, 22, 23, 24, 26, 29, 30, 61, 62, 75, 76, 78]) {
      lines.push(`writel ${hex(0x00ac2aec + id * 0x18 + 8)} 0x000003e8`);
      lines.push(`writel ${hex(0x00acb384 + id * 0x18 + 8)} 0x000003e8`);
    }
  }

  // 5. Custom 24-cell Bitrate Table (High / Medium / Low x 8 resolution groups)
  for (const row of RES_ROWS) {
    const hiCell = cfg.encoder.bitrates.high[row.key];
    const mdCell = cfg.encoder.bitrates.medium[row.key];
    const loCell = cfg.encoder.bitrates.low[row.key];
    const hiMbps = BITRATE_TIERS[hiCell.tier]?.mbps ?? 190;
    const mdMbps = BITRATE_TIERS[mdCell.tier]?.mbps ?? 190;
    const loMbps = BITRATE_TIERS[loCell.tier]?.mbps ?? 75;
    for (const id of row.ids) {
      const base = 0x00ab9c84 + id * 0x30;
      lines.push(`writel ${hex(base + 0x00)} ${floatHex(hiMbps)}`);
      lines.push(`writel ${hex(base + 0x10)} ${floatHex(mdMbps)}`);
      lines.push(`writel ${hex(base + 0x20)} ${floatHex(loMbps)}`);
    }
  }

  // 6. Dynamic Quality-Based GOP Cave (uses primary 2.7k/4k GOP per Quality tier)
  const gopHi = GOP_MODES[cfg.encoder.bitrates.high["2.7k"]?.gop]?.n   ?? 1;
  const gopMd = GOP_MODES[cfg.encoder.bitrates.medium["2.7k"]?.gop]?.n ?? 8;
  const gopLo = GOP_MODES[cfg.encoder.bitrates.low["2.7k"]?.gop]?.n    ?? 24;
  {
    const gopCave = [];
    const emit = w => gopCave.push(w >>> 0);
    const pc = () => GOP_CAVE_ADDR + gopCave.length * 4;
    emit(0xe1a02003); // mov r2, r3
    emit(movw(3, 0xa8d0)); emit(movt(3, 0x00ad));
    emit(0xe5d33000); // ldrb r3, [r3] (Quality: 0=High, 1=Med, 2=Low)
    emit(cmpImm(3, 1));
    emit(movImm(3, gopHi));
    emit((0x03a03000 | (gopMd & 0xff)) >>> 0);
    emit((0x83a03000 | (gopLo & 0xff)) >>> 0);
    emit(0xe5c4300a); // strb r3, [r4, #10] (GopN)
    emit(0xe5c4300b); // strb r3, [r4, #11] (IdrInterval)
    emit(movImm(3, 1));
    emit(0xe5c43009); // strb r3, [r4, #9] (GopM = 1)
    emit(0xe1a03002); // mov r3, r2
    emit(bInsn(pc(), 0x13f2d8, 0xe));
    gopCave.forEach((w, i) => lines.push(`writel ${hex(GOP_CAVE_ADDR + i * 4)} ${hex(w)}`));
    lines.push(`writel 0x0013f2d4 ${hex(bInsn(0x13f2d4, GOP_CAVE_ADDR, 0xe))}`);
  }

  // 7. Per-ISO-Band Luma & Chroma TNR (MCTF Cave @ 0x2461e0)
  {
    const mctfCave = [];
    const emit = w => mctfCave.push(w >>> 0);
    const pc = () => MCTF_HI_ADDR + mctfCave.length * 4;
    const tnrVal = (mode) => (mode === "off" ? 0xff : mode === "low" ? 0xc0 : mode === "medium" ? 0x60 : 0x30);

    emit(0xe5950020); // ldr r0, [r5, #0x20] (ADJ y_temporal_alpha0: >160=100-400, 97..160=800-1600, <=96=3200+)
    emit(movImm(1, tnrVal(cfg.details.iso100_400.lumaTnr)));
    emit(movImm(2, tnrVal(cfg.details.iso100_400.chromaTnr)));
    emit(cmpImm(0, 160));
    emit((0x93a01000 | tnrVal(cfg.details.iso800_1600.lumaTnr)) >>> 0);
    emit((0x93a02000 | tnrVal(cfg.details.iso800_1600.chromaTnr)) >>> 0);
    emit(cmpImm(0, 96));
    emit((0x93a01000 | tnrVal(cfg.details.iso3200_plus.lumaTnr)) >>> 0);
    emit((0x93a02000 | tnrVal(cfg.details.iso3200_plus.chromaTnr)) >>> 0);
    // Apply Luma TNR alpha0..3
    for (const off of [0x20, 0x24, 0x28, 0x2c]) emit(strImm(1, 5, off));
    // Apply Chroma Cb/Cr TNR alpha0..3
    for (const off of [0x40, 0x44, 0x48, 0x4c, 0x60, 0x64, 0x68, 0x6c]) emit(strImm(2, 5, off));
    emit(0xe1a01005); // mov r1, r5
    emit(0xe1a00004); // mov r0, r4
    emit(bInsn(pc(), 0x245754, 0xe));

    mctfCave.forEach((w, i) => lines.push(`writel ${hex(MCTF_HI_ADDR + i * 4)} ${hex(w)}`));
    lines.push(`writel 0x0024574c ${hex(bInsn(0x24574c, MCTF_HI_ADDR, 0xe))}`);
  }

  // 8. Global Spatial NR & Digital Sharpening disables
  const spatialTargets = [[0x241d8c, 4], [0x242914, 5], [0x241c24, 4], [0x2422e4, 5], [0x244104, 4]];
  const sharpTargets   = [[0x24360c, 4], [0x244488, 4], [0x242d7c, 4], [0x242fbc, 5], [0x244f80, 4]];
  const disableTargets = [
    ...(!cfg.details.spatialNr  ? spatialTargets : []),
    ...(!cfg.details.sharpening ? sharpTargets   : []),
  ];
  for (const [addr, reg] of disableTargets) {
    const strb = (0xe5c03000 | (reg << 16)) >>> 0;
    lines.push(
      `writel ${hex(addr + 0x10)} 0xe1a00000`,
      `writel ${hex(addr + 0x0c)} 0xe1a00000`,
      `writel ${hex(addr + 0x08)} 0xe1a00000`,
      `writel ${hex(addr + 0x00)} 0xe3a03000`,
      `writel ${hex(addr + 0x04)} ${hex(strb)}`
    );
  }

  // 9. Dual ToneCurve LUTs + Cave
  const flatLut = packLut256(flatProf.fn);
  const yiLut   = packLut256(yiProf.fn);
  const toneCave = [];
  {
    const emit = w => toneCave.push(w >>> 0);
    const pc = () => TONE_CAVE_ADDR + toneCave.length * 4;
    emit(push(0x000f));
    emit(movw(3, MODE_FLAG_ADDR & 0xffff)); emit(movt(3, MODE_FLAG_ADDR >>> 16));
    emit(ldrImm(3, 3, 0)); emit(cmpImm(3, 0));
    emit(movw(0, LOG_LUT_ADDR & 0xffff)); emit(movt(0, LOG_LUT_ADDR >>> 16));
    const beqIdx = toneCave.length; emit(0);
    emit(movw(0, HLG_LUT_ADDR & 0xffff)); emit(movt(0, HLG_LUT_ADDR >>> 16));
    toneCave[beqIdx] = bInsn(TONE_CAVE_ADDR + beqIdx * 4, pc(), 0x0);
    emit(movImm(1, 0));
    const loopPc = pc();
    emit(0xe7902001); emit(0xe7842001); emit(0xe0843001);
    emit(strImm(2, 3, 0x200)); emit(strImm(2, 3, 0x400));
    emit(addImm(1, 1, 4)); emit(0xe3510c02);
    emit(bInsn(pc(), loopPc, 0x1));
    emit(pop(0x000f)); emit(bInsn(pc(), 0x241600, 0xe));
  }
  flatLut.forEach((w, i) => lines.push(`writel ${hex(LOG_LUT_ADDR + i * 4)} ${hex(w)}`));
  yiLut.forEach((w, i)   => lines.push(`writel ${hex(HLG_LUT_ADDR + i * 4)} ${hex(w)}`));
  toneCave.forEach((w, i) => lines.push(`writel ${hex(TONE_CAVE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x002415ec ${hex(bInsn(0x2415ec, TONE_CAVE_ADDR, 0xe))}`);

  // 10. RGB->YUV Matrix Cave (BT.2020 or BT.709 Full-Range)
  const yuvCoeffs = flatProf.yuv === "bt2020"
    ? [269, 694, 61, -143, -369, 512, 512, -471, -41]
    : [218, 732, 74, -117, -395, 512, 512, -465, -47];
  const yuvCave = [];
  {
    const emit = w => yuvCave.push(w >>> 0);
    const storeSigned = (off, val) => {
      emit(movw(3, val & 0xffff));
      if (val < 0) emit(movt(3, 0xffff));
      emit(strImm(3, 4, off));
    };
    yuvCoeffs.forEach((v, i) => storeSigned(i * 4, v));
    emit(bInsn(YUV_CAVE_ADDR + yuvCave.length * 4, 0x24193c, 0xe));
  }
  yuvCave.forEach((w, i) => lines.push(`writel ${hex(YUV_CAVE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x00241928 ${hex(bInsn(0x241928, YUV_CAVE_ADDR, 0xe))}`);

  // 11. 3D CC Matrix Cave + Flat/Yi Slot Detector
  const ccData = [...flatProf.mat, 4652, 1046529, 0x22188621, 0x1b36cdb3, 0].map(v => v >>> 0);
  const ccCave = [];
  {
    const emit = w => ccCave.push(w >>> 0);
    const pc = () => CC_CAVE_ADDR + ccCave.length * 4;
    emit(ldrImm(3, 5, 4)); emit(cmpImm(3, 0)); const e1 = ccCave.length; emit(0);
    emit(ldrImm(3, 5, 12)); emit(cmpImm(3, 0)); const e2 = ccCave.length; emit(0);
    emit(push(0x47ff));
    emit(movw(8, CC_DATA_ADDR & 0xffff)); emit(movt(8, CC_DATA_ADDR >>> 16));
    emit(movw(9, 0x22a0)); emit(0xe793a009);
    emit(ldrImm(9, 8, 44)); emit(0xe15a0009); const doneIdx = ccCave.length; emit(0);
    emit(ldrImm(9, 8, 48)); emit(0xe15a0009);
    emit(0x03a09000); emit(0x13a09001); emit(strImm(9, 8, 52));
    emit(addImm(0, 3, 128)); emit(movImm(1, 0));
    const loopR = pc(); emit(0xe0040191); emit(movImm(2, 0));
    const loopG = pc(); emit(0xe0050292); emit(movImm(3, 0));
    const loopB = pc(); emit(0xe0060393);
    emit(movImm(9, 0)); const bl0 = ccCave.length; emit(0); emit(0xe1a07009);
    emit(movImm(9, 12)); const bl1 = ccCave.length; emit(0); emit(0xe1877509);
    emit(movImm(9, 24)); const bl2 = ccCave.length; emit(0); emit(0xe1877a09);
    emit(strPost(7, 0, 4));
    emit(addImm(3, 3, 1)); emit(cmpImm(3, 16)); emit(bInsn(pc(), loopB, 0x1));
    emit(addImm(2, 2, 1)); emit(cmpImm(2, 16)); emit(bInsn(pc(), loopG, 0x1));
    emit(addImm(1, 1, 1)); emit(cmpImm(1, 16)); emit(bInsn(pc(), loopR, 0x1));
    const donePopPc = pc(); emit(pop(0x47ff));
    const exitNoPopPc = pc(); emit(bInsn(pc(), 0x241804, 0xe));
    const chanEvalPc = pc();
    emit(0xe088a009); emit(ldrImm(12, 10, 0)); emit(0xe009049c);
    emit(ldrImm(12, 10, 4)); emit(0xe029959c); emit(ldrImm(12, 10, 8)); emit(0xe029969c);
    emit(cmpImm(9, 0)); emit(0xb3a09000);
    emit(ldrImm(12, 8, 36)); emit(0xe0090c99); emit(0xe1a09529);
    emit(ldrImm(12, 8, 40)); emit(0xe159000c); emit(0x81a0900c);
    emit(push(0x0010)); emit(movImm(10, 0)); emit(0xe3a0cc02);
    const sqrtLoop = pc();
    emit(0xe18a400c); emit(0xe0040494); emit(0xe1540009); emit(0x918aa00c);
    emit(0xe1b0c0a0 | 12); emit(bInsn(pc(), sqrtLoop, 0x1));
    emit(0xe1a0900a); emit(pop(0x0010)); emit(0xe12fff1e);
    ccCave[e1] = bInsn(CC_CAVE_ADDR + e1 * 4, exitNoPopPc, 0x0);
    ccCave[e2] = bInsn(CC_CAVE_ADDR + e2 * 4, exitNoPopPc, 0x0);
    ccCave[doneIdx] = bInsn(CC_CAVE_ADDR + doneIdx * 4, donePopPc, 0x0);
    const blTo = idx => blInsn(CC_CAVE_ADDR + idx * 4, chanEvalPc);
    ccCave[bl0] = blTo(bl0); ccCave[bl1] = blTo(bl1); ccCave[bl2] = blTo(bl2);
  }
  ccData.forEach((w, i) => lines.push(`writel ${hex(CC_DATA_ADDR + i * 4)} ${hex(w)}`));
  ccCave.forEach((w, i) => lines.push(`writel ${hex(CC_CAVE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x002417f0 ${hex(bInsn(0x2417f0, CC_CAVE_ADDR, 0xe))}`);

  // 12. Highlight Chroma Roll-Off (for Log Flat slot)
  if (flatProf.chromaRolloff) {
    const csCave = [];
    const emit = w => csCave.push(w >>> 0);
    const pc = () => CS_CAVE_ADDR + csCave.length * 4;
    emit(movw(3, MODE_FLAG_ADDR & 0xffff)); emit(movt(3, MODE_FLAG_ADDR >>> 16));
    emit(ldrImm(3, 3, 0)); emit(cmpImm(3, 0)); emit(bInsn(pc(), 0x241af4, 0x1));
    emit(0xe92d000f); emit(0xe3a01001); emit(0xe5841000);
    emit(0xe5942130); emit(0xe1a00222); emit(0xe2843f4d); emit(0xe3a0100e);
    const l1 = pc(); emit(0xe0422000); emit(0xe4832004); emit(0xe2511001); emit(bInsn(pc(), l1, 0x1));
    emit(0xe3a01026);
    const l2 = pc(); emit(0xe4830004); emit(0xe2511001); emit(bInsn(pc(), l2, 0x1));
    emit(0xe8bd000f); emit(bInsn(pc(), 0x241af4, 0xe));
    csCave.forEach((w, i) => lines.push(`writel ${hex(CS_CAVE_ADDR + i * 4)} ${hex(w)}`));
    lines.push(`writel 0x00241ae0 ${hex(bInsn(0x241ae0, CS_CAVE_ADDR, 0xe))}`);
  }

  // 13. True Fixed ISO (100..6400 + Extended 12800) & Clean Dgain=1.0x Lock
  const isoParseCave = [];
  {
    const emit = w => isoParseCave.push(w >>> 0);
    const pc = () => ISO_PARSE_ADDR + isoParseCave.length * 4;
    emit(movImm(2, 0)); emit(0xe1a01006);
    const lp = pc(); emit(0xe4d10001); emit(cmpImm(0, 0)); const beq = isoParseCave.length; emit(0);
    emit(subImm(0, 0, 0x30)); emit(cmpImm(0, 9)); const f1 = isoParseCave.length; emit(0);
    emit(movImm(3, 10)); emit(0xe0020392); emit(0xe0822000); emit(bInsn(pc(), lp, 0xe));
    isoParseCave[beq] = bInsn(ISO_PARSE_ADDR + beq * 4, pc(), 0x0);
    emit(cmpImm(2, 100)); const f2 = isoParseCave.length; emit(0);
    emit(movw(3, 12800)); emit(0xe1520003); const f3 = isoParseCave.length; emit(0);
    emit(ldrImm(3, 4, 0)); emit(0xe2833e13); emit(0xe1c320b0); emit(bInsn(pc(), 0xc4c8c, 0xe));
    const failPc = pc();
    isoParseCave[f1] = bInsn(ISO_PARSE_ADDR + f1 * 4, failPc, 0x8);
    isoParseCave[f2] = bInsn(ISO_PARSE_ADDR + f2 * 4, failPc, 0x3);
    isoParseCave[f3] = bInsn(ISO_PARSE_ADDR + f3 * 4, failPc, 0x8);
    emit(0xe3e00000); emit(0xe89da8f0);
  }
  isoParseCave.forEach((w, i) => lines.push(`writel ${hex(ISO_PARSE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x000c4cb4 ${hex(bInsn(0xc4cb4, ISO_PARSE_ADDR, 0xe))}`);

  const isoFixCave = [];
  {
    const emit = w => isoFixCave.push(w >>> 0);
    const pc = () => ISO_FIX_ADDR + isoFixCave.length * 4;
    emit(movw(3, 0x4378)); emit(movt(3, 0x01b9)); emit(movImm(2, 1)); emit(0xe5c32205);
    emit(movImm(0, 1)); emit(blInsn(pc(), 0x3ee94));
    emit(bInsn(pc(), 0x49668, 0xe));
  }
  isoFixCave.forEach((w, i) => lines.push(`writel ${hex(ISO_FIX_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x000496c4 ${hex(bInsn(0x496c4, ISO_FIX_ADDR, 0xe))}`);
  lines.push(`writel 0x000496dc ${hex(bInsn(0x496dc, ISO_FIX_ADDR, 0xe))}`);
  lines.push("writel 0x000495e8 0x2a000044");

  const dgainCave = [];
  {
    const emit = w => dgainCave.push(w >>> 0);
    const pc = () => DGAIN_CAVE_ADDR + dgainCave.length * 4;
    emit(movw(0, 6400)); emit(0xe15c0000);
    emit(0x93a00a01); emit(0x83a00a02); emit(0xe50b0038);
    const bls = dgainCave.length; emit(0);
    emit(movw(0, 6400)); emit(0xee070a90); emit(0xeef87a67);
    dgainCave[bls] = bInsn(DGAIN_CAVE_ADDR + bls * 4, pc(), 0x9);
    emit(0xeec77a87); emit(0xed4b7a0a); emit(movw(0, 0x0a50));
    emit(bInsn(pc(), 0x3ef70, 0xe));
  }
  dgainCave.forEach((w, i) => lines.push(`writel ${hex(DGAIN_CAVE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x0003ef68 ${hex(bInsn(0x3ef68, DGAIN_CAVE_ADDR, 0xe))}`);

  // 14. HUD Mapping: MF Assistant (1:1 Focus Punch-In)
  if (cfg.hud.mfAssistant && cfg.hud.mfAssistant !== "off") {
    const dzoomCave = [];
    {
      const emit = w => dzoomCave.push(w >>> 0);
      const pc = () => DZOOM_CAVE_ADDR + dzoomCave.length * 4;
      emit(0xe92d401f); emit(0xe24dd020);
      emit(movw(4, DZOOM_FLAG_ADDR & 0xffff)); emit(movt(4, DZOOM_FLAG_ADDR >>> 16));
      emit(ldrImm(2, 4, 0)); emit(0xe2222001); emit(strImm(2, 4, 0));
      emit(0xe3520000); emit(0x03a03801); emit(0x13a03804); emit(0xe3a02000);
      emit(0xe58d2000); emit(0xe58d2004); emit(0xe58d2008); emit(0xe58d200c);
      emit(0xe58d3010); emit(0xe58d3014); emit(0xe58d2018); emit(0xe58d201c);
      emit(0xe1a0000d); emit(0xe28d1010);
      emit(blInsn(pc(), 0x251ae8));
      emit(0xe3a00000);
      emit(blInsn(pc(), 0x140ec0));
      emit(0xe28dd020); emit(0xe8bd801f);
    }
    const dzoomResetCave = [];
    {
      const emit = w => dzoomResetCave.push(w >>> 0);
      const pc = () => DZOOM_RST_ADDR + dzoomResetCave.length * 4;
      emit(0xe92d4010); emit(blInsn(pc(), 0x140760));
      emit(movw(4, DZOOM_FLAG_ADDR & 0xffff)); emit(movt(4, DZOOM_FLAG_ADDR >>> 16));
      emit(ldrImm(4, 4, 0)); emit(0xe3540000);
      emit(blInsn(pc(), DZOOM_CAVE_ADDR, 0x1));
      emit(0xe8bd8010);
    }
    lines.push(`writel ${hex(DZOOM_FLAG_ADDR)} 0x00000000`);
    dzoomCave.forEach((w, i) => lines.push(`writel ${hex(DZOOM_CAVE_ADDR + i * 4)} ${hex(w)}`));
    const trigAddr = TRIGGER_HOOKS[cfg.hud.mfAssistant] || TRIGGER_HOOKS.double_tap;
    lines.push(`writel ${hex(trigAddr)} ${hex(blInsn(trigAddr, DZOOM_CAVE_ADDR))}`);
    lines.push(`writel 0x000ce264 ${hex(blInsn(0xce264, DZOOM_CAVE_ADDR))}`);
    dzoomResetCave.forEach((w, i) => lines.push(`writel ${hex(DZOOM_RST_ADDR + i * 4)} ${hex(w)}`));
    lines.push(`writel 0x000488dc ${hex(blInsn(0x488dc, DZOOM_RST_ADDR))}`);
  }

  // 15. HUD Mapping: Internal LCD 1.33x Desqueeze
  if (cfg.hud.desqueeze133 && cfg.hud.desqueeze133 !== "off") {
    const desqCave = [];
    {
      const emit = w => desqCave.push(w >>> 0);
      const pc = () => DESQ_CAVE_ADDR + desqCave.length * 4;
      emit(0xe1a04000);
      emit(movw(3, DESQ_FLAG_ADDR & 0xffff)); emit(movt(3, DESQ_FLAG_ADDR >>> 16));
      emit(ldrImm(3, 3, 0)); emit(cmpImm(3, 0)); emit(bInsn(pc(), 0x1073dc, 0x0));
      emit(ldrImm(3, 0, 0x10)); emit(cmpImm(3, 2)); emit(bInsn(pc(), 0x1073dc, 0x1));
      emit(movw(3, 0x1009)); emit(strImm(3, 0, 0)); emit(bInsn(pc(), 0x1073dc, 0xe));
    }
    const desqTogCave = [];
    {
      const emit = w => desqTogCave.push(w >>> 0);
      emit(0xe92d400c);
      emit(movw(3, DESQ_FLAG_ADDR & 0xffff)); emit(movt(3, DESQ_FLAG_ADDR >>> 16));
      emit(ldrImm(2, 3, 0)); emit(0xe2222001); emit(strImm(2, 3, 0)); emit(0xe8bd800c);
    }
    lines.push(`writel ${hex(DESQ_FLAG_ADDR)} 0x00000000`);
    desqCave.forEach((w, i) => lines.push(`writel ${hex(DESQ_CAVE_ADDR + i * 4)} ${hex(w)}`));
    lines.push(`writel 0x001073d8 ${hex(bInsn(0x1073d8, DESQ_CAVE_ADDR, 0xe))}`);
    desqTogCave.forEach((w, i) => lines.push(`writel ${hex(DESQ_TOG_ADDR + i * 4)} ${hex(w)}`));
    const trigAddr = TRIGGER_HOOKS[cfg.hud.desqueeze133] || TRIGGER_HOOKS.video_rotate;
    lines.push(`writel ${hex(trigAddr)} ${hex(blInsn(trigAddr, DESQ_TOG_ADDR))}`);
  }

  // 16. Ensure USB mode is MSC
  lines.push("t app test chg_usbmode msc");

  // 17. Secondary Recording H.264 Wi-Fi Preview
  if (cfg.hud.wifiPreview === "hd_6m") {
    lines.push(
      "writel 0x00aa8874 0x00000001", "writel 0x00aa8890 0x00000001",
      "writel 0x000488d4 0xe30607e0", "writel 0x000488d8 0xe3400035",
      "writel 0x0004c590 0xe30607e0", "writel 0x0004c594 0xe3400035",
      "writel 0x00aa8850 0x003567e0",
      "writel 0x00143880 0xe3a02d0f", "writel 0x00143884 0xe3a03e2d",
      "writel 0x00143888 0xeafffe0a"
    );
  }

  // 18. Audio (Bitrate, EQ Bypass, ALC5633 Fixed PGA)
  const audioBps = hex((Number(cfg.audio.bitrateKbps) || 320) * 1000);
  lines.push(`writel 0x00a972b0 ${audioBps}`, `writel 0x00a972cc ${audioBps}`);
  if (!cfg.audio.audioEq) {
    lines.push("writel 0x001b8c08 0xe3a00000", "writel 0x001b8c0c 0xe12fff1e");
  }
  if (!cfg.audio.adaptiveGain) {
    lines.push(
      "writel 0x00498868 0xe3a02a0a", "writel 0x00498a58 0xe3a02a0a",
      "writel 0x00498aa8 0xe3a02a0a", "writel 0x00498840 0xe3a0200e",
      "writel 0x00498a30 0xe3a0200e", "writel 0x00498a88 0xe3a0200e"
    );
  }

  // 19. DSP 10-bit + Dual Stream + Codec commands
  if (is10Bit) {
    lines.push(
      "t dsp cfg vdointc2y10bit 1",
      "t dsp cfg vdoextc2y10bit 1",
      "t dsp cfg vdomctf10bit 1",
      "t dsp cfg vdostrm10bit 1"
    );
  }
  lines.push(
    "t app test record dual 1",
    "t app test record duals 1",
    `t app test record enctype 0 ${isHevc ? 1 : 0}`
  );

  lines.push("");
  return lines.join("\n");
}
