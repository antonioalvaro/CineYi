# CineYi — Yi 4K+ Cinema Mod (`Z18V13L_1.4.14`)

RAM-only `autoexec.ash` cinema pipeline for the **Xiaoyi (Yi) 4K+** (Ambarella H2 + Sony IMX377 1/2.3" Super-8-sized sensor), turning it into a true **10-bit HEVC All-I Log** digital Super 8 cinema camera — **no custom firmware flashing required** (reboot reverts everything cleanly).

## Verified on Hardware (`Z18V13L_1.4.14`)
- **True 10-bit HEVC (H.265 Main 10)** — unlocks the Ambarella H2's full 10-bit hardware pipeline (`vdointc2y10bit`, `vdoextc2y10bit`, `vdomctf10bit`, `vdostrm10bit`, `CMD_DSP_ENC_FLOW_MAX_CFG.is_10bit = 1`).
- **All-I (`M=1, N=1`) @ 190 Mbps** — intra-frame only encoding across 4K, 2.7K (16:9 & 4:3), and 1080p.
- **Zero Spatial/Luma NR + Zero Digital Sharpening + Chroma-Only TNR** — patched directly into `AmbaDSP_ImgSet*` so `ADJ` stays 100% ON (preserving native black level, demosaic, AE, AWB, and resolution switching) while leaving organic monochrome sensor grain intact.
- **Official Apple Log + True IMX377 → Rec.2020**:
  - In-RAM `16×16×16` 3D Color Correction LUT computed from the IMX377 D65 `ColorMatrix2` (`Sensor → Linear Rec.2020`).
  - Official Apple Log 12-bit `ToneCurve` (15.0% IRE black floor, **48.8% IRE** 18% middle grey, 69.5% IRE clip).
  - **BT.2020 NCL Full-Range** RGB→YUV encoder matrix.
  - Matching DaVinci Resolve 33×33×33 LUT: [`luts/Yi4KPlus_AppleLog_Rec2020_to_Rec709.cube`](luts/Yi4KPlus_AppleLog_Rec2020_to_Rec709.cube) (or use Resolve's native **Color Space Transform**: `Rec.2020 / Apple Log → Rec.709`, with **Clip Attributes → Data Levels: Full**).
- **2.7K 4:3 Open-Gate (`2720×2032`) @ True 24.000 fps** — remaps the `1440P → 24fps` menu slot (full `4000×3000` sensor readout) to `2720×2032`, and patches both the IMX377 hardware `VMAX` and video tables from `23.976` (`24000/1001`) to **true `24.000 fps`** (`24000/1000`).

## Quick Start
1. Ensure your Yi 4K+ is on official firmware **`Z18V13L_1.4.14`** — [Direct Official Firmware Download (`1530090343873_fw.bin`)](https://action-firmware-sg.oss-ap-southeast-1.aliyuncs.com/1530090343873_fw.bin) (rename to `firmware.bin` on microSD root to update/restore).
2. In the camera menu, set **Color → Flat** (keeps the `CC_3d` pre/post companding tables on `x^0.5 / x^2`).
3. Copy [`scripts/test13_10bit_190m_alli_chroma_tnr_applelog2020.ash`](scripts/test13_10bit_190m_alli_chroma_tnr_applelog2020.ash) to the root of your microSD card as **`autoexec.ash`**.
4. Power on and wait ~15 seconds until the preview flattens into Apple Log.
   - Select **`1440P → 24fps`** for **2.7K 4:3 (`2720×2032`) @ true 24.000 fps**.
   - Select **`2.7K → 24/48/60fps`** or **`4K → 24fps`** for 16:9.

## Repository Layout
- `scripts/` — Ready-to-use `autoexec.ash` builds (latest stable: `test13_10bit_190m_alli_chroma_tnr_applelog2020.ash`; UVC probe: `test14_uvc_probe.ash`).
- `tools/` — Node.js firmware unpacker (`unpack_z18.mjs`), ARM disassembler (`disasm_arm.mjs`), DNG metadata reader (`read_dng_meta.mjs`), and script/LUT builder (`build_test13_applelog2020.mjs`).
- `luts/` — DaVinci Resolve `.cube` LUTs.

## Roadmap
- [x] 10-bit HEVC Main 10 + All-I + 190 Mbps
- [x] Zero Spatial/Luma NR + Zero Sharpening + Chroma-Only TNR
- [x] Apple Log + True IMX377 → Rec.2020 + Resolve `.cube` LUT
- [x] 2.7K 4:3 Open-Gate (`2720×2032`) + True `24.000 fps`
- [ ] USB-C UVC Preview + Android Cinema Monitor & USB Control App (focus peaking, false color, 16:9 open-gate guides, 1.33× anamorphic desqueeze, SpektraFilm preview LUTs)
- [ ] Shutter Angle (`180°`) + Auto-ISO / Manual Exposure
- [ ] Audio upgrade (`320 kbps` AAC / EQ & ALC bypass)
- [ ] Bosch BMI160 Gyro Logging (`.gcsv` for Gyroflow)
- [ ] Super 8 hold-to-record pistol-grip trigger
