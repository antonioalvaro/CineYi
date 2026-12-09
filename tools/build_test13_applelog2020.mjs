import fs from "fs";

// ============================================================================
// Yi 4K+ (Z18V13L_1.4.14) Test #13 Builder:
//   - True 10-bit HEVC Main 10 + All-I (M=1, N=1) + 190 Mbps
//   - Zero Spatial NR + Zero Digital Sharpening + Chroma-Only TNR (ADJ ON)
//   - True IMX377 (DNG ColorMatrix2) -> Linear Rec.2020 16x16x16 3D CC LUT
//   - Official Apple Log 12-bit Tone Curve (R_max = 1.0, 0 EV = 48.3% IRE)
//   - BT.2020 NCL Full-Range RGB -> YUV Matrix
//   - Plus matching DaVinci Resolve 33x33x33 .cube LUT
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

// --- 1. Official Apple Log Tone Curve (256 x uint16, 12-bit 0..4095) ---
// Apple Log White Paper (Sept 2023):
//   R_0 = -0.05641088, R_t = 0.01, c = 47.28711236
//   beta = 0.00964052, gamma = 0.08550479, delta = 0.69336945
//   P = c * (R - R_0)^2                     for R_0 <= R < R_t
//   P = gamma * log2(R + beta) + delta      for R >= R_t
function appleLog(R) {
  const R0 = -0.05641088, Rt = 0.01, c = 47.28711236;
  const beta = 0.00964052, gamma = 0.08550479, delta = 0.69336945;
  if (R < R0) return 0;
  if (R < Rt) return c * (R - R0) * (R - R0);
  return gamma * Math.log2(R + beta) + delta;
}
function appleLogInv(P) {
  const R0 = -0.05641088, Rt = 0.01, c = 47.28711236;
  const beta = 0.00964052, gamma = 0.08550479, delta = 0.69336945;
  const Pt = c * (Rt - R0) * (Rt - R0);
  if (P <= 0) return R0;
  if (P < Pt) return Math.sqrt(P / c) + R0;
  return Math.pow(2, (P - delta) / gamma) - beta;
}

const R_MAX = 1.0; // 18% grey at x_lin=0.18 -> P=0.483 (48.3% IRE), matches Yi AE 0 EV + Resolve Apple Log CST 1:1!
const toneCurveU16 = [];
for (let i = 0; i < 256; i++) {
  const x_lin = Math.pow(i / 255, 2.2);
  const P = appleLog(x_lin * R_MAX);
  toneCurveU16.push(Math.max(0, Math.min(4095, Math.round(P * 4095))));
}
console.log("Apple Log ToneCurve check:");
for (const i of [0, 8, 32, 64, 117, 128, 192, 255]) {
  const x_lin = Math.pow(i / 255, 2.2);
  console.log(`  idx=${String(i).padStart(3)} x_lin=${x_lin.toFixed(4)} -> ${toneCurveU16[i]} (${(toneCurveU16[i]/4095*100).toFixed(1)}% IRE)`);
}

// Pack 256 uint16 into 128 uint32 words (stored at 0x245a00..0x245bff)
const TONE_LUT_ADDR = 0x245a00;
const toneCurveU32 = [];
for (let i = 0; i < 256; i += 2) {
  toneCurveU32.push(((toneCurveU16[i + 1] << 16) | toneCurveU16[i]) >>> 0);
}

// --- 2. ToneCurve Hook Cave @ 0x245980 (branched from 0x2415ec in AmbaDSP_ImgSetToneCurve) ---
// At 0x2415ec: r4 = pToneCurve (0x600 bytes: R[256], G[256], B[256]), r6 = pMode.
// Scratch regs we save/restore: r0, r1, r2, r3
const TONE_CAVE_ADDR = 0x245980;
const toneCave = [];
{
  const emit = w => toneCave.push(w >>> 0);
  emit(push(0x000f));                    // push {r0, r1, r2, r3}
  emit(movw(0, TONE_LUT_ADDR & 0xffff)); // r0 = 0x245a00 (src)
  emit(movt(0, TONE_LUT_ADDR >>> 16));
  emit(movImm(1, 0));                    // r1 = 0 (byte offset 0..508)
  // loop @ TONE_CAVE_ADDR + 16:
  const loopPc = TONE_CAVE_ADDR + toneCave.length * 4;
  emit(0xe7902001);                      // ldr r2, [r0, r1]
  emit(0xe7842001);                      // str r2, [r4, r1]        (curve_red)
  emit(0xe2843b02);                      // add r3, r4, #0x200 ... wait: #0x200 = imm8=2, rot=11 (2 ror 22 = 0x200? Let us check!)
  // Actually cleaner: add r3, r4, r1; str r2, [r3, #0x200]; str r2, [r3, #0x400]!
  toneCave.pop();
  emit(0xe0843001);                      // add r3, r4, r1
  emit(strImm(2, 3, 0x200));             // str r2, [r3, #0x200]    (curve_green)
  emit(strImm(2, 3, 0x400));             // str r2, [r3, #0x400]    (curve_blue)
  emit(addImm(1, 1, 4));                 // add r1, r1, #4
  emit(0xe3510b02);                      // cmp r1, #0x200 (rot=12 -> 0x200? Let us check: rot=12 is ror 24 = <<8! 2 << 8 = 0x200! rot=12 -> 0xc02!)
  toneCave.pop();
  emit(0xe3510c02);                      // cmp r1, #0x200 (2 ror 24 = 0x200)
  const bnePc = TONE_CAVE_ADDR + toneCave.length * 4;
  emit(bInsn(bnePc, loopPc, 0x1));       // bne loop
  emit(pop(0x000f));                     // pop {r0, r1, r2, r3}
  const backPc = TONE_CAVE_ADDR + toneCave.length * 4;
  emit(bInsn(backPc, 0x241600, 0xe));    // b 0x241600
}
const bToneToCave = bInsn(0x2415ec, TONE_CAVE_ADDR, 0xe);

// --- 3. RgbToYuvMatrix BT.2020 Full-Range Hook Cave @ 0x241960 (branched from 0x241928) ---
// At 0x241928: r4 = pRgbToYuvMatrix (int32[9] m11..m33 at +0x00..+0x20, offsets at +0x24..+0x2c)
// BT.2020 NCL Full-Range Q10:
//   m11=269, m12=694, m13=61
//   m21=-143, m22=-369, m23=512
//   m31=512, m32=-471, m33=-41
const YUV_CAVE_ADDR = 0x241960;
const yuvCoeffs = [269, 694, 61, -143, -369, 512, 512, -471, -41];
const yuvCave = [];
{
  const emit = w => yuvCave.push(w >>> 0);
  // Load each coeff via movw (sign-extended with movt 0xffff if negative) and str [r4, #off]
  for (let i = 0; i < 9; i++) {
    const v = yuvCoeffs[i];
    if (v >= 0) {
      emit(movw(3, v & 0xffff));
    } else {
      const u = v >>> 0;
      emit(movw(3, u & 0xffff));
      emit(movt(3, (u >>> 16) & 0xffff));
    }
    emit(strImm(3, 4, i * 4));
  }
  const backPc = YUV_CAVE_ADDR + yuvCave.length * 4;
  emit(bInsn(backPc, 0x24193c, 0xe));    // b 0x24193c
}
const bYuvToCave = bInsn(0x241928, YUV_CAVE_ADDR, 0xe);

// --- 4. ColorCorrection IMX377 -> Rec.2020 3D LUT Generator Cave @ 0x245c00 ---
// Branched from 0x2417f0 in AmbaDSP_ImgSetColorCorrection:
//   r5 = pColorCorr: [r5+4]=MatrixThreeDTableUpdate, [r5+12]=pCcThreeD
//   If Update==0 or pCcThreeD==0 -> b 0x241804
//   Check marker at pCcThreeD[128 + (8*256+8*16+8)*4] (= pCcThreeD + 0x22a0) == 0x22188621
//   If already patched -> b 0x241804
//   Otherwise generate all 4096 nodes (r=0..15, g=0..15, b=0..15) in pCcThreeD + 128!
//
// Register allocation inside loop (push {r0-r10, lr}):
//   r0 = pOut (starts at pCcThreeD + 128, post-incremented by 4)
//   r1 = r (0..15), r2 = g (0..15), r3 = b (0..15)
//   r4 = r*r (0..225), r5 = g*g (0..225), r6 = b*b (0..225)
//   r7 = packed word accumulator
//   r8, r9, r10, r12(ip), lr = scratch for channel math & isqrt10
const CC_CAVE_ADDR = 0x245c00;
const CC_DATA_ADDR = 0x245d80; // 9 matrix int32 coeffs + constants
// Exact IMX377(WB) -> Linear Rec.2020 Q10 matrix (rows sum to 1024):
//   R:  978,   89,  -43
//   G:  100, 1151, -227
//   B:   69, -183, 1138
const ccData = [
  978, 89, -43,
  100, 1151, -227,
  69, -183, 1138,
  4652,      // [9]  scale factor: (v * 4652) >> 10
  1046529,   // [10] max squared (1023^2)
  0x22188621 // [11] marker at node (8,8,8)
].map(v => v >>> 0);

// Subroutine isqrt10_chan: computes 10-bit sqrt of ((m0*r4 + m1*r5 + m2*r6) * 4652) >> 10
// Input: r8 = ptr to [m0, m1, m2], r4=r^2, r5=g^2, r6=b^2
// Output: r9 = 0..1023 (clobbers r9, r10, r12)
const ccCave = [];
{
  const emit = w => ccCave.push(w >>> 0);
  const pc = () => CC_CAVE_ADDR + ccCave.length * 4;

  // Quick check before push:
  emit(ldrImm(3, 5, 4));                 // ldr r3, [r5, #4] (MatrixThreeDTableUpdate)
  emit(cmpImm(3, 0));
  const beqExit1Idx = ccCave.length; emit(0); // beq exit_no_pop
  emit(ldrImm(3, 5, 12));                // ldr r3, [r5, #12] (pCcThreeD)
  emit(cmpImm(3, 0));
  const beqExit2Idx = ccCave.length; emit(0); // beq exit_no_pop

  emit(push(0x47ff));                    // push {r0-r10, lr}
  emit(movw(8, CC_DATA_ADDR & 0xffff));  // r8 = CC_DATA_ADDR
  emit(movt(8, CC_DATA_ADDR >>> 16));

  // Check marker at pCcThreeD + 0x22a0 (node 8,8,8):
  emit(movw(9, 0x22a0));
  emit(0xe793a009);                      // ldr r10, [r3, r9]
  emit(ldrImm(9, 8, 44));                // ldr r9, [r8, #44] (0x22188621)
  emit(0xe15a0009);                      // cmp r10, r9
  const beqDoneIdx = ccCave.length; emit(0); // beq done_pop

  emit(addImm(0, 3, 128));               // r0 = pCcThreeD + 128
  emit(movImm(1, 0));                    // r1 = 0 (r)
  const loopR = pc();
  emit(0xe0040191);                      // mul r4, r1, r1  (Rd=r4, Rm=r1, Rs=r1)
  emit(movImm(2, 0));                    // r2 = 0 (g)
  const loopG = pc();
  emit(0xe0050292);                      // mul r5, r2, r2
  emit(movImm(3, 0));                    // r3 = 0 (b)
  const loopB = pc();
  emit(0xe0060393);                      // mul r6, r3, r3

  // Compute R channel (row 0 @ r8+0) -> r7
  const blRIdx = ccCave.length; emit(0); // bl chan_eval (row offset in r9=0)
  // Wait: pass row offset in r9 before BL!
  ccCave.pop();
  emit(movImm(9, 0));
  const bl0 = ccCave.length; emit(0);    // bl chan_eval -> result in r9 (0..1023)
  emit(0xe1a07009);                      // mov r7, r9

  // Compute G channel (row 1 @ r8+12) -> r7 |= r9 << 10
  emit(movImm(9, 12));
  const bl1 = ccCave.length; emit(0);
  emit(0xe1877509);                      // orr r7, r7, r9, lsl #10

  // Compute B channel (row 2 @ r8+24) -> r7 |= r9 << 20
  emit(movImm(9, 24));
  const bl2 = ccCave.length; emit(0);
  emit(0xe1877a09);                      // orr r7, r7, r9, lsl #20

  emit(strPost(7, 0, 4));                // str r7, [r0], #4

  emit(addImm(3, 3, 1));                 // b++
  emit(cmpImm(3, 16));
  emit(bInsn(pc(), loopB, 0x1));         // bne loopB

  emit(addImm(2, 2, 1));                 // g++
  emit(cmpImm(2, 16));
  emit(bInsn(pc(), loopG, 0x1));         // bne loopG

  emit(addImm(1, 1, 1));                 // r++
  emit(cmpImm(1, 16));
  emit(bInsn(pc(), loopR, 0x1));         // bne loopR

  const donePopPc = pc();
  emit(pop(0x47ff));                     // pop {r0-r10, lr}
  const exitNoPopPc = pc();
  emit(bInsn(pc(), 0x241804, 0xe));      // b 0x241804

  // --- chan_eval subroutine ---
  // In: r8 = CC_DATA_ADDR, r9 = rowByteOff (0, 12, or 24), r4=r^2, r5=g^2, r6=b^2
  // Out: r9 = 0..1023; clobbers r10, ip(r12)
  const chanEvalPc = pc();
  emit(0xe088a009);                      // add r10, r8, r9  (ptr to row)
  emit(ldrImm(12, 10, 0));               // ldr ip, [r10, #0]  (m0)
  emit(0xe009049c);                      // mul r9, ip, r4     (r9 = m0 * r^2)
  emit(ldrImm(12, 10, 4));               // ldr ip, [r10, #4]  (m1)
  emit(0xe029959c);                      // mla r9, ip, r5, r9 (r9 += m1 * g^2)
  emit(ldrImm(12, 10, 8));               // ldr ip, [r10, #8]  (m2)
  emit(0xe029969c);                      // mla r9, ip, r6, r9 (r9 += m2 * b^2)
  emit(cmpImm(9, 0));                    // cmp r9, #0
  emit(0xb3a09000);                      // movlt r9, #0
  emit(ldrImm(12, 8, 36));               // ldr ip, [r8, #36]  (4652)
  emit(0xe0090c99);                      // mul r9, r9, ip     (max 230400*4652 = 1.07e9 < 2^31!)
  emit(0xe1a09529);                      // lsr r9, r9, #10    (scaled x in 0..1046700)
  emit(ldrImm(12, 8, 40));               // ldr ip, [r8, #40]  (1046529 = 1023^2)
  emit(0xe159000c);                      // cmp r9, ip
  emit(0x81a0900c);                      // movhi r9, ip       (clamp to 1023^2)
  // isqrt10: r10 = res (0), ip = bit (512), r9 = x
  // Wait: need 1 more reg for t = res | bit! Save r4? No, we can use r9=x, r10=res, ip=bit, and compare:
  // Actually push {r4} or compute t = res + bit in r10, test t*t <= x, if > subtract bit!
  // Let's check: t = res | bit -> push {r4} takes 1 cycle and is crystal clear!
  emit(push(0x0010));                    // push {r4}
  emit(movImm(10, 0));                   // r10 = res = 0
  emit(0xe3a0cc02);                      // mov ip, #512 (2 ror 24 = 0x200)
  const sqrtLoop = pc();
  emit(0xe18a400c);                      // orr r4, r10, ip    (t = res | bit)
  emit(0xe0040494);                      // mul r4, r4, r4     (t*t)
  emit(0xe1540009);                      // cmp r4, r9         (t*t <= x ?)
  emit(0x918aa00c);                      // orrls r10, r10, ip (if <=, res |= bit)
  emit(0xe1b0c0a0 | 12);                 // movs ip, ip, lsr #1
  emit(bInsn(pc(), sqrtLoop, 0x1));      // bne sqrtLoop
  emit(0xe1a0900a);                      // mov r9, r10
  emit(pop(0x0010));                     // pop {r4}
  emit(0xe12fff1e);                      // bx lr

  // Patch forward branches & BLs
  ccCave[beqExit1Idx] = bInsn(CC_CAVE_ADDR + beqExit1Idx * 4, exitNoPopPc, 0x0);
  ccCave[beqExit2Idx] = bInsn(CC_CAVE_ADDR + beqExit2Idx * 4, exitNoPopPc, 0x0);
  ccCave[beqDoneIdx]  = bInsn(CC_CAVE_ADDR + beqDoneIdx  * 4, donePopPc,   0x0);
  const blInsn = (fromIdx) => {
    const fromPc = CC_CAVE_ADDR + fromIdx * 4;
    return (0xeb000000 | (((chanEvalPc - (fromPc + 8)) >> 2) & 0x00ffffff)) >>> 0;
  };
  ccCave[bl0] = blInsn(bl0);
  ccCave[bl1] = blInsn(bl1);
  ccCave[bl2] = blInsn(bl2);

  console.log(`CC cave: ${ccCave.length} words (${ccCave.length*4} bytes), ends @ ${hex(pc())} (data @ ${hex(CC_DATA_ADDR)})`);
  if (pc() > CC_DATA_ADDR) throw new Error("CC cave overflowed into CC_DATA_ADDR!");
}
const bCcToCave = bInsn(0x2417f0, CC_CAVE_ADDR, 0xe);

// --- 5. Assemble Test #13 autoexec.ash ---
const lines = ["sleep 12"];

// 10-bit HEVC + All-I + 190 Mbps
lines.push("writel 0x002104a8 0xea00012a");
lines.push("writel 0x002102bc 0xe3833001");
lines.push("writel 0x0013f2c4 0xe3a01001");
// Turn 1440P 4:3 24fps (ResID 22, full 4000x3000 open-gate sensor @ 23.976fps) into 2.7K 4:3 (2720x2032) 24fps!
lines.push("writel 0x00ac2cfc 0x07f00aa0");
lines.push("writel 0x00acb594 0x07f00aa0");
// True 24.000 fps (change 24000/1001 -> 24000/1000 in both IMX377 hardware VMAX & video resolution tables!)
// IMX377ModeInfoList: FrameLengthLines (scaled by 1000/1001) & NumUnitsInTick (1001 -> 1000)
lines.push("writel 0x0072b150 0x00001577"); // 5500 -> 5495
lines.push("writel 0x0072b160 0x000003e8"); // 1001 -> 1000
lines.push("writel 0x0072b650 0x000029da"); // 10725 -> 10714
lines.push("writel 0x0072b660 0x000003e8"); // 1001 -> 1000
lines.push("writel 0x0072b6a0 0x00002c64"); // 11375 -> 11364
lines.push("writel 0x0072b6b0 0x000003e8"); // 1001 -> 1000
lines.push("writel 0x0072b6f0 0x00000f06"); // 3850 -> 3846
lines.push("writel 0x0072b700 0x000003e8"); // 1001 -> 1000
// Video resolution table TimePerFrame (1001 -> 1000) for 4K 24p, 2.7K 16:9 24p, 2.7K 4:3 24p, 1080p 24p (NTSC & PAL)
for (const a of [
  0x00ac2b0c, 0x00ac2bfc, 0x00ac2d04, 0x00ac30c4,
  0x00acb3a4, 0x00acb494, 0x00acb59c, 0x00acb95c
]) lines.push(`writel ${hex(a)} 0x000003e8`);
for (const a of [
  0x00ab9c84, 0x00ab9cb4, 0x00ab9ce4, 0x00ab9da4,
  0x00ab9e34, 0x00ab9e64, 0x00ab9e94, 0x00ab9ec4, 0x00ab9ef4, 0x00ab9f24, 0x00ab9f54,
  0x00aba044, 0x00aba074, 0x00aba0a4, 0x00aba0d4, 0x00aba104
]) lines.push(`writel ${hex(a)} 0x433e0000`);

// VideoMctf Chroma-Only TNR cave @ 0x245940
const mctfCave = [
  0xe3a030ff, 0xe5853020, 0xe5853024, 0xe5853028, 0xe585302c,
  0xe3a03000, 0xe5853174, 0xe2854902,
  0xe5843198, 0xe58431bc, 0xe58432b8, 0xe5843324, 0xe5843390, 0xe58433b4,
  bInsn(0x245940 + 14 * 4, 0x245760, 0xe)
];
mctfCave.forEach((w, i) => lines.push(`writel ${hex(0x245940 + i * 4)} ${hex(w)}`));
lines.push(`writel 0x0024574c ${hex(bInsn(0x24574c, 0x245940, 0xe))}`);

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

// Apple Log ToneCurve LUT + cave + hook
toneCurveU32.forEach((w, i) => lines.push(`writel ${hex(TONE_LUT_ADDR + i * 4)} ${hex(w)}`));
toneCave.forEach((w, i) => lines.push(`writel ${hex(TONE_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x002415ec ${hex(bToneToCave)}`);

// BT.2020 Full-Range RGB->YUV Matrix cave + hook
yuvCave.forEach((w, i) => lines.push(`writel ${hex(YUV_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x00241928 ${hex(bYuvToCave)}`);

// IMX377 -> Rec.2020 3D CC LUT data + cave + hook
ccData.forEach((w, i) => lines.push(`writel ${hex(CC_DATA_ADDR + i * 4)} ${hex(w)}`));
ccCave.forEach((w, i) => lines.push(`writel ${hex(CC_CAVE_ADDR + i * 4)} ${hex(w)}`));
lines.push(`writel 0x002417f0 ${hex(bCcToCave)}`);

// 10-bit DSP + H.265 commands
lines.push("t dsp cfg vdointc2y10bit 1");
lines.push("t dsp cfg vdoextc2y10bit 1");
lines.push("t dsp cfg vdomctf10bit 1");
lines.push("t dsp cfg vdostrm10bit 1");
lines.push("t app test record dual 0");
lines.push("t app test record duals 0");
lines.push("t app test record enctype 0 1");
lines.push("");

const outAsh = "/config/workspace/yi4kplus-mod/scripts/test13_10bit_190m_alli_chroma_tnr_applelog2020.ash";
fs.writeFileSync(outAsh, lines.join("\n"), "utf8");
console.log(`Wrote ${outAsh} (${lines.length - 1} commands)`);

// --- 6. Generate Matching DaVinci Resolve 33x33x33 .cube LUT ---
// Maps Apple Log / Rec.2020 -> Rec.709 (Gamma 2.4) with smooth highlight roll-off
const M_2020_to_709 = [
  [ 1.6604910, -0.5876411, -0.0728499],
  [-0.1245505,  1.1328999, -0.0083494],
  [-0.0181508, -0.1005789,  1.1187297]
];
const N = 33;
const cubeLines = [
  "# Yi 4K+ Mod: Apple Log (Rec.2020) -> Rec.709 (Gamma 2.4)",
  'TITLE "Yi4KPlus_AppleLog_Rec2020_to_Rec709"',
  `LUT_3D_SIZE ${N}`,
  "DOMAIN_MIN 0.0 0.0 0.0",
  "DOMAIN_MAX 1.0 1.0 1.0",
  ""
];
for (let b = 0; b < N; b++) {
  for (let g = 0; g < N; g++) {
    for (let r = 0; r < N; r++) {
      const rLin = Math.max(0, appleLogInv(r / (N - 1)));
      const gLin = Math.max(0, appleLogInv(g / (N - 1)));
      const bLin = Math.max(0, appleLogInv(b / (N - 1)));
      const out = M_2020_to_709.map(row => {
        let v = row[0] * rLin + row[1] * gLin + row[2] * bLin;
        if (v < 0) v = 0;
        // Gentle filmic shoulder above 0.85 so highlights roll off smoothly
        if (v > 0.85) v = 0.85 + 0.15 * Math.tanh((v - 0.85) / 0.35);
        v = Math.min(1, v);
        return Math.pow(v, 1 / 2.4).toFixed(6);
      });
      cubeLines.push(out.join(" "));
    }
  }
}
const outCube = "/config/workspace/yi4kplus-mod/luts/Yi4KPlus_AppleLog_Rec2020_to_Rec709.cube";
fs.writeFileSync(outCube, cubeLines.join("\n") + "\n", "utf8");
console.log(`Wrote ${outCube} (${N}x${N}x${N} LUT)`);
