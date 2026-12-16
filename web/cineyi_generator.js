// ============================================================================
// CineYi Mod Customizer — Shared autoexec.ash Generator Engine (Z18V13L_1.4.14)
// Pure ES module: runs in both browser (Web Customizer) and Node.js.
// 100% RAM-only autoexec.ash patches (zero firmware flashing).
// ============================================================================

export const SCHEMA_VERSION = 1;

export const DEFAULT_CONFIG = {
  schemaVersion: SCHEMA_VERSION,
  name: "CineYi Default (Apple Log + HLG)",
  color: {
    flatSlot: "apple_log",
    yiSlot: "hlg_2020",
  },
  nr: {
    lumaTnr: 0,           // 0 = Off, 1 = Light, 2 = Med, 3 = Stock
    chromaTnr: 2,         // 0 = Off (Zero-NR), 1 = Stock, 2 = ISO 1600+ Strong, 3 = Always Strong
    spatialNr: 0,         // 0 = Off, 1 = Stock
    sharpening: 0,        // 0 = Off, 1 = Stock
  },
  encoding: {
    gopHigh: 1,           // S.Fine (ALL-I = 1)
    gopMed: 8,            // Fine   (Short-GOP = 8)
    gopLow: 24,           // Normal (Lite = 24)
    bitratePreset: "cineyi_max", // "cineyi_max" | "balanced" | "stock"
    bitrateOverrides: {}, // optional { "4k": { hm: 190, lo: 90 }, ... }
    trueIntegerFps: true, // 24.000 / 30.000 / 60.000 fps + 4000x3008 & 2.7K 4:3 @ 24p
  },
  hardware: {
    doubleTap1to1: true,  // Double-tap LCD -> 4x 1:1 focus + auto-reset on REC
    lcdDesqueeze: true,   // Internal LCD 1.33x Desqueeze (Video Rotate toggle)
    vfMode: "hd_6m",      // "hd_6m" (1280x960@6M standby + 960x720@3.5M rec) | "stock"
  },
  audio: {
    codec: "aac",         // "aac" (AAC-LC 48kHz Stereo)
    bitrateKbps: 320,     // 320 | 256 | 192 | 128
    eqBypass: true,       // Flat frequency response
    fixedPga: true,       // ALC5633 disable hardware AGC + fixed analog PGA
  },
};

export const BUILTIN_PRESETS = [
  DEFAULT_CONFIG,
  {
    ...structuredClone(DEFAULT_CONFIG),
    name: "Super 8 Film (Cineon + P3-D65, Zero NR)",
    color: { flatSlot: "cineon_p3", yiSlot: "bw_trix" },
    nr: { lumaTnr: 0, chromaTnr: 0, spatialNr: 0, sharpening: 0 },
  },
  {
    ...structuredClone(DEFAULT_CONFIG),
    name: "Low-Light Cinema (Apple Log + Always Strong Chroma TNR)",
    color: { flatSlot: "apple_log", yiSlot: "rec709_filmic" },
    nr: { lumaTnr: 0, chromaTnr: 3, spatialNr: 0, sharpening: 0 },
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

const MAT_IMX_TO_709 = mulMat3(MAT_REC2020_TO_709, MAT_IMX_TO_REC2020);
const MAT_IMX_TO_P3  = mulMat3(MAT_REC2020_TO_P3, MAT_IMX_TO_REC2020);
const MAT_IMX_TO_MONO = [275, 709, 40, 275, 709, 40, 275, 709, 40]; // BT.709 luma monochrome

// Tone curve transfer functions: linear 0..1 -> normalized 0..1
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
  // Kodak Cineon Film Log (black=95/1023, white=685/1023, gamma=0.6)
  const refWhite = 685 / 1023, refBlack = 95 / 1023;
  const gain = 1.0 / (1.0 - Math.pow(10, (refBlack - refWhite) * 0.002 / 0.6));
  const offset = gain - 1.0;
  const x = Math.max(1e-6, (lin + offset) / gain);
  return Math.max(0, Math.min(1, (Math.log10(x) * 300.0 / 1023.0) + refWhite));
}
function rec709FilmicFwd(lin) {
  // Smooth filmic toe + shoulder Rec.709
  const x = lin * 1.15;
  const mapped = (x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14);
  return Math.pow(Math.max(0, Math.min(1, mapped)), 1 / 2.2);
}
function slog3Fwd(lin) {
  if (lin >= 0.01125) return (420 + Math.log10((lin + 0.01) / (0.18 + 0.01)) * 261.5) / 1023;
  return (lin * (171.2102946929 - 95) / 0.01125 + 95) / 1023;
}
function vlogFwd(lin) {
  const cut = 0.01, b = 0.00873, c = 0.241514, d = 0.598206;
  if (lin < cut) return 5.6 * lin + 0.125;
  return c * Math.log10(lin + b) + d;
}
function dlogFwd(lin) {
  if (lin <= 0.0078) return 6.025 * lin + 0.0929;
  return (Math.log10(lin * 0.9892 + 0.0108)) * 0.256663 + 0.584555;
}
function clog3Fwd(lin) {
  if (lin < 0.014) return 0.36726845 * Math.log10(lin * 14.98325 + 1) + 0.12783901;
  return 0.36726845 * Math.log10(lin * 14.98325 + 1) + 0.12783901;
}
function arriLogC3Fwd(lin) {
  const cut = 0.010591, a = 5.555556, b = 0.052272, c = 0.247190, d = 0.385537, e = 5.367655, f = 0.092809;
  if (lin > cut) return c * Math.log10(a * lin + b) + d;
  return e * lin + f;
}
function bwTrixFwd(lin) {
  // Punchy Kodak Tri-X S-curve
  const y = Math.pow(Math.max(0, Math.min(1, lin)), 1 / 2.2);
  return y * y * (3 - 2 * y) * 0.75 + y * 0.25;
}

export const COLOR_PROFILES = {
  apple_log:     { name: "Apple Log (Rec.2020)",          gamut: "Rec.2020", yuv: "bt2020", mat: MAT_IMX_TO_REC2020, fn: appleLogFwd,    chromaRolloff: true },
  hlg_2020:      { name: "BT.2100 HLG (Rec.2020)",        gamut: "Rec.2020", yuv: "bt2020", mat: MAT_IMX_TO_REC2020, fn: hlgFwd,         chromaRolloff: false },
  cineon_p3:     { name: "Cineon Film Log (P3-D65)",      gamut: "P3-D65",   yuv: "bt709",  mat: MAT_IMX_TO_P3,      fn: cineonFwd,      chromaRolloff: false },
  rec709_filmic: { name: "Rec.709 Natural / Filmic",      gamut: "Rec.709",  yuv: "bt709",  mat: MAT_IMX_TO_709,     fn: rec709FilmicFwd,chromaRolloff: false },
  slog3:         { name: "Sony S-Log3 (S-Gamut3.Cine)",   gamut: "Rec.2020", yuv: "bt2020", mat: MAT_IMX_TO_REC2020, fn: slog3Fwd,       chromaRolloff: true },
  vlog:          { name: "Panasonic V-Log (V-Gamut)",     gamut: "Rec.2020", yuv: "bt2020", mat: MAT_IMX_TO_REC2020, fn: vlogFwd,        chromaRolloff: true },
  dlog:          { name: "DJI D-Log (D-Gamut)",           gamut: "Rec.2020", yuv: "bt2020", mat: MAT_IMX_TO_REC2020, fn: dlogFwd,        chromaRolloff: true },
  clog3:         { name: "Canon Log 3 (Cinema Gamut)",    gamut: "Rec.2020", yuv: "bt2020", mat: MAT_IMX_TO_REC2020, fn: clog3Fwd,       chromaRolloff: true },
  arri_logc3:    { name: "ARRI LogC3 (AWG3)",             gamut: "Rec.2020", yuv: "bt2020", mat: MAT_IMX_TO_REC2020, fn: arriLogC3Fwd,   chromaRolloff: true },
  bw_trix:       { name: "B&W Monochrome (Tri-X)",        gamut: "Mono",     yuv: "bt709",  mat: MAT_IMX_TO_MONO,    fn: bwTrixFwd,      chromaRolloff: false },
};

// --- Bitrate Table Spec ---
export const BITRATE_GROUPS = [
  { key: "full4k", label: "Full 4:3 (4000×3008 24p)", ids: [6],          cineyi: [190, 100], balanced: [130, 75] },
  { key: "4k60",   label: "4K 48p / 60p",             ids: [2, 3],       cineyi: [190, 100], balanced: [135, 75] },
  { key: "4k24",   label: "4K 24p / 30p",             ids: [0, 1],       cineyi: [190,  90], balanced: [120, 65] },
  { key: "27k60",  label: "2.7K 16:9 48p / 60p",      ids: [9, 12],      cineyi: [175,  90], balanced: [110, 60] },
  { key: "27k24",  label: "2.7K 24p / 30p & 4:3",     ids: [10, 11, 14], cineyi: [175,  75], balanced: [100, 55] },
  { key: "1440h",  label: "1440p 4:3 48p / 60p",      ids: [20, 23],     cineyi: [100,  75], balanced: [ 80, 50] },
  { key: "1440l",  label: "1440p 4:3 30p",            ids: [21],         cineyi: [100,  50], balanced: [ 75, 45] },
  { key: "27kog",  label: "2.7K Open-Gate 24p",       ids: [22],         cineyi: [175,  50], balanced: [100, 50] },
  { key: "1080h",  label: "1080p 120p",               ids: [75, 76],     cineyi: [190, 100], balanced: [120, 70] },
  { key: "1080m",  label: "1080p 60p",                ids: [24, 26],     cineyi: [100,  50], balanced: [ 75, 45] },
  { key: "1080s",  label: "1080p 30p / 48p",          ids: [61, 29, 30], cineyi: [ 75,  50], balanced: [ 60, 40] },
  { key: "1080p24",label: "1080p 24p",                ids: [62],         cineyi: [175,  50], balanced: [ 80, 45] },
  { key: "720p",   label: "720p 240p",                ids: [78],         cineyi: [190,  90], balanced: [120, 65] },
];

// --- ARMv7 Encoder Helpers ---
const hex = n => "0x" + (n >>> 0).toString(16).padStart(8, "0");
const bInsn = (pc, dst, cond = 0xe) => (((cond << 28) | 0x0a000000 | (((dst - (pc + 8)) >> 2) & 0x00ffffff)) >>> 0);
const movw = (rd, imm16) => ((0xe3000000 | ((imm16 & 0xf000) << 4) | (rd << 12) | (imm16 & 0xfff)) >>> 0);
const movt = (rd, imm16) => ((0xe3400000 | ((imm16 & 0xf000) << 4) | (rd << 12) | (imm16 & 0xfff)) >>> 0);
const movImm = (rd, imm8, rot = 0) => ((0xe3a00000 | (rd << 12) | ((rot & 0xf) << 8) | (imm8 & 0xff)) >>> 0);
const ldrImm = (rt, rn, off) => ((0xe5900000 | (rn << 16) | (rt << 12) | (off & 0xfff)) >>> 0);
const strImm = (rt, rn, off) => ((0xe5800000 | (rn << 16) | (rt << 12) | (off & 0xfff)) >>> 0);
const strPost = (rt, rn, off) => ((0xe4800000 | (rn << 16) | (rt << 12) | (off & 0xfff)) >>> 0);
const addImm = (rd, rn, imm8) => ((0xe2800000 | (rn << 16) | (rd << 12) | (imm8 & 0xff)) >>> 0);
const subImm = (rd, rn, imm8) => ((0xe2400000 | (rn << 16) | (rd << 12) | (imm8 & 0xff)) >>> 0);
const cmpImm = (rn, imm8) => ((0xe3500000 | (rn << 16) | (imm8 & 0xff)) >>> 0);
const push = regMask => ((0xe92d0000 | regMask) >>> 0);
const pop = regMask => ((0xe8bd0000 | regMask) >>> 0);

function floatHex(f) {
  const buf = new ArrayBuffer(4);
  new DataView(buf).setFloat32(0, f, true);
  return hex(new DataView(buf).getUint32(0, true));
}

function packLut256(fn) {
  const u16 = [];
  for (let i = 0; i < 256; i++) {
    const lin = Math.pow(i / 255.0, 2.2);
    const v = Math.max(0, Math.min(1, fn(lin)));
    u16.push(Math.round(v * 4095));
  }
  const u32 = [];
  for (let i = 0; i < 256; i += 2) u32.push(((u16[i + 1] << 16) | u16[i]) >>> 0);
  return u32;
}

// --- Premade Non-Editable UVC Webcam autoexec.ash ---
export function generateUvcAsh() {
  return [
    "sleep 12",
    "t app test chg_usbmode uavc",
    "",
  ].join("\n");
}

// --- Main Cinema Mod autoexec.ash Generator ---
export function generateAutoexecAsh(userCfg = {}) {
  const cfg = {
    ...DEFAULT_CONFIG,
    ...userCfg,
    color: { ...DEFAULT_CONFIG.color, ...(userCfg.color || {}) },
    nr: { ...DEFAULT_CONFIG.nr, ...(userCfg.nr || {}) },
    encoding: { ...DEFAULT_CONFIG.encoding, ...(userCfg.encoding || {}) },
    hardware: { ...DEFAULT_CONFIG.hardware, ...(userCfg.hardware || {}) },
    audio: { ...DEFAULT_CONFIG.audio, ...(userCfg.audio || {}) },
  };

  const flatProf = COLOR_PROFILES[cfg.color.flatSlot] || COLOR_PROFILES.apple_log;
  const yiProf   = COLOR_PROFILES[cfg.color.yiSlot]   || COLOR_PROFILES.hlg_2020;

  const TONE_CAVE_ADDR = 0x245980;
  const LOG_LUT_ADDR   = 0x245a00;
  const CC_CAVE_ADDR   = 0x245c00;
  const CC_DATA_ADDR   = 0x245d80;
  const MODE_FLAG_ADDR = 0x245db4;
  const GOP_CAVE_ADDR  = 0x245dc0;
  const HLG_LUT_ADDR   = 0x245e00;
  const CS_CAVE_ADDR   = 0x246000;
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

  const lines = ["sleep 12"];

  // 1. 10-bit HEVC Main 10 + 2.7K 4:3 Open-Gate (ResID 22)
  lines.push("writel 0x002104a8 0xea00012a");
  lines.push("writel 0x002102bc 0xe3833001");
  lines.push("writel 0x00ac2cfc 0x07f00aa0");
  lines.push("writel 0x00acb594 0x07f00aa0");

  // 2. Standby HD Live Viewfinder (1280x960 4:3 / 1280x720 16:9 @ 6 Mbps)
  if (cfg.hardware.vfMode === "hd_6m") {
    lines.push("writel 0x00ac31c4 0x03c00500");
    lines.push("writel 0x00acba5c 0x03c00500");
    lines.push("writel 0x00ac3194 0x02d00500");
    lines.push("writel 0x00acba2c 0x02d00500");
    for (const a of [
      0x00aba9a4, 0x00aba9b4, 0x00aba9c4, 0x00aba9d4, 0x00aba9e4, 0x00aba9f4,
      0x00abaa04, 0x00abaa14, 0x00abaa24, 0x00abaa34, 0x00abaa44, 0x00abaa54,
    ]) lines.push(`writel ${hex(a)} 0x40c00000`);
  }

  // 3. True Integer FPS + Full 4000x3008 & 2.7K 4:3 @ 24.000fps
  if (cfg.encoding.trueIntegerFps) {
    lines.push("writel 0x0072b150 0x00001577", "writel 0x0072b160 0x000003e8");
    lines.push("writel 0x0072b650 0x000029da", "writel 0x0072b660 0x000003e8");
    lines.push("writel 0x0072b6a0 0x00002c64", "writel 0x0072b6b0 0x000003e8");
    lines.push("writel 0x0072b6f0 0x00000f06", "writel 0x0072b700 0x000003e8");
    for (const id of [6, 14]) {
      lines.push(`writel ${hex(0x00ac2aec + id * 0x18 + 12)} 0x00005dc0`);
      lines.push(`writel ${hex(0x00acb384 + id * 0x18 + 12)} 0x00005dc0`);
    }
    for (const id of [0,1,2,3,4,6,9,10,11,12,13,14,20,21,22,23,24,26,29,30,61,62,75,76,78]) {
      lines.push(`writel ${hex(0x00ac2aec + id * 0x18 + 8)} 0x000003e8`);
      lines.push(`writel ${hex(0x00acb384 + id * 0x18 + 8)} 0x000003e8`);
    }
  }

  // 4. Bitrates
  if (cfg.encoding.bitratePreset !== "stock") {
    for (const g of BITRATE_GROUPS) {
      const ov = cfg.encoding.bitrateOverrides?.[g.key];
      const basePair = cfg.encoding.bitratePreset === "balanced" ? g.balanced : g.cineyi;
      const hm = Math.max(10, Math.min(200, Number(ov?.hm ?? basePair[0])));
      const lo = Math.max(10, Math.min(200, Number(ov?.lo ?? basePair[1])));
      const hmHex = floatHex(hm), loHex = floatHex(lo);
      for (const id of g.ids) {
        const base = 0x00ab9c84 + id * 0x30;
        lines.push(`writel ${hex(base + 0x00)} ${hmHex}`);
        lines.push(`writel ${hex(base + 0x10)} ${hmHex}`);
        lines.push(`writel ${hex(base + 0x20)} ${loHex}`);
      }
    }
  }

  // 5. Dynamic Quality-Based GOP Cave
  const gopHi = Math.max(1, Math.min(60, Number(cfg.encoding.gopHigh) || 1));
  const gopMd = Math.max(1, Math.min(60, Number(cfg.encoding.gopMed) || 8));
  const gopLo = Math.max(1, Math.min(60, Number(cfg.encoding.gopLow) || 24));
  const gopCave = [];
  {
    const emit = w => gopCave.push(w >>> 0);
    const pc = () => GOP_CAVE_ADDR + gopCave.length * 4;
    emit(0xe51b0160); emit(0xe1d000b4); emit(0xe3500d1e);
    emit(0x33a01008);
    const bloStoreIdx = gopCave.length; emit(0);
    emit(movw(0, 0x7680)); emit(movt(0, 0x01ef)); emit(ldrImm(0, 0, 0));
    emit(movImm(1, gopLo));
    emit(cmpImm(0, 1)); emit(0x03a01000 | (gopMd & 0xff));
    emit(cmpImm(0, 0)); emit(0x03a01000 | (gopHi & 0xff));
    gopCave[bloStoreIdx] = bInsn(GOP_CAVE_ADDR + bloStoreIdx * 4, pc(), 0x3);
    emit(0xe1c310b0);
    emit(bInsn(pc(), 0x13f2d8, 0xe));
  }
  gopCave.forEach((w, i) => lines.push(`writel ${hex(GOP_CAVE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x0013f2d4 ${hex(bInsn(0x13f2d4, GOP_CAVE_ADDR, 0xe))}`);

  // 6. Noise Reduction & Sharpening (MCTF TNR + Spatial NR + Sharpening)
  if (cfg.nr.lumaTnr < 3 || cfg.nr.chromaTnr !== 1) {
    const mctfCave = [];
    const emit = w => mctfCave.push(w >>> 0);
    const pc = () => MCTF_HI_ADDR + mctfCave.length * 4;
    if (cfg.nr.lumaTnr === 0 && cfg.nr.chromaTnr === 0) {
      // Super 8 Zero-NR: disable video_mctf completely!
      emit(movImm(3, 0));
      emit(strImm(3, 5, 0)); // video_mctf.enable = 0
      emit(bInsn(pc(), 0x245760, 0xe));
    } else {
      emit(push(0x0003));
      emit(ldrImm(0, 5, 0x20)); // stock ADJ y_temporal_alpha0
      if (cfg.nr.lumaTnr === 0) {
        emit(0xe3a030ff);
        emit(0xe5853020); emit(0xe5853024); emit(0xe5853028); emit(0xe585302c);
        emit(0xe3a03000); emit(0xe5853174); emit(0xe2854902);
        emit(0xe5843198); emit(0xe58431bc); emit(0xe58432b8);
        emit(0xe5843324); emit(0xe5843390); emit(0xe58433b4);
      } else if (cfg.nr.lumaTnr === 1 || cfg.nr.lumaTnr === 2) {
        const val = cfg.nr.lumaTnr === 1 ? 210 : 160;
        emit(movImm(3, val));
        emit(0xe5853020); emit(0xe5853024); emit(0xe5853028); emit(0xe585302c);
      }
      if (cfg.nr.chromaTnr === 0) {
        emit(0xe3a030ff);
        for (const off of [0x40,0x44,0x48,0x4c,0x60,0x64,0x68,0x6c]) emit(strImm(3, 5, off));
      } else if (cfg.nr.chromaTnr === 2 || cfg.nr.chromaTnr === 3) {
        let bhiIdx = -1;
        if (cfg.nr.chromaTnr === 2) { emit(cmpImm(0, 96)); bhiIdx = mctfCave.length; emit(0); }
        for (const off of [0x40,0x44,0x48,0x4c,0x60,0x64,0x68,0x6c]) {
          emit(ldrImm(1, 5, off));
          emit(0xe1a010a1); // lsr #1
          emit(strImm(1, 5, off));
        }
        if (bhiIdx >= 0) mctfCave[bhiIdx] = bInsn(MCTF_HI_ADDR + bhiIdx * 4, pc(), 0x8);
      }
      emit(pop(0x0003));
      emit(bInsn(pc(), 0x245760, 0xe));
    }
    mctfCave.forEach((w, i) => lines.push(`writel ${hex(MCTF_HI_ADDR + i * 4)} ${hex(w)}`));
    lines.push(`writel 0x0024574c ${hex(bInsn(0x24574c, MCTF_HI_ADDR, 0xe))}`);
  }

  // Spatial NR (first 5) & Sharpening (last 5)
  const spatialSites = [[0x241d8c,4],[0x242914,5],[0x241c24,4],[0x2422e4,5],[0x244104,4]];
  const sharpSites   = [[0x24360c,4],[0x244488,4],[0x242d7c,4],[0x242fbc,5],[0x244f80,4]];
  const disableSites = [
    ...(cfg.nr.spatialNr === 0 ? spatialSites : []),
    ...(cfg.nr.sharpening === 0 ? sharpSites : []),
  ];
  for (const [addr, reg] of disableSites) {
    const strb = (0xe5c03000 | (reg << 16)) >>> 0;
    lines.push(`writel ${hex(addr + 0x10)} 0xe1a00000`, `writel ${hex(addr + 0x0c)} 0xe1a00000`);
    lines.push(`writel ${hex(addr + 0x08)} 0xe1a00000`, `writel ${hex(addr + 0x00)} 0xe3a03000`);
    lines.push(`writel ${hex(addr + 0x04)} ${hex(strb)}`);
  }

  // 7. Dual ToneCurve LUTs + Cave
  const flatLut = packLut256(flatProf.fn);
  const yiLut   = packLut256(yiProf.fn);
  flatLut.forEach((w, i) => lines.push(`writel ${hex(LOG_LUT_ADDR + i * 4)} ${hex(w)}`));
  yiLut.forEach((w, i)   => lines.push(`writel ${hex(HLG_LUT_ADDR + i * 4)} ${hex(w)}`));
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
  toneCave.forEach((w, i) => lines.push(`writel ${hex(TONE_CAVE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x002415ec ${hex(bInsn(0x2415ec, TONE_CAVE_ADDR, 0xe))}`);

  // 8. RGB->YUV Matrix Cave (BT.2020 or BT.709 Full-Range based on primary Flat slot)
  const yuvCoeffs = flatProf.yuv === "bt709"
    ? [218, 732, 74, -117, -395, 512, 512, -465, -47]
    : [269, 694, 61, -143, -369, 512, 512, -471, -41];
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

  // 9. 3D CC Matrix Cave + Flat/Yi Slot Detector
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
    const blTo = idx => (0xeb000000 | (((chanEvalPc - (CC_CAVE_ADDR + idx * 4 + 8)) >> 2) & 0x00ffffff)) >>> 0;
    ccCave[bl0] = blTo(bl0); ccCave[bl1] = blTo(bl1); ccCave[bl2] = blTo(bl2);
  }
  ccData.forEach((w, i) => lines.push(`writel ${hex(CC_DATA_ADDR + i * 4)} ${hex(w)}`));
  ccCave.forEach((w, i) => lines.push(`writel ${hex(CC_CAVE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x002417f0 ${hex(bInsn(0x2417f0, CC_CAVE_ADDR, 0xe))}`);

  // 10. Highlight Chroma Roll-Off (for Log Flat slot)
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

  // 11. True Fixed ISO (100..6400 + Extended 12800) & Clean Dgain=1.0x Lock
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
    emit(movImm(0, 1));
    emit((0xeb000000 | (((0x3ee94 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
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
    emit(0x93a00a01); emit(0x83a00a02); emit(0xe50b0024);
    const bls = dgainCave.length; emit(0);
    emit(movw(0, 6400)); emit(0xee070a90); emit(0xeef87a67);
    dgainCave[bls] = bInsn(DGAIN_CAVE_ADDR + bls * 4, pc(), 0x9);
    emit(0xeec77a87); emit(0xed4b7a0a); emit(movw(0, 0x0a50));
    emit(bInsn(pc(), 0x3ef70, 0xe));
  }
  dgainCave.forEach((w, i) => lines.push(`writel ${hex(DGAIN_CAVE_ADDR + i * 4)} ${hex(w)}`));
  lines.push(`writel 0x0003ef68 ${hex(bInsn(0x3ef68, DGAIN_CAVE_ADDR, 0xe))}`);

  // 12. Double-Tap LCD 1:1 Focus Punch-In + Auto-Reset on REC
  if (cfg.hardware.doubleTap1to1) {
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
      emit((0xeb000000 | (((0x251ae8 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
      emit(0xe3a00000);
      emit((0xeb000000 | (((0x140ec0 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
      emit(0xe28dd020); emit(0xe8bd801f);
    }
    const dzoomResetCave = [];
    {
      const emit = w => dzoomResetCave.push(w >>> 0);
      const pc = () => DZOOM_RST_ADDR + dzoomResetCave.length * 4;
      emit(0xe92d4010);
      emit((0xeb000000 | (((0x140760 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
      emit(movw(4, DZOOM_FLAG_ADDR & 0xffff)); emit(movt(4, DZOOM_FLAG_ADDR >>> 16));
      emit(ldrImm(4, 4, 0)); emit(0xe3540000);
      emit((0x1b000000 | (((DZOOM_CAVE_ADDR - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
      emit(0xe8bd8010);
    }
    lines.push(`writel ${hex(DZOOM_FLAG_ADDR)} 0x00000000`);
    dzoomCave.forEach((w, i) => lines.push(`writel ${hex(DZOOM_CAVE_ADDR + i * 4)} ${hex(w)}`));
    lines.push(`writel 0x00085674 ${hex((0xeb000000 | (((DZOOM_CAVE_ADDR - (0x85674 + 8)) >> 2) & 0x00ffffff)) >>> 0)}`);
    lines.push(`writel 0x000ce264 ${hex((0xeb000000 | (((DZOOM_CAVE_ADDR - (0xce264 + 8)) >> 2) & 0x00ffffff)) >>> 0)}`);
    dzoomResetCave.forEach((w, i) => lines.push(`writel ${hex(DZOOM_RST_ADDR + i * 4)} ${hex(w)}`));
    lines.push(`writel 0x000488dc ${hex((0xeb000000 | (((DZOOM_RST_ADDR - (0x488dc + 8)) >> 2) & 0x00ffffff)) >>> 0)}`);
  }

  // 13. Internal LCD 1.33x Desqueeze (Video Rotate toggle)
  if (cfg.hardware.lcdDesqueeze) {
    const desqCave = [];
    {
      const emit = w => desqCave.push(w >>> 0);
      const pc = () => DESQ_CAVE_ADDR + desqCave.length * 4;
      emit(0xe5901014);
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
    lines.push(`writel 0x000cab54 ${hex((0xeb000000 | (((DESQ_TOG_ADDR - (0xcab54 + 8)) >> 2) & 0x00ffffff)) >>> 0)}`);
  }

  // 14. Ensure USB mode is MSC
  lines.push("t app test chg_usbmode msc");

  // 15. Secondary Recording H.264 Wi-Fi Preview (960x720 @ 3.5 Mbps All-I)
  if (cfg.hardware.vfMode === "hd_6m") {
    lines.push(
      "writel 0x00aa8874 0x00000001", "writel 0x00aa8890 0x00000001",
      "writel 0x000488d4 0xe30607e0", "writel 0x000488d8 0xe3400035",
      "writel 0x0004c590 0xe30607e0", "writel 0x0004c594 0xe3400035",
      "writel 0x00aa8850 0x003567e0",
      "writel 0x00143880 0xe3a02d0f", "writel 0x00143884 0xe3a03e2d",
      "writel 0x00143888 0xeafffe0a"
    );
  }

  // 16. Audio (Bitrate, EQ Bypass, ALC5633 Fixed PGA)
  const audioBps = hex((Number(cfg.audio.bitrateKbps) || 320) * 1000);
  lines.push(`writel 0x00a972b0 ${audioBps}`, `writel 0x00a972cc ${audioBps}`);
  if (cfg.audio.eqBypass) {
    lines.push("writel 0x001b8c08 0xe3a00000", "writel 0x001b8c0c 0xe12fff1e");
  }
  if (cfg.audio.fixedPga) {
    lines.push(
      "writel 0x00419e60 0xe3a00902", "writel 0x0041a104 0xe3a0100e",
      "writel 0x0041a1d8 0xe3a00902", "writel 0x0041a314 0xe3a00902",
      "writel 0x0041a320 0xe3a0100e", "writel 0x0041a3dc 0xe3a00902",
      "writel 0x0041a4a0 0xe3a00902", "writel 0x0041a50c 0xe3a0100e",
      "writel 0x0041a5dc 0xe3a00902", "writel 0x0041a648 0xe3a0100e",
      "writel 0x0041a6e8 0xe3a00902"
    );
  }

  lines.push("");
  return lines.join("\n");
}
