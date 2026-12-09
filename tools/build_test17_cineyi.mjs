import fs from "fs";

// ============================================================================
// CineYi Test #17 Builder (Z18V13L_1.4.14):
//   - Base: Test #13 (10-bit HEVC Main 10, All-I, Zero Spatial/Luma NR,
//     Zero Sharpening, Chroma-Only TNR, Apple Log + IMX377->Rec.2020,
//     BT.2020 Full-Range YUV, 2.7K 4:3 Open-Gate True 24.000 fps)
//   - Bitrate: 150 Mbps (rock-solid on Lexar V30 U3 + Wi-Fi dual stream)
//   - Wi-Fi Preview: dual 1 + duals 1 + All-I (N=1, IDR=1) 4 Mbps Secondary H.264
//   - NEW: Hardware Highlight Chroma Roll-Off (AmbaDSP_ImgSetChromaScale @ 0x241aac)
//     tapers chroma smoothly from 100% -> ~5% across top 19% luminance (idx 104..127)
//     for clean neutral filmic white highlights without digital pink/cyan clipping!
//   - NEW: 320 kbps 48kHz Stereo AAC-LC Audio (0x00a972b0 & 0x00a972cc -> 320000)
//   - NEW: Disable Aggressive Audio EQ (AmbaUserAudioCodec_EQEnable @ 0x1b8c08 -> return 0)
// ============================================================================

const hex = n => "0x" + (n >>> 0).toString(16).padStart(8, "0");
const bInsn = (pc, dst, cond = 0xe) =>
  (((cond << 28) | 0x0a000000 | (((dst - (pc + 8)) >> 2) & 0x00ffffff)) >>> 0);

// Start from Test #13 and set 150 Mbps + dual 1 + duals 1
let lines = fs.readFileSync("/config/workspace/yi4kplus-mod/scripts/test13_10bit_190m_alli_chroma_tnr_applelog2020.ash", "utf8")
  .replace(/0x433e0000/g, "0x43160000") // 150.0 Mbps
  .replace("t app test record dual 0", "t app test record dual 1")
  .replace("t app test record duals 0", "t app test record duals 1")
  .trimEnd()
  .split(/\r?\n/);

// --- 1. Highlight Chroma Roll-Off Cave @ 0x241b18 (hooked from 0x241ae0 in AmbaDSP_ImgSetChromaScale) ---
// r4 = pChromaScale ([r4+0]=enable, [r4+4..r4+0x200]=uint32 gain_curve[128])
// Tapers gain_curve[104..127] (offsets +0x1a4..+0x200) from 1024 down to 58 (step -42)
const CS_CAVE = 0x241b18;
const csCave = [];
const emit = w => csCave.push(w >>> 0);
const pc = () => CS_CAVE + csCave.length * 4;

emit(0xe92d000e);                  // push {r1, r2, r3}
emit(0xe3a01001);                  // mov  r1, #1
emit(0xe5841000);                  // str  r1, [r4, #0]       (enable = 1)
emit(0xe2843f69);                  // add  r3, r4, #0x1a4     (0x69 ror 30 = 0x1a4 = &gain_curve[104])
emit(0xe3a02b01);                  // mov  r2, #1024          (1 ror 22 = 0x400 = 1024)
emit(0xe3a01018);                  // mov  r1, #24            (24 entries: idx 104..127)
const loopPc = pc();
emit(0xe4832004);                  // str  r2, [r3], #4       (*p++ = gain)
emit(0xe242202a);                  // sub  r2, r2, #42        (gain -= 42 -> ends at 58)
emit(0xe2511001);                  // subs r1, r1, #1
emit(bInsn(pc(), loopPc, 0x1));    // bne  loop
emit(0xe8bd000e);                  // pop  {r1, r2, r3}
emit(bInsn(pc(), 0x241af4, 0xe));  // b    0x241af4

const bCsHook = bInsn(0x241ae0, CS_CAVE, 0xe);

// Verify rotated immediates & branch targets
console.log("ChromaScale cave:", csCave.length, "words, ends @", hex(pc()), "(limit 0x241b68)");
if (pc() > 0x241b68) throw new Error("ChromaScale cave overflow!");
console.log("  0x241ae0 ->", hex(CS_CAVE), "insn=", hex(bCsHook));

const insertIdx = lines.findIndex(l => l.startsWith("t dsp cfg"));
const extra = [
  // All-I 4 Mbps Secondary H.264 (low-lag Wi-Fi recording preview)
  "writel 0x00aa8874 0x00000001",
  "writel 0x00aa8890 0x00000001",
  "writel 0x00aa8860 0x003d0900",
  // 320 kbps 48kHz Stereo AAC-LC Audio
  "writel 0x00a972b0 0x0004e200",
  "writel 0x00a972cc 0x0004e200",
  // Disable Aggressive Audio EQ (AmbaUserAudioCodec_EQEnable -> return 0)
  "writel 0x001b8c08 0xe3a00000",
  "writel 0x001b8c0c 0xe12fff1e",
  // Highlight Chroma Roll-Off cave + hook (write cave BEFORE hook!)
  ...csCave.map((w, i) => `writel ${hex(CS_CAVE + i * 4)} ${hex(w)}`),
  `writel 0x00241ae0 ${hex(bCsHook)}`,
];

lines.splice(insertIdx, 0, ...extra);

const outPath = "/config/workspace/yi4kplus-mod/scripts/test17_cineyi_full.ash";
fs.writeFileSync(outPath, lines.join("\n") + "\n", "utf8");
console.log(`Wrote ${outPath} (${lines.length} commands)`);
