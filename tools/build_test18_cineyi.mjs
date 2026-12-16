import fs from "fs";

// ============================================================================
// CineYi Test #18 Builder (Z18V13L_1.4.14):
//   - 4K (3840x2160):      10-bit HEVC Main 10, Long-GOP (M=1, N=12), 190 Mbps
//   - 2.7K (4:3 & 16:9):   10-bit HEVC Main 10, All-I   (M=1, N=1),  175 Mbps
//   - 2.7K 4:3 Open-Gate:  2720x2032 @ True 24.000 fps (remapped 1440p 24p slot)
//   - Color Profiles (both share true IMX377->Rec.2020 3D CC + BT.2020 Full-Range YUV):
//       * Flat Color  -> Official Apple Log (Rec.2020) + Highlight Chroma Roll-Off (idx 76..89)
//       * Yi Color    -> Official ITU-R BT.2100 HLG (Rec.2020) (stock top-end chroma roll-off)
//   - Clean Sensor Detail: Zero spatial/luma NR, zero digital sharpening, Chroma-Only TNR (ADJ ON)
//   - Wi-Fi Live Preview:  960x720 (4:3) @ 3.5 Mbps All-I Secondary H.264 (dual 1 + duals 1)
//   - Audio:               320 kbps 48 kHz Stereo AAC-LC + Audio EQ Bypass
//   - USB Mode:            Forced MSC (prevents UVC NVRAM lockup)
// ============================================================================

const hex = n => "0x" + (n >>> 0).toString(16).padStart(8, "0");

// --- ARMv7 Encoder Helpers ---
const bInsn = (pc, dst, cond = 0xe) =>
  (((cond << 28) | 0x0a000000 | (((dst - (pc + 8)) >> 2) & 0x00ffffff)) >>> 0);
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
const ldrPost = (rt, rn, off) =>
  ((0xe4900000 | (rn << 16) | (rt << 12) | (off & 0xfff)) >>> 0);
const addImm = (rd, rn, imm8) =>
  ((0xe2800000 | (rn << 16) | (rd << 12) | (imm8 & 0xff)) >>> 0);
const subImm = (rd, rn, imm8) =>
  ((0xe2400000 | (rn << 16) | (rd << 12) | (imm8 & 0xff)) >>> 0);
const cmpImm = (rn, imm8) =>
  ((0xe3500000 | (rn << 16) | (imm8 & 0xff)) >>> 0);
const push = regMask => ((0xe92d0000 | regMask) >>> 0);
const pop = regMask => ((0xe8bd0000 | regMask) >>> 0);

// --- Memory Map inside dead debug-print cave (0x245940..0x246474) ---
const MCTF_CAVE_ADDR = 0x245940; // 15 words
const TONE_CAVE_ADDR = 0x245980; // Dual-profile ToneCurve cave
const LOG_LUT_ADDR   = 0x245a00; // 128 words (Apple Log 12-bit LUT)
const CC_CAVE_ADDR   = 0x245c00; // IMX377->Rec.2020 3D CC generator + Flat/Yi detector
const CC_DATA_ADDR   = 0x245d80; // 14 words ([12]=stock Flat marker, [13]=isHLG flag @ 0x245db4)
const MODE_FLAG_ADDR = 0x245db4; // 0 = Flat (Apple Log), 1 = Yi Color (HLG)
const GOP_CAVE_ADDR  = 0x245dc0; // 7 words (4K -> N=12 Long-GOP, 2.7K/1080p -> N=1 All-I)
const HLG_LUT_ADDR   = 0x245e00; // 128 words (ITU-R BT.2100 HLG 12-bit LUT)
const CS_CAVE_ADDR    = 0x246000; // 22 words (Highlight Chroma Roll-Off, Apple Log only)
const DZOOM_FLAG_ADDR = 0x24605c; // 0 = 1x wide, 1 = 4x (1:1 focus punch-in)
const DZOOM_CAVE_ADDR = 0x246060; // Double-tap LCD -> 4x/1x hardware dzoom toggle!
const DZOOM_RST_ADDR  = 0x2460d0; // Auto-reset 4x -> 1x on Record Start (hooked @ 0x488dc)
const TELE_FLAG_ADDR  = 0x2460f4; // 0 = 1.0x, 1 = 1.5x, 2 = 2.0x Tele-Converter
const TELE_CAVE_ADDR  = 0x2460f8; // Tele-Converter cycle cave (hooked @ 0xc9398 video_stamp)
const DESQ_FLAG_ADDR  = 0x246174; // 0 = normal 4:3 LCD, 1 = 1.33x full-width 640x360 LCD
const DESQ_CAVE_ADDR  = 0x246178; // AppLibDisp_CalcPreviewWindowSize hook (@ 0x1073d8)
const DESQ_TOG_ADDR   = 0x2461b8; // settings_set_image_rotate hook (@ 0xcab54)
const MCTF_HI_ADDR    = 0x2461e0; // Chroma-Only TNR + ISO 1600+ Strong Chroma boost
const ISO_PARSE_ADDR  = 0x246290; // Unlock 100..6400 in iq_video_iso (@ 0xc4cb4)
const ISO_FIX_ADDR    = 0x246300; // True Fixed ISO lock via rec_connected_cam_fix_video_iso(1)
const DGAIN_CAVE_ADDR = 0x246320; // Dgain=1.0x (0dB) for 100..6400, Dgain=2.0x (+1 stop) for 12800!
const YUV_CAVE_ADDR  = 0x241960; // BT.2020 Full-Range RGB->YUV Matrix cave

// --- 1A. Official Apple Log Tone Curve (256 x uint16, 12-bit 0..4095) ---
const R0 = -0.05641088, Rt = 0.01, cAL = 47.28711236;
const beta = 0.00964052, gamma = 0.08550479, delta = 0.69336945;
function appleLogFwd(R) {
  if (R < R0) return 0;
  if (R < Rt) return cAL * (R - R0) * (R - R0);
  return gamma * Math.log2(R + beta) + delta;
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
  return { u16, u32 };
}

const appleLogLut = packLut256(appleLogFwd);

// --- 1B. Official ITU-R BT.2100 HLG Tone Curve (256 x uint16, 12-bit 0..4095) ---
// E_scale = 0.55 maps 18% mid-grey (0.18 -> 0.099) to ~54% IRE (broadcast HLG mid-grey)
// and sensor clip (1.0 -> 0.55) to ~89% IRE for rich, natural SDR/HDR viewing straight out of camera.
const aHlg = 0.17883277, bHlg = 0.28466892, cHlg = 0.55991073;
function hlgFwd(lin) {
  const E = lin * 0.55;
  if (E <= 0) return 0;
  if (E <= 1 / 12) return Math.sqrt(3 * E);
  return aHlg * Math.log(12 * E - bHlg) + cHlg;
}
const hlgLut = packLut256(hlgFwd);

console.log(`Apple Log: [0]=${appleLogLut.u16[0]} (${(appleLogLut.u16[0]/40.95).toFixed(1)}%), mid18=${appleLogLut.u16[117]} (${(appleLogLut.u16[117]/40.95).toFixed(1)}%), [255]=${appleLogLut.u16[255]} (${(appleLogLut.u16[255]/40.95).toFixed(1)}%)`);
console.log(`BT.2100 HLG: [0]=${hlgLut.u16[0]} (${(hlgLut.u16[0]/40.95).toFixed(1)}%), mid18=${hlgLut.u16[117]} (${(hlgLut.u16[117]/40.95).toFixed(1)}%), [255]=${hlgLut.u16[255]} (${(hlgLut.u16[255]/40.95).toFixed(1)}%)`);

// --- 2. Dual-Profile ToneCurve Cave @ 0x245980 (hooked from 0x2415ec) ---
const toneCave = [];
{
  const emit = w => toneCave.push(w >>> 0);
  const pc = () => TONE_CAVE_ADDR + toneCave.length * 4;
  emit(push(0x000f));                     // push {r0, r1, r2, r3}
  emit(movw(3, MODE_FLAG_ADDR & 0xffff)); // r3 = 0x245db4 (&isHLG)
  emit(movt(3, MODE_FLAG_ADDR >>> 16));
  emit(ldrImm(3, 3, 0));                  // r3 = isHLG (0=Apple Log, 1=HLG)
  emit(cmpImm(3, 0));
  emit(movw(0, LOG_LUT_ADDR & 0xffff));   // default r0 = LOG_LUT_ADDR (0x245a00)
  emit(movt(0, LOG_LUT_ADDR >>> 16));
  const beqCopyIdx = toneCave.length; emit(0); // beq do_copy (if Flat -> Apple Log)
  emit(movw(0, HLG_LUT_ADDR & 0xffff));   // else r0 = HLG_LUT_ADDR (0x245e00)
  emit(movt(0, HLG_LUT_ADDR >>> 16));
  const copyPc = pc();
  toneCave[beqCopyIdx] = bInsn(TONE_CAVE_ADDR + beqCopyIdx * 4, copyPc, 0x0);
  emit(movImm(1, 0));                     // r1 = byte offset (0..508)
  const loopPc = pc();
  emit(0xe7902001);                       // ldr r2, [r0, r1]
  emit(0xe7842001);                       // str r2, [r4, r1]      (curve_red)
  emit(0xe0843001);                       // add r3, r4, r1
  emit(strImm(2, 3, 0x200));              // str r2, [r3, #0x200]  (curve_green)
  emit(strImm(2, 3, 0x400));              // str r2, [r3, #0x400]  (curve_blue)
  emit(addImm(1, 1, 4));                  // r1 += 4
  emit(0xe3510c02);                       // cmp r1, #0x200 (2 ror 24 = 0x200!)
  emit(bInsn(pc(), loopPc, 0x1));         // bne loop
  emit(pop(0x000f));                      // pop {r0, r1, r2, r3}
  emit(bInsn(pc(), 0x241600, 0xe));       // b 0x241600
  console.log(`ToneCurve cave: ${toneCave.length} words, ends @ ${hex(pc())} (limit ${hex(LOG_LUT_ADDR)})`);
  if (pc() > LOG_LUT_ADDR) throw new Error("ToneCurve cave overflow!");
}
const bToneToCave = bInsn(0x2415ec, TONE_CAVE_ADDR, 0xe);

// --- 3. BT.2020 Full-Range RGB->YUV Matrix Cave @ 0x241960 (hooked from 0x241928) ---
const yuvCave = [];
{
  const emit = w => yuvCave.push(w >>> 0);
  const storeSigned = (off, val) => {
    const v = val & 0xffff;
    emit(movw(3, v));
    if (val < 0) emit(movt(3, 0xffff));
    emit(strImm(3, 4, off));
  };
  storeSigned(0x00,  269); storeSigned(0x04,  694); storeSigned(0x08,   61);
  storeSigned(0x0c, -143); storeSigned(0x10, -369); storeSigned(0x14,  512);
  storeSigned(0x18,  512); storeSigned(0x1c, -471); storeSigned(0x20,  -41);
  emit(bInsn(YUV_CAVE_ADDR + yuvCave.length * 4, 0x24193c, 0xe));
}
const bYuvToCave = bInsn(0x241928, YUV_CAVE_ADDR, 0xe);

// --- 4. IMX377 -> Rec.2020 3D CC LUT Cave @ 0x245c00 + Flat/Yi Detector ---
const ccData = [
  978, 89, -43,
  100, 1151, -227,
  69, -183, 1138,
  4652,        // [9]  scale factor: (v * 4652) >> 10
  1046529,     // [10] max squared (1023^2)
  0x22188621,  // [11] our patched marker at node (8,8,8)
  0x1b36cdb3,  // [12] stock Flat Color node (8,8,8)
  0            // [13] isHLG flag @ 0x245db4 (0=Flat/AppleLog, 1=Yi/HLG)
].map(v => v >>> 0);

const ccCave = [];
{
  const emit = w => ccCave.push(w >>> 0);
  const pc = () => CC_CAVE_ADDR + ccCave.length * 4;

  emit(ldrImm(3, 5, 4));                 // ldr r3, [r5, #4] (MatrixThreeDTableUpdate)
  emit(cmpImm(3, 0));
  const beqExit1Idx = ccCave.length; emit(0);
  emit(ldrImm(3, 5, 12));                // ldr r3, [r5, #12] (pCcThreeD)
  emit(cmpImm(3, 0));
  const beqExit2Idx = ccCave.length; emit(0);

  emit(push(0x47ff));                    // push {r0-r10, lr}
  emit(movw(8, CC_DATA_ADDR & 0xffff));  // r8 = CC_DATA_ADDR (0x245d80)
  emit(movt(8, CC_DATA_ADDR >>> 16));

  // Read node (8,8,8) at pCcThreeD + 0x22a0:
  emit(movw(9, 0x22a0));
  emit(0xe793a009);                      // ldr r10, [r3, r9]
  emit(ldrImm(9, 8, 44));                // ldr r9, [r8, #44] (our marker 0x22188621)
  emit(0xe15a0009);                      // cmp r10, r9
  const beqDoneIdx = ccCave.length; emit(0); // beq done_pop (already patched!)

  // Detect Flat (0x1b36cdb3 -> isHLG=0) vs Yi Color (other -> isHLG=1) before overwriting!
  emit(ldrImm(9, 8, 48));                // ldr r9, [r8, #48] (stock Flat 0x1b36cdb3)
  emit(0xe15a0009);                      // cmp r10, r9
  emit(0x03a09000);                      // moveq r9, #0 (Flat -> Apple Log)
  emit(0x13a09001);                      // movne r9, #1 (Yi Color -> HLG)
  emit(strImm(9, 8, 52));                // str r9, [r8, #52] (0x245db4 = isHLG)

  emit(addImm(0, 3, 128));               // r0 = pCcThreeD + 128
  emit(movImm(1, 0));                    // r1 = 0 (r)
  const loopR = pc();
  emit(0xe0040191);                      // mul r4, r1, r1
  emit(movImm(2, 0));                    // r2 = 0 (g)
  const loopG = pc();
  emit(0xe0050292);                      // mul r5, r2, r2
  emit(movImm(3, 0));                    // r3 = 0 (b)
  const loopB = pc();
  emit(0xe0060393);                      // mul r6, r3, r3

  emit(movImm(9, 0));                    // R row
  const bl0 = ccCave.length; emit(0);
  emit(0xe1a07009);                      // mov r7, r9
  emit(movImm(9, 12));                   // G row
  const bl1 = ccCave.length; emit(0);
  emit(0xe1877509);                      // orr r7, r7, r9, lsl #10
  emit(movImm(9, 24));                   // B row
  const bl2 = ccCave.length; emit(0);
  emit(0xe1877a09);                      // orr r7, r7, r9, lsl #20
  emit(strPost(7, 0, 4));                // str r7, [r0], #4

  emit(addImm(3, 3, 1));
  emit(cmpImm(3, 16));
  emit(bInsn(pc(), loopB, 0x1));
  emit(addImm(2, 2, 1));
  emit(cmpImm(2, 16));
  emit(bInsn(pc(), loopG, 0x1));
  emit(addImm(1, 1, 1));
  emit(cmpImm(1, 16));
  emit(bInsn(pc(), loopR, 0x1));

  const donePopPc = pc();
  emit(pop(0x47ff));                     // pop {r0-r10, lr}
  const exitNoPopPc = pc();
  emit(bInsn(pc(), 0x241804, 0xe));      // b 0x241804

  // Subroutine chan_eval:
  const chanEvalPc = pc();
  emit(0xe088a009);                      // add r10, r8, r9
  emit(ldrImm(12, 10, 0));
  emit(0xe009049c);                      // mul r9, ip, r4
  emit(ldrImm(12, 10, 4));
  emit(0xe029959c);                      // mla r9, ip, r5, r9
  emit(ldrImm(12, 10, 8));
  emit(0xe029969c);                      // mla r9, ip, r6, r9
  emit(cmpImm(9, 0));
  emit(0xb3a09000);                      // movlt r9, #0
  emit(ldrImm(12, 8, 36));               // 4652
  emit(0xe0090c99);                      // mul r9, r9, ip
  emit(0xe1a09529);                      // lsr r9, r9, #10
  emit(ldrImm(12, 8, 40));               // 1046529
  emit(0xe159000c);
  emit(0x81a0900c);
  emit(push(0x0010));                    // push {r4}
  emit(movImm(10, 0));
  emit(0xe3a0cc02);                      // mov ip, #512
  const sqrtLoop = pc();
  emit(0xe18a400c);                      // orr r4, r10, ip
  emit(0xe0040494);                      // mul r4, r4, r4
  emit(0xe1540009);
  emit(0x918aa00c);
  emit(0xe1b0c0a0 | 12);                 // movs ip, ip, lsr #1
  emit(bInsn(pc(), sqrtLoop, 0x1));
  emit(0xe1a0900a);
  emit(pop(0x0010));
  emit(0xe12fff1e);                      // bx lr

  ccCave[beqExit1Idx] = bInsn(CC_CAVE_ADDR + beqExit1Idx * 4, exitNoPopPc, 0x0);
  ccCave[beqExit2Idx] = bInsn(CC_CAVE_ADDR + beqExit2Idx * 4, exitNoPopPc, 0x0);
  ccCave[beqDoneIdx]  = bInsn(CC_CAVE_ADDR + beqDoneIdx  * 4, donePopPc,   0x0);
  const blInsn = fromIdx => {
    const fromPc = CC_CAVE_ADDR + fromIdx * 4;
    return (0xeb000000 | (((chanEvalPc - (fromPc + 8)) >> 2) & 0x00ffffff)) >>> 0;
  };
  ccCave[bl0] = blInsn(bl0);
  ccCave[bl1] = blInsn(bl1);
  ccCave[bl2] = blInsn(bl2);

  console.log(`CC cave: ${ccCave.length} words, ends @ ${hex(pc())} (limit ${hex(CC_DATA_ADDR)})`);
  if (pc() > CC_DATA_ADDR) throw new Error("CC cave overflowed into CC_DATA_ADDR!");
}
const bCcToCave = bInsn(0x2417f0, CC_CAVE_ADDR, 0xe);

// --- 5. Dynamic Quality-Based GOP Cave @ 0x245dc0 (hooked from 0x13f2d4) ---
// Reads EncodeWidth ([pRes + 4]) AND VideoQuality (0x01ef7680: 0=High, 1=Med, 2=Low):
//   EncodeWidth < 1920 (Standby VF) -> GopN = 8  (Short-GOP HEVC)
//   VideoQuality == 0 (High/ALL-I)  -> GopN = 1  (All-I!)
//   VideoQuality == 1 (Med/GOP)     -> GopN = 8  (Short-GOP!)
//   VideoQuality == 2 (Low/Lite)    -> GopN = 24 (Long-GOP Lite!)
const gopCave = [];
{
  const emit = w => gopCave.push(w >>> 0);
  const pc = () => GOP_CAVE_ADDR + gopCave.length * 4;
  emit(0xe51b0160);                      // ldr   r0, [fp, #-0x160]
  emit(0xe1d000b4);                      // ldrh  r0, [r0, #4]      (EncodeWidth)
  emit(0xe3500d1e);                      // cmp   r0, #0x0780       (1920)
  emit(0x33a01008);                      // movlo r1, #8            (Standby VF < 1920)
  const bloStoreIdx = gopCave.length; emit(0); // blo store_gop
  emit(movw(0, 0x7680));                 // r0 = 0x01ef7680 (&VideoQuality)
  emit(movt(0, 0x01ef));
  emit(ldrImm(0, 0, 0));                 // r0 = VideoQuality (0=High, 1=Med, 2=Low)
  emit(0xe3a01018);                      // mov   r1, #24           (default Low/Lite -> N=24)
  emit(cmpImm(0, 1));
  emit(0x03a01008);                      // moveq r1, #8            (Med/GOP -> Short-GOP N=8!)
  emit(cmpImm(0, 0));
  emit(0x03a01001);                      // moveq r1, #1            (High/ALL-I -> N=1!)
  const storePc = pc();
  gopCave[bloStoreIdx] = bInsn(GOP_CAVE_ADDR + bloStoreIdx * 4, storePc, 0x3); // blo
  emit(0xe1c310b0);                      // strh  r1, [r3, #0]      (store GopN)
  emit(bInsn(pc(), 0x13f2d8, 0xe));      // b 0x13f2d8
  console.log(`GOP cave: ${gopCave.length} words, ends @ ${hex(pc())} (limit ${hex(HLG_LUT_ADDR)})`);
  if (pc() > HLG_LUT_ADDR) throw new Error("GOP cave overflow!");
}
const bGopToCave = bInsn(0x13f2d4, GOP_CAVE_ADDR, 0xe);

// --- 6. Highlight Chroma Roll-Off Cave @ 0x246000 (hooked from 0x241ae0) ---
// Only runs Apple Log idx 76..89 taper when isHLG == 0 (Flat); HLG keeps stock 104..127 curve!
const csCave = [];
{
  const emit = w => csCave.push(w >>> 0);
  const pc = () => CS_CAVE_ADDR + csCave.length * 4;
  emit(movw(3, MODE_FLAG_ADDR & 0xffff)); // r3 = 0x245db4 (&isHLG)
  emit(movt(3, MODE_FLAG_ADDR >>> 16));
  emit(ldrImm(3, 3, 0));                  // r3 = isHLG
  emit(cmpImm(3, 0));
  emit(bInsn(pc(), 0x241af4, 0x1));       // bne 0x241af4 (if HLG, skip Apple Log taper!)
  emit(0xe92d000f);                       // push {r0, r1, r2, r3}
  emit(0xe3a01001);                       // mov  r1, #1
  emit(0xe5841000);                       // str  r1, [r4, #0]       (enable = 1)
  emit(0xe5942130);                       // ldr  r2, [r4, #0x130]   (gain_curve[75], runtime unity)
  emit(0xe1a00222);                       // mov  r0, r2, lsr #4     (step & floor = base / 16)
  emit(0xe2843f4d);                       // add  r3, r4, #0x134     (&gain_curve[76])
  emit(0xe3a0100e);                       // mov  r1, #14            (idx 76..89)
  const loop1Pc = pc();
  emit(0xe0422000);                       // sub  r2, r2, r0
  emit(0xe4832004);                       // str  r2, [r3], #4
  emit(0xe2511001);                       // subs r1, r1, #1
  emit(bInsn(pc(), loop1Pc, 0x1));        // bne  loop1
  emit(0xe3a01026);                       // mov  r1, #38            (idx 90..127)
  const loop2Pc = pc();
  emit(0xe4830004);                       // str  r0, [r3], #4
  emit(0xe2511001);                       // subs r1, r1, #1
  emit(bInsn(pc(), loop2Pc, 0x1));        // bne  loop2
  emit(0xe8bd000f);                       // pop  {r0, r1, r2, r3}
  emit(bInsn(pc(), 0x241af4, 0xe));       // b    0x241af4
  console.log(`ChromaScale cave: ${csCave.length} words, ends @ ${hex(pc())} (limit 0x246474)`);
  if (pc() > 0x246474) throw new Error("ChromaScale cave overflow!");
}
const bCsToCave = bInsn(0x241ae0, CS_CAVE_ADDR, 0xe);

// --- 6b. Double-Tap LCD 1:1 Focus Punch-In Cave @ 0x246060 (hooked at 0x52e8c) ---
// Toggles AmbaDSP_ImgSetDzoomInfo (0x251ae8) between 4x (0x00040000) and 1x (0x00010000)!
const dzoomCave = [];
{
  const emit = w => dzoomCave.push(w >>> 0);
  const pc = () => DZOOM_CAVE_ADDR + dzoomCave.length * 4;
  emit(0xe92d401f);                        // push {r0-r4, lr}
  emit(0xe24dd020);                        // sub  sp, sp, #32  (16B pMode @ sp+0, 16B pDzoom @ sp+16)
  emit(movw(4, DZOOM_FLAG_ADDR & 0xffff)); // r4 = 0x24605c
  emit(movt(4, DZOOM_FLAG_ADDR >>> 16));
  emit(ldrImm(2, 4, 0));                   // r2 = flag (0 or 1)
  emit(0xe2222001);                        // eor  r2, r2, #1   (toggle!)
  emit(strImm(2, 4, 0));                   // save flag
  emit(0xe3520000);                        // cmp  r2, #0
  emit(0x03a03801);                        // moveq r3, #0x00010000 (1x wide)
  emit(0x13a03804);                        // movne r3, #0x00040000 (4x 1:1 focus!)
  emit(0xe3a02000);                        // mov  r2, #0
  // pMode = {0, 0, 0, 0} @ sp+0..sp+12
  emit(0xe58d2000);                        // str  r2, [sp, #0]
  emit(0xe58d2004);                        // str  r2, [sp, #4]
  emit(0xe58d2008);                        // str  r2, [sp, #8]
  emit(0xe58d200c);                        // str  r2, [sp, #12]
  // pDzoomInfo = {ZoomX, ZoomY, 0, 0} @ sp+16..sp+28
  emit(0xe58d3010);                        // str  r3, [sp, #16] (ZoomX)
  emit(0xe58d3014);                        // str  r3, [sp, #20] (ZoomY)
  emit(0xe58d2018);                        // str  r2, [sp, #24] (ShiftX = 0)
  emit(0xe58d201c);                        // str  r2, [sp, #28] (ShiftY = 0)
  emit(0xe1a0000d);                        // mov  r0, sp        (pMode)
  emit(0xe28d1010);                        // add  r1, sp, #16   (pDzoomInfo)
  // BL 0x251ae8 (AmbaDSP_ImgSetDzoomInfo)
  emit((0xeb000000 | (((0x251ae8 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
  // Apply dzoom to liveview immediately: mov r0, #0; BL 0x140ec0
  emit(0xe3a00000);
  emit((0xeb000000 | (((0x140ec0 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
  emit(0xe28dd020);                        // add  sp, sp, #32
  emit(0xe8bd801f);                        // pop  {r0-r4, pc}
  console.log(`Dzoom cave: ${dzoomCave.length} words, ends @ ${hex(pc())} (limit 0x246474)`);
  if (pc() > 0x246474) throw new Error("Dzoom cave overflow!");
}
// Hook is_event_frequent "in 200ms, drop single click" @ 0x85674 (hardware double-tap detector!)
const blTouchToDzoom = (0xeb000000 | (((DZOOM_CAVE_ADDR - (0x85674 + 8)) >> 2) & 0x00ffffff)) >>> 0;
// Hook settings_set_video_sharpness @ 0xce264 so CineYi app & Joy-Con can toggle 1:1 focus zoom over Wi-Fi!
const blSharpToDzoom = (0xeb000000 | (((DZOOM_CAVE_ADDR - (0xce264 + 8)) >> 2) & 0x00ffffff)) >>> 0;

// --- 6c. Auto-Reset Dzoom to 1x on Record Start @ 0x2460d0 (hooked at 0x488dc) ---
// Wraps original BL 0x140760 (SetSecBitRate); if DZOOM_FLAG_ADDR != 0, calls dzoomCave to toggle back to 1x!
const dzoomResetCave = [];
{
  const emit = w => dzoomResetCave.push(w >>> 0);
  const pc = () => DZOOM_RST_ADDR + dzoomResetCave.length * 4;
  emit(0xe92d4010);                        // push {r4, lr}
  // Call original BL 0x140760 (SetSecBitRate)
  emit((0xeb000000 | (((0x140760 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
  emit(movw(4, DZOOM_FLAG_ADDR & 0xffff)); // r4 = 0x24605c
  emit(movt(4, DZOOM_FLAG_ADDR >>> 16));
  emit(ldrImm(4, 4, 0));                   // r4 = DZOOM_FLAG
  emit(0xe3540000);                        // cmp  r4, #0
  // If zoomed (flag != 0), BLNE dzoomCave (toggles flag 1->0 and resets to 1x!)
  emit((0x1b000000 | (((DZOOM_CAVE_ADDR - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0);
  emit(0xe8bd8010);                        // pop  {r4, pc}
  console.log(`DzoomReset cave: ${dzoomResetCave.length} words, ends @ ${hex(pc())} (limit 0x246474)`);
  if (pc() > 0x246474) throw new Error("DzoomReset cave overflow!");
}
const blRecToResetDzoom = (0xeb000000 | (((DZOOM_RST_ADDR - (0x488dc + 8)) >> 2) & 0x00ffffff)) >>> 0;

// --- 6d. Tele-Converter Cave @ 0x2460f8 (hooked at 0xc9398 settings_set_video_stamp) ---
// Cycles 1.0x (0x00010000) -> 1.5x (0x00018000) -> 2.0x (0x00020000) persistent in-sensor crop!
const teleCave = [];
{
  const emit = w => teleCave.push(w >>> 0);
  const pc = () => TELE_CAVE_ADDR + teleCave.length * 4;
  emit(0xe92d401f);                        // push {r0-r4, lr}
  emit(0xe24dd020);                        // sub  sp, sp, #32
  emit(movw(4, TELE_FLAG_ADDR & 0xffff));  // r4 = 0x2460f4
  emit(movt(4, TELE_FLAG_ADDR >>> 16));
  emit(ldrImm(2, 4, 0));                   // r2 = state (0, 1, 2)
  emit(0xe2822001);                        // add  r2, r2, #1
  emit(0xe3520003);                        // cmp  r2, #3
  emit(0x23a02000);                        // movhs r2, #0
  emit(strImm(2, 4, 0));                   // save new state
  emit(0xe3a03801);                        // mov  r3, #0x00010000 (1.0x)
  emit(0xe3520001);                        // cmp  r2, #1
  emit(0x03a03906);                        // moveq r3, #0x00018000 (1.5x = 6 << 14)
  emit(0xe3520002);                        // cmp  r2, #2
  emit(0x03a03802);                        // moveq r3, #0x00020000 (2.0x)
  emit(0xe3a02000);                        // mov  r2, #0
  emit(0xe58d2000); emit(0xe58d2004); emit(0xe58d2008); emit(0xe58d200c);
  emit(0xe58d3010); emit(0xe58d3014); emit(0xe58d2018); emit(0xe58d201c);
  emit(0xe1a0000d);                        // mov  r0, sp
  emit(0xe28d1010);                        // add  r1, sp, #16
  emit((0xeb000000 | (((0x251ae8 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0); // AmbaDSP_ImgSetDzoomInfo
  emit(0xe3a00000);
  emit((0xeb000000 | (((0x140ec0 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0); // LiveViewUpdate(0)
  emit(0xe28dd020);
  emit(0xe8bd801f);                        // pop  {r0-r4, pc}
  console.log(`Tele cave: ${teleCave.length} words, ends @ ${hex(pc())} (limit 0x246474)`);
  if (pc() > 0x246474) throw new Error("Tele cave overflow!");
}
const blStampToTele = (0xeb000000 | (((TELE_CAVE_ADDR - (0xc9398 + 8)) >> 2) & 0x00ffffff)) >>> 0;

// --- 6e. Internal LCD 1.33x Desqueeze Cave @ 0x246178 (hooked at 0x1073d8) ---
// If DESQ_FLAG == 1 and ChanID ([r0+0x10]) == 2 (LCD Dchan), forces AspectRatio ([r0+0]) = 0x1009 (16:9)!
const desqCave = [];
{
  const emit = w => desqCave.push(w >>> 0);
  const pc = () => DESQ_CAVE_ADDR + desqCave.length * 4;
  emit(0xe1a04000);                        // mov  r4, r0 (original instruction @ 0x1073d8)
  emit(movw(3, DESQ_FLAG_ADDR & 0xffff));  // r3 = 0x246174
  emit(movt(3, DESQ_FLAG_ADDR >>> 16));
  emit(ldrImm(3, 3, 0));                   // r3 = DESQ_FLAG
  emit(cmpImm(3, 0));
  emit(bInsn(pc(), 0x1073dc, 0x0));        // beq  0x1073dc (if 0, normal 4:3)
  emit(ldrImm(3, 0, 0x10));                // r3 = pParam->ChanID
  emit(cmpImm(3, 2));                      // 2 = DISP_CH_DCHAN (LCD)
  emit(bInsn(pc(), 0x1073dc, 0x1));        // bne  0x1073dc
  emit(movw(3, 0x1009));                   // 16:9 aspect ratio code -> full 640x360 width!
  emit(strImm(3, 0, 0));                   // pParam->AspectRatio = 0x1009
  emit(bInsn(pc(), 0x1073dc, 0xe));        // b    0x1073dc
  console.log(`LCD Desqueeze cave: ${desqCave.length} words, ends @ ${hex(pc())}`);
}
const bCalcToDesq = bInsn(0x1073d8, DESQ_CAVE_ADDR, 0xe);

// Toggle DESQ_FLAG on settings_set_image_rotate (@ 0xcab54)
const desqTogCave = [];
{
  const emit = w => desqTogCave.push(w >>> 0);
  const pc = () => DESQ_TOG_ADDR + desqTogCave.length * 4;
  emit(0xe92d400c);                        // push {r2, r3, lr}
  emit(movw(3, DESQ_FLAG_ADDR & 0xffff));  // r3 = 0x246174
  emit(movt(3, DESQ_FLAG_ADDR >>> 16));
  emit(ldrImm(2, 3, 0));
  emit(0xe2222001);                        // eor  r2, r2, #1 (toggle 0 <-> 1)
  emit(strImm(2, 3, 0));
  emit(0xe8bd800c);                        // pop  {r2, r3, pc}
  console.log(`LCD Desqueeze toggle: ${desqTogCave.length} words, ends @ ${hex(pc())} (limit 0x246474)`);
  if (pc() > 0x246474) throw new Error("Desq cave overflow!");
}
const blRotateToDesq = (0xeb000000 | (((DESQ_TOG_ADDR - (0xcab54 + 8)) >> 2) & 0x00ffffff)) >>> 0;

// --- 7. Assemble scripts/test18_cineyi_hlg_4k.ash ---
const lines = ["sleep 12"];

// 10-bit HEVC patches (0x13f2c4 stays stock; 0x13f2d4 hooks our 4K/2.7K GOP cave!)
lines.push("writel 0x002104a8 0xea00012a");
lines.push("writel 0x002102bc 0xe3833001");

// 1440P 4:3 24fps (ResID 22) -> 2.7K 4:3 Open-Gate (2720x2032)
lines.push("writel 0x00ac2cfc 0x07f00aa0");
lines.push("writel 0x00acb594 0x07f00aa0");

// HD Standby Live Viewfinder (ResID 73 4:3 -> 1280x960, ResID 71 16:9 -> 1280x720)
lines.push("writel 0x00ac31c4 0x03c00500"); // NTSC 4:3 24p VF -> 1280x960
lines.push("writel 0x00acba5c 0x03c00500"); // PAL  4:3 24p VF -> 1280x960
lines.push("writel 0x00ac3194 0x02d00500"); // NTSC 16:9 24p VF -> 1280x720
lines.push("writel 0x00acba2c 0x02d00500"); // PAL  16:9 24p VF -> 1280x720

// True Integer FPS across ALL resolutions (Tick 1001 -> 1000 = 0x3e8) + Full 4000x3008 & 2.7K 4:3 -> 24.000fps!
lines.push("writel 0x0072b150 0x00001577");
lines.push("writel 0x0072b160 0x000003e8");
lines.push("writel 0x0072b650 0x000029da");
lines.push("writel 0x0072b660 0x000003e8");
lines.push("writel 0x0072b6a0 0x00002c64");
lines.push("writel 0x0072b6b0 0x000003e8");
lines.push("writel 0x0072b6f0 0x00000f06");
lines.push("writel 0x0072b700 0x000003e8");
// ResID 6 (4000x3008 4:3) & ResID 14 (2720x2032 4:3): TimeScale 30000 -> 24000 (0x5dc0) for true 24.000fps!
for (const id of [6, 14]) {
  lines.push(`writel ${hex(0x00ac2aec + id * 0x18 + 12)} 0x00005dc0`); // NTSC TimeScale = 24000
  lines.push(`writel ${hex(0x00acb384 + id * 0x18 + 12)} 0x00005dc0`); // PAL  TimeScale = 24000
}
// Set Tick = 1000 (0x3e8) on all active video ResIDs (true 24/30/48/60/120/240.000fps!)
for (const id of [0, 1, 2, 3, 4, 6, 9, 10, 11, 12, 13, 14, 20, 21, 22, 23, 24, 26, 29, 30, 61, 62, 75, 76, 78]) {
  lines.push(`writel ${hex(0x00ac2aec + id * 0x18 + 8)} 0x000003e8`);
  lines.push(`writel ${hex(0x00acb384 + id * 0x18 + 8)} 0x000003e8`);
}

// Custom Bitrates per CSV: High (All-I) & Med (Long-GOP) = full Mbps, Low (Lite) = custom Lite Mbps
function floatHex(f) {
  const b = Buffer.alloc(4);
  b.writeFloatLE(f, 0);
  return hex(b.readUInt32LE(0));
}
const bitrateSpec = [
  // [ResIDs, highMedMbps, liteMbps]
  [[6],      190, 100], // 4000x3008 4:3 Full 24fps
  [[2, 3],   190, 100], // 4K 48p / 60p
  [[0, 1],   190,  90], // 4K 30p / 24p
  [[9, 12],  175,  90], // 2.7K 16:9 60p / 48p
  [[10, 11, 14], 175, 75], // 2.7K 16:9 30p/24p & 2.7K 4:3 24p
  [[20, 23], 100,  75], // 1440P 4:3 60p / 48p
  [[21],     100,  50], // 1440P 4:3 30p
  [[22],     175,  50], // 1440P 4:3 24p (remapped 2.7K OG 24p)
  [[75, 76], 190, 100], // 1080P 120p
  [[24, 26], 100,  50], // 1080P 60p
  [[61, 29, 30], 75, 50], // 1080P 48p / 30p
  [[62],     175,  50], // 1080P 24p
  [[78],     190,  90], // 720P 240p
];
for (const [ids, hm, lo] of bitrateSpec) {
  const hmHex = floatHex(hm);
  const loHex = floatHex(lo);
  for (const id of ids) {
    const base = 0x00ab9c84 + id * 0x30;
    lines.push(`writel ${hex(base + 0x00)} ${hmHex}`); // High (All-I)
    lines.push(`writel ${hex(base + 0x10)} ${hmHex}`); // Medium (Long-GOP)
    lines.push(`writel ${hex(base + 0x20)} ${loHex}`); // Low (Lite Long-GOP)
  }
}
// Standby HEVC VF Bitrates (ResID 70..73, High/Med/Low): 1.0 Mbps -> 6.0 Mbps (0x40c00000)
for (const a of [
  0x00aba9a4, 0x00aba9b4, 0x00aba9c4,
  0x00aba9d4, 0x00aba9e4, 0x00aba9f4,
  0x00abaa04, 0x00abaa14, 0x00abaa24,
  0x00abaa34, 0x00abaa44, 0x00abaa54
]) {
  lines.push(`writel ${hex(a)} 0x40c00000`);
}

// Per-Resolution GOP cave + hook (4K = Long-GOP N=12, 2.7K/1080p = All-I N=1)
gopCave.forEach((w, i) => lines.push(`writel ${hex(GOP_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x0013f2d4 ${hex(bGopToCave)}`);

// VideoMctf Chroma-Only TNR + ISO 1600+ Strong Chroma TNR cave @ 0x2461e0 (hooked @ 0x24574c)
const mctfHiCave = [];
{
  const emit = w => mctfHiCave.push(w >>> 0);
  const pc = () => MCTF_HI_ADDR + mctfHiCave.length * 4;
  emit(push(0x0003));                     // push {r0, r1}
  emit(ldrImm(0, 5, 0x20));               // r0 = stock ADJ y_temporal_alpha0 (low at high ISO!)
  // Force Luma TNR to 0% bypass (0xff on alpha0..3, 0 on y_strength_3d & 6 Luma enable flags)
  emit(0xe3a030ff);                       // mov r3, #0xff
  emit(0xe5853020); emit(0xe5853024); emit(0xe5853028); emit(0xe585302c);
  emit(0xe3a03000);                       // mov r3, #0
  emit(0xe5853174);                       // y_strength_3d = 0
  emit(0xe2854902);                       // add r4, r5, #0x8000
  emit(0xe5843198); emit(0xe58431bc); emit(0xe58432b8);
  emit(0xe5843324); emit(0xe5843390); emit(0xe58433b4);
  // If ADJ y_temporal_alpha0 <= 96 (ISO 1600+), halve Cb/Cr temporal_alpha0..3 for Strong Chroma TNR!
  emit(cmpImm(0, 96));
  const bhiDoneIdx = mctfHiCave.length; emit(0); // bhi done (ISO 100-800 -> stock Chroma TNR)
  for (const off of [0x40, 0x44, 0x48, 0x4c, 0x60, 0x64, 0x68, 0x6c]) {
    emit(ldrImm(1, 5, off));
    emit(0xe1a010a1);                     // mov r1, r1, lsr #1  (alpha /= 2 -> Strong Chroma TNR)
    emit(strImm(1, 5, off));
  }
  const donePc = pc();
  mctfHiCave[bhiDoneIdx] = bInsn(MCTF_HI_ADDR + bhiDoneIdx * 4, donePc, 0x8); // bhi
  emit(pop(0x0003));                      // pop {r0, r1}
  emit(bInsn(pc(), 0x245760, 0xe));       // b 0x245760
  console.log(`MCTF Chroma-TNR cave: ${mctfHiCave.length} words, ends @ ${hex(pc())} (limit ${hex(ISO_PARSE_ADDR)})`);
  if (pc() > ISO_PARSE_ADDR) throw new Error("MCTF cave overflow!");
}
mctfHiCave.forEach((w, i) => lines.push(`writel ${hex(MCTF_HI_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x0024574c ${hex(bInsn(0x24574c, MCTF_HI_ADDR, 0xe))}`);

// Unlock ISO 100..6400 in iq_video_iso parser (@ 0xc4cb4)
const isoParseCave = [];
{
  const emit = w => isoParseCave.push(w >>> 0);
  const pc = () => ISO_PARSE_ADDR + isoParseCave.length * 4;
  emit(movImm(2, 0));                     // r2 = acc = 0
  emit(0xe1a01006);                       // mov r1, r6 (char *str)
  const loopPc = pc();
  emit(0xe4d10001);                       // ldrb r0, [r1], #1
  emit(cmpImm(0, 0));
  const beqCheckIdx = isoParseCave.length; emit(0);
  emit(subImm(0, 0, 0x30));               // r0 -= '0'
  emit(cmpImm(0, 9));
  const bhiFail1Idx = isoParseCave.length; emit(0);
  emit(movImm(3, 10));
  emit(0xe0020392);                       // mul r2, r2, r3
  emit(0xe0822000);                       // add r2, r2, r0
  emit(bInsn(pc(), loopPc, 0xe));         // b loop
  const checkPc = pc();
  isoParseCave[beqCheckIdx] = bInsn(ISO_PARSE_ADDR + beqCheckIdx * 4, checkPc, 0x0);
  emit(cmpImm(2, 100));                   // min ISO 100 (0 dB native IMX377 floor)
  const bloFail2Idx = isoParseCave.length; emit(0);
  emit(movw(3, 12800));
  emit(0xe1520003);                       // cmp r2, r3 (max Extended ISO 12800)
  const bhiFail3Idx = isoParseCave.length; emit(0);
  emit(ldrImm(3, 4, 0));                  // r3 = [0x1b94374]
  emit(0xe2833e13);                       // add r3, r3, #0x130
  emit(0xe1c320b0);                       // strh r2, [r3]
  emit(bInsn(pc(), 0xc4c8c, 0xe));        // b 0xc4c8c (apply ISO!)
  const failPc = pc();
  isoParseCave[bhiFail1Idx] = bInsn(ISO_PARSE_ADDR + bhiFail1Idx * 4, failPc, 0x8);
  isoParseCave[bloFail2Idx] = bInsn(ISO_PARSE_ADDR + bloFail2Idx * 4, failPc, 0x3);
  isoParseCave[bhiFail3Idx] = bInsn(ISO_PARSE_ADDR + bhiFail3Idx * 4, failPc, 0x8);
  emit(0xe3e00000);                       // mvn r0, #0 (-1 invalid)
  emit(0xe89da8f0);                       // ldmfd sp!, {r4-r7, fp, pc}
  console.log(`ISO Parse cave: ${isoParseCave.length} words, ends @ ${hex(pc())} (limit ${hex(ISO_FIX_ADDR)})`);
  if (pc() > ISO_FIX_ADDR) throw new Error("ISO Parse cave overflow!");
}
isoParseCave.forEach((w, i) => lines.push(`writel ${hex(ISO_PARSE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x000c4cb4 ${hex(bInsn(0xc4cb4, ISO_PARSE_ADDR, 0xe))}`);

// True Fixed ISO lock (calls rec_connected_cam_fix_video_iso(1) @ 0x3ee94 after manual ISO set)
const isoFixCave = [];
{
  const emit = w => isoFixCave.push(w >>> 0);
  const pc = () => ISO_FIX_ADDR + isoFixCave.length * 4;
  emit(movw(3, 0x4378));
  emit(movt(3, 0x01b9));
  emit(movImm(2, 1));
  emit(0xe5c32205);                       // strb r2, [r3, #0x205] (manual ISO active)
  emit(movImm(0, 1));                     // r0 = 1 (fix ISO!)
  emit((0xeb000000 | (((0x3ee94 - (pc() + 8)) >> 2) & 0x00ffffff)) >>> 0); // bl 0x3ee94
  emit(bInsn(pc(), 0x49668, 0xe));        // b 0x49668 (return)
  console.log(`ISO Fix cave: ${isoFixCave.length} words, ends @ ${hex(pc())} (limit 0x246474)`);
  if (pc() > 0x246474) throw new Error("ISO Fix cave overflow!");
}
isoFixCave.forEach((w, i) => lines.push(`writel ${hex(ISO_FIX_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x000496c4 ${hex(bInsn(0x496c4, ISO_FIX_ADDR, 0xe))}`);
lines.push(`writel 0x000496dc ${hex(bInsn(0x496dc, ISO_FIX_ADDR, 0xe))}`);
// Allow >= 6400 (including Extended ISO 12800) to use 6400 (36 dB) analog table in rec_connected_cam_set_video_iso
lines.push("writel 0x000495e8 0x2a000044"); // beq 0x49700 -> bhs 0x49700

// Clean Dgain lock + Extended ISO 12800 (+1 stop 12-bit ISP push) @ 0x246320 (hooked @ 0x3ef68)
const dgainCave = [];
{
  const emit = w => dgainCave.push(w >>> 0);
  const pc = () => DGAIN_CAVE_ADDR + dgainCave.length * 4;
  // On entry: ip = iso (100..12800), s15 = (float)iso, s14 = 100.0f
  emit(movw(0, 6400));
  emit(0xe15c0000);                       // cmp ip, #6400
  emit(0x93a00a01);                       // movls r0, #0x1000 (4096 = 1.0x = 0 dB Dgain)
  emit(0x83a00a02);                       // movhi r0, #0x2000 (8192 = 2.0x = +1 stop Dgain for 12800!)
  emit(0xe50b0024);                       // str r0, [fp, #-0x24] (set Dgain!)
  const blsNormIdx = dgainCave.length; emit(0); // bls norm_div
  // Extended ISO 12800: clamp analog AgcGain to 64.0f (6400) since Dgain provides +1 stop!
  emit(movw(0, 6400));
  emit(0xee070a90);                       // vmov s15, r0
  emit(0xeef87a67);                       // vcvt.f32.s32 s15, s15
  const normPc = pc();
  dgainCave[blsNormIdx] = bInsn(DGAIN_CAVE_ADDR + blsNormIdx * 4, normPc, 0x9); // bls
  emit(0xeec77a87);                       // vdiv.f32 s15, s15, s14 (AgcGain = iso / 100.0f)
  emit(0xed4b7a0a);                       // vstr s15, [fp, #-0x28] (store AgcGain)
  emit(movw(0, 0x0a50));                  // restore r0 = 0xa50 (clobbered above)
  emit(bInsn(pc(), 0x3ef70, 0xe));        // b 0x3ef70 (bl 0x3a9c74)
  console.log(`Dgain/ExtISO cave: ${dgainCave.length} words, ends @ ${hex(pc())} (limit 0x246474)`);
  if (pc() > 0x246474) throw new Error("Dgain cave overflow!");
}
dgainCave.forEach((w, i) => lines.push(`writel ${hex(DGAIN_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x0003ef68 ${hex(bInsn(0x3ef68, DGAIN_CAVE_ADDR, 0xe))}`);

// Spatial NR & Sharpening disables (race-safe order)
for (const [addr, reg] of [
  [0x241d8c, 4], [0x242914, 5], [0x241c24, 4], [0x2422e4, 5], [0x244104, 4],
  [0x24360c, 4], [0x244488, 4], [0x242d7c, 4], [0x242fbc, 5], [0x244f80, 4]
]) {
  const strb = (0xe5c03000 | (reg << 16)) >>> 0;
  lines.push(`writel ${hex(addr + 0x10)} 0xe1a00000`);
  lines.push(`writel ${hex(addr + 0x0c)} 0xe1a00000`);
  lines.push(`writel ${hex(addr + 0x08)} 0xe1a00000`);
  lines.push(`writel ${hex(addr + 0x00)} 0xe3a03000`);
  lines.push(`writel ${hex(addr + 0x04)} ${hex(strb)}`);
}

// Dual ToneCurve LUTs (Apple Log + HLG) + cave + hook
appleLogLut.u32.forEach((w, i) => lines.push(`writel ${hex(LOG_LUT_ADDR + i * 4)} ${hex(w)}`));
hlgLut.u32.forEach((w, i) => lines.push(`writel ${hex(HLG_LUT_ADDR + i * 4)} ${hex(w)}`));
toneCave.forEach((w, i) => lines.push(`writel ${hex(TONE_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x002415ec ${hex(bToneToCave)}`);

// BT.2020 Full-Range RGB->YUV Matrix cave + hook
yuvCave.forEach((w, i) => lines.push(`writel ${hex(YUV_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x00241928 ${hex(bYuvToCave)}`);

// IMX377 -> Rec.2020 3D CC LUT data + cave + hook
ccData.forEach((w, i) => lines.push(`writel ${hex(CC_DATA_ADDR + i * 4)} ${hex(w)}`));
ccCave.forEach((w, i) => lines.push(`writel ${hex(CC_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x002417f0 ${hex(bCcToCave)}`);

// Highlight Chroma Roll-Off cave + hook (Apple Log only)
csCave.forEach((w, i) => lines.push(`writel ${hex(CS_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x00241ae0 ${hex(bCsToCave)}`);

// Double-tap LCD -> 4x (1:1) / 1x Hardware Focus Punch-In cave + hook @ 0x85674 & Wi-Fi trigger @ 0xce264
lines.push(`writel ${hex(DZOOM_FLAG_ADDR)} 0x00000000`);
dzoomCave.forEach((w, i) => lines.push(`writel ${hex(DZOOM_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x00085674 ${hex(blTouchToDzoom)}`);
lines.push(`writel 0x000ce264 ${hex(blSharpToDzoom)}`);
// Auto-reset 4x -> 1x when starting recording (wraps 0x488dc BL 0x140760)
dzoomResetCave.forEach((w, i) => lines.push(`writel ${hex(DZOOM_RST_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x000488dc ${hex(blRecToResetDzoom)}`);
// Tele-Converter (1.0x / 1.5x / 2.0x) cave + hook @ 0xc9398 (settings_set_video_stamp)
lines.push(`writel ${hex(TELE_FLAG_ADDR)} 0x00000000`);
teleCave.forEach((w, i) => lines.push(`writel ${hex(TELE_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x000c9398 ${hex(blStampToTele)}`);
// Internal LCD 1.33x Desqueeze cave (@ 0x1073d8) + Video Rotate toggle (@ 0xcab54)
lines.push(`writel ${hex(DESQ_FLAG_ADDR)} 0x00000000`);
desqCave.forEach((w, i) => lines.push(`writel ${hex(DESQ_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x001073d8 ${hex(bCalcToDesq)}`);
desqTogCave.forEach((w, i) => lines.push(`writel ${hex(DESQ_TOG_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x000cab54 ${hex(blRotateToDesq)}`);

// Ensure USB mode is MSC
lines.push("t app test chg_usbmode msc");

// Secondary H.264 Wi-Fi Preview: 960x720 (4:3) @ 3.5 Mbps All-I (N=1, IDR=1) - hardware-verified stable!
lines.push("writel 0x00aa8874 0x00000001");
lines.push("writel 0x00aa8890 0x00000001");
lines.push("writel 0x000488d4 0xe30607e0");
lines.push("writel 0x000488d8 0xe3400035");
lines.push("writel 0x0004c590 0xe30607e0");
lines.push("writel 0x0004c594 0xe3400035");
lines.push("writel 0x00aa8850 0x003567e0");
lines.push("writel 0x00143880 0xe3a02d0f");
lines.push("writel 0x00143884 0xe3a03e2d");
lines.push("writel 0x00143888 0xeafffe0a");

// 320 kbps 48 kHz Stereo AAC-LC Audio + Audio EQ Bypass
lines.push("writel 0x00a972b0 0x0004e200");
lines.push("writel 0x00a972cc 0x0004e200");
lines.push("writel 0x001b8c08 0xe3a00000");
lines.push("writel 0x001b8c0c 0xe12fff1e");

// ALC5633 Pre-ADC Analog Audio: Disable Hardware ALC/AGC (0xe400/0xe800 -> 0xa000)
// and set clean fixed pre-ADC Analog PGA (reg 0x12: 0x11 -> 0x0e, zero pumping & safe headroom)
lines.push("writel 0x00498868 0xe3a02a0a");
lines.push("writel 0x00498a58 0xe3a02a0a");
lines.push("writel 0x00498aa8 0xe3a02a0a");
lines.push("writel 0x00498840 0xe3a0200e");
lines.push("writel 0x00498a30 0xe3a0200e");
lines.push("writel 0x00498a88 0xe3a0200e");

// 10-bit DSP + H.265 + Dual Stream commands
lines.push("t dsp cfg vdointc2y10bit 1");
lines.push("t dsp cfg vdoextc2y10bit 1");
lines.push("t dsp cfg vdomctf10bit 1");
lines.push("t dsp cfg vdostrm10bit 1");
lines.push("t app test record dual 1");
lines.push("t app test record duals 1");
lines.push("t app test record enctype 0 1");

const outPath = "/config/workspace/yi4kplus-mod/scripts/test18_cineyi_hlg_4k.ash";
const betaPath = "/config/workspace/yi4kplus-mod/scripts/cineyi_beta.ash";
const assetBetaPath = "/config/workspace/yi4kplus-mod/android/app/src/main/assets/cineyi_beta.ash";
const content = lines.join("\n") + "\n";
fs.writeFileSync(outPath, content, "utf8");
fs.writeFileSync(betaPath, content, "utf8");
fs.writeFileSync(assetBetaPath, content, "utf8");
console.log(`Wrote ${outPath} & ${betaPath} (${lines.length} commands)`);
