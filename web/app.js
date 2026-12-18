import {
  DEFAULT_CONFIG,
  BUILTIN_PRESETS,
  COLOR_PROFILES,
  BITRATE_TIERS,
  GOP_MODES,
  RES_ROWS,
  HUD_TRIGGERS,
  generateCineYiAsh,
  generateUvcAsh,
} from "./cineyi_generator.js";

const STORAGE_KEY = "cineyi_saved_builds_v2";
const TNR_LEVELS = [
  { value: "off", label: "OFF" },
  { value: "low", label: "Low" },
  { value: "medium", label: "Medium" },
  { value: "high", label: "High" },
];

const $ = (id) => document.getElementById(id);

let currentConfig = structuredClone(DEFAULT_CONFIG);

function showToast(msg) {
  const el = $("toast");
  el.textContent = msg;
  el.classList.add("show");
  clearTimeout(showToast._t);
  showToast._t = setTimeout(() => el.classList.remove("show"), 2600);
}

function downloadFile(filename, content, mime = "text/plain") {
  const blob = new Blob([content], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

// --- Populate Static Select Options ---
function initDropdowns() {
  // Color profiles
  for (const id of ["flatSlot", "yiSlot"]) {
    const sel = $(id);
    sel.innerHTML = "";
    for (const [key, prof] of Object.entries(COLOR_PROFILES)) {
      const opt = document.createElement("option");
      opt.value = key;
      opt.textContent = prof.name;
      sel.appendChild(opt);
    }
  }

  // Per-ISO-Band TNR selects
  for (const id of [
    "tnr_luma_low", "tnr_chroma_low",
    "tnr_luma_mid", "tnr_chroma_mid",
    "tnr_luma_hi", "tnr_chroma_hi",
  ]) {
    const sel = $(id);
    sel.innerHTML = "";
    for (const lvl of TNR_LEVELS) {
      const opt = document.createElement("option");
      opt.value = lvl.value;
      opt.textContent = lvl.label;
      sel.appendChild(opt);
    }
  }

  // 24-cell Bitrates + GOP Grid
  const grid = $("bitratesGrid");
  grid.innerHTML = "";
  const combinedOptions = [];
  for (const [tKey, tObj] of Object.entries(BITRATE_TIERS)) {
    for (const [gKey, gObj] of Object.entries(GOP_MODES)) {
      combinedOptions.push({
        value: `${tKey}:${gKey}`,
        label: `${tObj.label} ${gObj.label}`,
      });
    }
  }

  for (const [qKey, qLabel] of [["high", "High"], ["medium", "Medium"], ["low", "Low"]]) {
    const col = document.createElement("div");
    const title = document.createElement("div");
    title.className = "band-title";
    title.textContent = qLabel;
    col.appendChild(title);

    for (const row of RES_ROWS) {
      const rowEl = document.createElement("div");
      rowEl.className = "ctrl-row";
      const lbl = document.createElement("span");
      lbl.className = "ctrl-label";
      lbl.textContent = row.label;

      const wrap = document.createElement("span");
      wrap.className = "ctrl-select-wrap";
      const sel = document.createElement("select");
      sel.className = "ctrl-select compact";
      sel.id = `br_${qKey}_${row.key}`;
      for (const optDef of combinedOptions) {
        const opt = document.createElement("option");
        opt.value = optDef.value;
        opt.textContent = optDef.label;
        sel.appendChild(opt);
      }
      sel.addEventListener("change", () => {
        const [tier, gop] = sel.value.split(":");
        currentConfig.encoder.bitrates[qKey][row.key] = { tier, gop };
      });

      wrap.appendChild(sel);
      rowEl.appendChild(lbl);
      rowEl.appendChild(wrap);
      col.appendChild(rowEl);
    }
    grid.appendChild(col);
  }

  // HUD Trigger selects
  for (const id of ["hudMf", "hudDesq"]) {
    const sel = $(id);
    sel.innerHTML = "";
    for (const trig of HUD_TRIGGERS) {
      const opt = document.createElement("option");
      opt.value = trig.value;
      opt.textContent = trig.label;
      sel.appendChild(opt);
    }
  }
}

// --- Prevent two HUD features from binding the same trigger ---
function syncHudConflictState() {
  const mfVal = $("hudMf").value;
  const desqVal = $("hudDesq").value;

  for (const opt of $("hudMf").options) {
    opt.disabled = opt.value !== "off" && opt.value === desqVal;
  }
  for (const opt of $("hudDesq").options) {
    opt.disabled = opt.value !== "off" && opt.value === mfVal;
  }
}

// --- Sync UI <-> Config ---
function applyConfigToUi(cfg) {
  currentConfig = structuredClone(cfg);
  $("projectName").value = currentConfig.name || "CineYi Custom";
  $("flatSlot").value = currentConfig.color.flatSlot;
  $("yiSlot").value = currentConfig.color.yiSlot;
  $("adaptiveGain").value = currentConfig.audio.adaptiveGain ? "on" : "off";
  $("audioEq").value = currentConfig.audio.audioEq ? "on" : "off";

  $("sharpening").value = currentConfig.details.sharpening ? "on" : "off";
  $("spatialNr").value = currentConfig.details.spatialNr ? "on" : "off";
  $("tnr_luma_low").value = currentConfig.details.iso100_400.lumaTnr;
  $("tnr_chroma_low").value = currentConfig.details.iso100_400.chromaTnr;
  $("tnr_luma_mid").value = currentConfig.details.iso800_1600.lumaTnr;
  $("tnr_chroma_mid").value = currentConfig.details.iso800_1600.chromaTnr;
  $("tnr_luma_hi").value = currentConfig.details.iso3200_plus.lumaTnr;
  $("tnr_chroma_hi").value = currentConfig.details.iso3200_plus.chromaTnr;

  $("videoCodec").value = currentConfig.encoder.videoCodec;
  $("bitDepth").value = String(currentConfig.encoder.bitDepth);
  $("bitDepth").disabled = currentConfig.encoder.videoCodec === "h264";
  $("framerate").value = currentConfig.encoder.framerate;
  $("audioCodec").value = currentConfig.audio.codec;
  $("audioBitrate").value = String(currentConfig.audio.bitrateKbps);

  for (const qKey of ["high", "medium", "low"]) {
    for (const row of RES_ROWS) {
      const cell = currentConfig.encoder.bitrates[qKey][row.key];
      $(`br_${qKey}_${row.key}`).value = `${cell.tier}:${cell.gop}`;
    }
  }

  $("hudMf").value = currentConfig.hud.mfAssistant;
  $("hudDesq").value = currentConfig.hud.desqueeze133;
  $("hudWifi").value = currentConfig.hud.wifiPreview;
  syncHudConflictState();
}

function bindEvents() {
  $("projectName").addEventListener("input", (e) => { currentConfig.name = e.target.value; });
  $("flatSlot").addEventListener("change", (e) => { currentConfig.color.flatSlot = e.target.value; });
  $("yiSlot").addEventListener("change", (e) => { currentConfig.color.yiSlot = e.target.value; });
  $("adaptiveGain").addEventListener("change", (e) => { currentConfig.audio.adaptiveGain = e.target.value === "on"; });
  $("audioEq").addEventListener("change", (e) => { currentConfig.audio.audioEq = e.target.value === "on"; });

  $("sharpening").addEventListener("change", (e) => { currentConfig.details.sharpening = e.target.value === "on"; });
  $("spatialNr").addEventListener("change", (e) => { currentConfig.details.spatialNr = e.target.value === "on"; });
  $("tnr_luma_low").addEventListener("change", (e) => { currentConfig.details.iso100_400.lumaTnr = e.target.value; });
  $("tnr_chroma_low").addEventListener("change", (e) => { currentConfig.details.iso100_400.chromaTnr = e.target.value; });
  $("tnr_luma_mid").addEventListener("change", (e) => { currentConfig.details.iso800_1600.lumaTnr = e.target.value; });
  $("tnr_chroma_mid").addEventListener("change", (e) => { currentConfig.details.iso800_1600.chromaTnr = e.target.value; });
  $("tnr_luma_hi").addEventListener("change", (e) => { currentConfig.details.iso3200_plus.lumaTnr = e.target.value; });
  $("tnr_chroma_hi").addEventListener("change", (e) => { currentConfig.details.iso3200_plus.chromaTnr = e.target.value; });

  $("videoCodec").addEventListener("change", (e) => {
    currentConfig.encoder.videoCodec = e.target.value;
    if (e.target.value === "h264") {
      currentConfig.encoder.bitDepth = 8;
      $("bitDepth").value = "8";
      $("bitDepth").disabled = true;
    } else {
      $("bitDepth").disabled = false;
    }
  });
  $("bitDepth").addEventListener("change", (e) => { currentConfig.encoder.bitDepth = Number(e.target.value); });
  $("framerate").addEventListener("change", (e) => { currentConfig.encoder.framerate = e.target.value; });
  $("audioBitrate").addEventListener("change", (e) => { currentConfig.audio.bitrateKbps = Number(e.target.value); });

  $("hudMf").addEventListener("change", (e) => {
    currentConfig.hud.mfAssistant = e.target.value;
    syncHudConflictState();
  });
  $("hudDesq").addEventListener("change", (e) => {
    currentConfig.hud.desqueeze133 = e.target.value;
    syncHudConflictState();
  });
  $("hudWifi").addEventListener("change", (e) => { currentConfig.hud.wifiPreview = e.target.value; });

  // Download autoexec.ash
  $("btnDownloadAsh").addEventListener("click", () => {
    const ash = generateCineYiAsh(currentConfig);
    downloadFile("autoexec.ash", ash);
    showToast(`Downloaded autoexec.ash (${ash.trim().split("\n").length} commands)`);
  });

  // Modal open/close
  $("btnOpenModal").addEventListener("click", () => {
    renderModalLists();
    $("projectModal").classList.add("open");
  });
  $("btnCloseModal").addEventListener("click", () => $("projectModal").classList.remove("open"));
  $("projectModal").addEventListener("click", (e) => {
    if (e.target === $("projectModal")) $("projectModal").classList.remove("open");
  });

  // Save to Browser
  $("btnSaveBrowser").addEventListener("click", () => {
    const list = loadSavedBuilds();
    const name = (currentConfig.name || "Untitled Build").trim();
    const idx = list.findIndex((b) => b.name === name);
    const copy = structuredClone(currentConfig);
    copy.name = name;
    if (idx >= 0) list[idx] = copy;
    else list.unshift(copy);
    localStorage.setItem(STORAGE_KEY, JSON.stringify(list));
    renderModalLists();
    showToast(`Saved "${name}"`);
  });

  // Export .json
  $("btnExportJson").addEventListener("click", () => {
    const slug = (currentConfig.name || "cineyi_project").toLowerCase().replace(/[^a-z0-9]+/g, "_");
    downloadFile(`${slug}.json`, JSON.stringify(currentConfig, null, 2), "application/json");
    showToast(`Exported ${slug}.json`);
  });

  // Import .json
  $("btnImportJson").addEventListener("click", () => $("fileImportJson").click());
  $("fileImportJson").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const parsed = JSON.parse(await file.text());
      applyConfigToUi(parsed);
      $("projectModal").classList.remove("open");
      showToast(`Loaded "${parsed.name || file.name}"`);
    } catch {
      showToast("Invalid CineYi .json file");
    }
    e.target.value = "";
  });
}

function loadSavedBuilds() {
  try {
    return JSON.parse(localStorage.getItem(STORAGE_KEY) || "[]");
  } catch {
    return [];
  }
}

function renderModalLists() {
  const premade = $("premadeList");
  premade.innerHTML = "";
  for (const preset of BUILTIN_PRESETS) {
    const row = document.createElement("div");
    row.className = "preset-item";
    row.innerHTML = `
      <div>
        <div class="preset-item-title">${preset.name}</div>
        <div class="preset-item-sub">${COLOR_PROFILES[preset.color.flatSlot]?.name} + ${COLOR_PROFILES[preset.color.yiSlot]?.name}</div>
      </div>
      <div class="preset-actions">
        <button class="mini-btn" type="button">Load</button>
      </div>
    `;
    row.querySelector("button").addEventListener("click", () => {
      applyConfigToUi(preset);
      $("projectModal").classList.remove("open");
      showToast(`Loaded "${preset.name}"`);
    });
    premade.appendChild(row);
  }

  // Non-editable Premade UVC Webcam
  const uvcRow = document.createElement("div");
  uvcRow.className = "preset-item";
  uvcRow.innerHTML = `
    <div>
      <div class="preset-item-title">UVC Webcam Mode (Premade)</div>
      <div class="preset-item-sub">Non-editable · switches Yi 4K+ to USB Webcam mode</div>
    </div>
    <div class="preset-actions">
      <button class="mini-btn ghost" type="button">Download .ash</button>
    </div>
  `;
  uvcRow.querySelector("button").addEventListener("click", () => {
    downloadFile("autoexec.ash", generateUvcAsh());
    showToast("Downloaded UVC Webcam autoexec.ash");
  });
  premade.appendChild(uvcRow);

  // Saved Browser Builds
  const saved = $("savedList");
  const builds = loadSavedBuilds();
  saved.innerHTML = "";
  if (!builds.length) {
    saved.innerHTML = `<div class="preset-item-sub" style="padding:4px 0;">No saved builds yet.</div>`;
    return;
  }
  builds.forEach((b, idx) => {
    const row = document.createElement("div");
    row.className = "preset-item";
    row.innerHTML = `
      <div>
        <div class="preset-item-title">${b.name}</div>
        <div class="preset-item-sub">${COLOR_PROFILES[b.color?.flatSlot]?.name || "Custom"}</div>
      </div>
      <div class="preset-actions">
        <button class="mini-btn" data-act="load" type="button">Load</button>
        <button class="mini-btn ghost" data-act="del" type="button">Delete</button>
      </div>
    `;
    row.querySelector('[data-act="load"]').addEventListener("click", () => {
      applyConfigToUi(b);
      $("projectModal").classList.remove("open");
      showToast(`Loaded "${b.name}"`);
    });
    row.querySelector('[data-act="del"]').addEventListener("click", () => {
      builds.splice(idx, 1);
      localStorage.setItem(STORAGE_KEY, JSON.stringify(builds));
      renderModalLists();
    });
    saved.appendChild(row);
  });
}

initDropdowns();
bindEvents();
applyConfigToUi(DEFAULT_CONFIG);
