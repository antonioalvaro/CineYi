#!/usr/bin/env node
import fs from "fs";

const b = fs.readFileSync("/config/workspace/yi4kplus-mod/firmware/unpacked/06_rtos_pri.bin");
const BASE = 0x20000;

const COND = ["eq","ne","cs","cc","mi","pl","vs","vc","hi","ls","ge","lt","gt","le","","nv"];
const REG = ["r0","r1","r2","r3","r4","r5","r6","r7","r8","r9","r10","fp","ip","sp","lr","pc"];

function ror(v, r) { return ((v >>> r) | (v << (32 - r))) >>> 0; }

function dis1(va, ins) {
  const cond = COND[ins >>> 28];
  const op27_25 = (ins >>> 25) & 7;
  // B / BL
  if (op27_25 === 5) {
    const link = (ins >>> 24) & 1;
    let imm = (ins & 0xffffff) << 2;
    if (imm & 0x2000000) imm |= ~0x3ffffff;
    const dst = (va + 8 + imm) >>> 0;
    return `${link ? "bl" : "b"}${cond} 0x${dst.toString(16)}`;
  }
  // MOVW / MOVT
  if (((ins >>> 20) & 0xff) === 0x30) {
    const rd = (ins >>> 12) & 0xf;
    const imm16 = (((ins >>> 16) & 0xf) << 12) | (ins & 0xfff);
    return `movw${cond} ${REG[rd]}, #0x${imm16.toString(16)}`;
  }
  if (((ins >>> 20) & 0xff) === 0x34) {
    const rd = (ins >>> 12) & 0xf;
    const imm16 = (((ins >>> 16) & 0xf) << 12) | (ins & 0xfff);
    return `movt${cond} ${REG[rd]}, #0x${imm16.toString(16)}`;
  }
  // Data processing imm
  if (op27_25 === 1) {
    const opc = (ins >>> 21) & 0xf;
    const rn = (ins >>> 16) & 0xf;
    const rd = (ins >>> 12) & 0xf;
    const rot = ((ins >>> 8) & 0xf) * 2;
    const imm = ror(ins & 0xff, rot);
    const names = ["and","eor","sub","rsb","add","adc","sbc","rsc","tst","teq","cmp","cmn","orr","mov","bic","mvn"];
    const s = ((ins >>> 20) & 1) && (opc < 8 || opc > 11) ? "s" : "";
    if (opc === 13 || opc === 15) return `${names[opc]}${s}${cond} ${REG[rd]}, #0x${imm.toString(16)}`;
    if (opc >= 8 && opc <= 11) return `${names[opc]}${cond} ${REG[rn]}, #0x${imm.toString(16)}`;
    return `${names[opc]}${s}${cond} ${REG[rd]}, ${REG[rn]}, #0x${imm.toString(16)}`;
  }
  // LDR / STR imm
  if (op27_25 === 2) {
    const p = (ins >>> 24) & 1, u = (ins >>> 23) & 1, byte = (ins >>> 22) & 1, w = (ins >>> 21) & 1, l = (ins >>> 20) & 1;
    const rn = (ins >>> 16) & 0xf, rd = (ins >>> 12) & 0xf, imm = ins & 0xfff;
    const sign = u ? "+" : "-";
    const mn = (l ? "ldr" : "str") + (byte ? "b" : "") + cond;
    if (p) return `${mn} ${REG[rd]}, [${REG[rn]}${imm ? `, #${sign}0x${imm.toString(16)}` : ""}]${w ? "!" : ""}`;
    return `${mn} ${REG[rd]}, [${REG[rn]}], #${sign}0x${imm.toString(16)}`;
  }
  // Halfword LDRH / STRH imm
  if (op27_25 === 0 && (ins & 0x004000f0) === 0x004000b0) {
    const u = (ins >>> 23) & 1, l = (ins >>> 20) & 1;
    const rn = (ins >>> 16) & 0xf, rd = (ins >>> 12) & 0xf;
    const imm = (((ins >>> 8) & 0xf) << 4) | (ins & 0xf);
    return `${l ? "ldrh" : "strh"}${cond} ${REG[rd]}, [${REG[rn]}${imm ? `, #${u ? "+" : "-"}0x${imm.toString(16)}` : ""}]`;
  }
  // Register MOV / ORR / ADD / CMP
  if (op27_25 === 0 && ((ins >>> 4) & 0xf) === 0) {
    const opc = (ins >>> 21) & 0xf, rn = (ins >>> 16) & 0xf, rd = (ins >>> 12) & 0xf, rm = ins & 0xf;
    const names = ["and","eor","sub","rsb","add","adc","sbc","rsc","tst","teq","cmp","cmn","orr","mov","bic","mvn"];
    if (opc === 13) return `mov${cond} ${REG[rd]}, ${REG[rm]}`;
    if (opc === 10) return `cmp${cond} ${REG[rn]}, ${REG[rm]}`;
    return `${names[opc]}${cond} ${REG[rd]}, ${REG[rn]}, ${REG[rm]}`;
  }
  return `.word 0x${ins.toString(16).padStart(8, "0")}`;
}

export function dumpFunc(startVa, count = 40) {
  const movw = new Array(16).fill(null);
  console.log(`\n=== Disasm @ 0x${startVa.toString(16)} ===`);
  for (let i = 0; i < count; i++) {
    const va = startVa + i * 4;
    const ins = b.readUInt32LE(va - BASE);
    let line = dis1(va, ins);
    // Annotate MOVW+MOVT pairs
    if (((ins >>> 20) & 0xff) === 0x30 && (ins >>> 28) === 0xe) {
      movw[(ins >>> 12) & 0xf] = (((ins >>> 16) & 0xf) << 12) | (ins & 0xfff);
    } else if (((ins >>> 20) & 0xff) === 0x34 && (ins >>> 28) === 0xe) {
      const rd = (ins >>> 12) & 0xf;
      const hi = (((ins >>> 16) & 0xf) << 12) | (ins & 0xfff);
      if (movw[rd] !== null) {
        const val = ((hi << 16) | movw[rd]) >>> 0;
        let note = `  ; =0x${val.toString(16)}`;
        if (val >= BASE && val < BASE + b.length) {
          const s = b.subarray(val - BASE, val - BASE + 48);
          const nul = s.indexOf(0);
          const str = s.subarray(0, nul === -1 ? 48 : nul).toString("latin1");
          if (/^[\x20-\x7e]{3,}$/.test(str)) note += ` "${str}"`;
        }
        line += note;
      }
    }
    console.log(`  0x${va.toString(16).padStart(6, "0")}: ${ins.toString(16).padStart(8, "0")}  ${line}`);
  }
}

const args = process.argv.slice(2);
for (let i = 0; i < args.length; i += 2) {
  dumpFunc(parseInt(args[i], 16), parseInt(args[i + 1] || "40", 10));
}
