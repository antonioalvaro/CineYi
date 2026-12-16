import {
  DEFAULT_CONFIG,
  BUILTIN_PRESETS,
  COLOR_PROFILES,
  BITRATE_GROUPS,
  generateAutoexecAsh,
  generateUvcAsh,
} from "./cineyi_generator.js";

const STORAGE_KEY = "cineyi_customizer_builds_v1";
const LUMA_LABELS = ["0 — Off (Pure Grain)", "1 — Light", "2 — Medium", "3 — Stock Yi"];
const CHROMA_LABELS = ["0 — Off (Zero-NR)", "1 — Stock Yi", "2 — ISO 1600+ Strong", "3 — Always Strong"];
const ONOFF_LABELS = ["Off", "Stock Yi"];

const $ = id => document.getElementById(id);

let savedBuilds = loadSavedBuilds();
let currentConfig = structuredClone(DEFAULT_CONFIG);

function loadSavedBuilds() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    return raw ? JSON.parse(raw) : [];
  } catch {
    return [];
  }
}

function persistSavedBuilds() {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(savedBuilds));
}

function populateColorSelects() {
  const entries = Object.entries(COLOR_PROFILES);
  for (const selId of ["flatSlot", "yiSlot"]) {
    const sel = $(selId);
    sel.innerHTML = "";
    for (const [id, p] of entries) {
      const opt = document.createElement("option");
      opt.value = id;
      opt.textContent = p.name;
      sel.appendChild(opt);
    }
  }
}

function populateSavedSelect() {
  const sel = $("savedSelect");
  sel.innerHTML = "";
  const gBuiltin = document.createElement("optgroup");
  gBuiltin.label = "Built-In Presets";
  BUILTIN_PRESETS.forEach((p, i) => {
    const opt = document.createElement("option");
    opt.value = `builtin:${i}`;
    opt.textContent = p.name;
    gBuiltin.appendChild(opt);
  });
  sel.appendChild(gBuiltin);

  if (savedBuilds.length) {
    const gUser = document.createElement("optgroup");
    gUser.label = "My Saved Builds";
    savedBuilds.forEach((p, i) => {
      const opt = document.createElement("option");
      opt.value = `user:${i}`;
      opt.textContent = p.name;
      gUser.appendChild(opt);
    });
    sel.appendChild(gUser);
  }
}

function renderBitrateOverrides() {
  const tbody = $("bitrateOverridesBody");
  tbody.innerHTML = "";
  const preset = currentConfig.encoding.bitratePreset;
  for (const g of BITRATE_GROUPS) {
    const base = preset === "balanced" ? g.balanced : g.cineyi;
    const ov = currentConfig.encoding.bitrateOverrides?.[g.key] || {};
    const tr = document.createElement("tr");
    tr.innerHTML = `
      <td>${g.label}</td>
      <td><input type="number" min="10" max="200" placeholder="${base[0]}" value="${ov.hm ?? ""}" data-br-key="${g.key}" data-br-col="hm" /></td>
      <td><input type="number" min="10" max="200" placeholder="${base[1]}" value="${ov.lo ?? ""}" data-br-key="${g.key}" data-br-col="lo" /></td>
    `;
    tbody.appendChild(tr);
  }
  tbody.querySelectorAll("input").forEach(inp => {
    inp.addEventListener("input", () => {
      const key = inp.dataset.brKey, col = inp.dataset.brCol;
      if (!currentConfig.encoding.bitrateOverrides) currentConfig.encoding.bitrateOverrides = {};
      if (!currentConfig.encoding.bitrateOverrides[key]) currentConfig.encoding.bitrateOverrides[key] = {};
      if (inp.value === "") {
        delete currentConfig.encoding.bitrateOverrides[key][col];
      } else {
        currentConfig.encoding.bitrateOverrides[key][col] = Number(inp.value);
      }
      updatePreview();
    });
  });
}

function syncUiFromConfig() {
  $("buildName").value = currentConfig.name || "";
  $("flatSlot").value = currentConfig.color.flatSlot;
  $("yiSlot").value = currentConfig.color.yiSlot;

  $("lumaTnr").value = currentConfig.nr.lumaTnr;
  $("chromaTnr").value = currentConfig.nr.chromaTnr;
  $("spatialNr").value = currentConfig.nr.spatialNr;
  $("sharpening").value = currentConfig.nr.sharpening;
  updateNrLabels();

  $("bitratePreset").value = currentConfig.encoding.bitratePreset;
  $("gopHigh").value = currentConfig.encoding.gopHigh;
  $("gopMed").value = currentConfig.encoding.gopMed;
  $("gopLow").value = currentConfig.encoding.gopLow;
  $("trueIntegerFps").checked = !!currentConfig.encoding.trueIntegerFps;

  $("doubleTap1to1").checked = !!currentConfig.hardware.doubleTap1to1;
  $("lcdDesqueeze").checked = !!currentConfig.hardware.lcdDesqueeze;
  $("vfMode").value = currentConfig.hardware.vfMode;

  $("audioCodec").value = currentConfig.audio.codec;
  $("audioBitrate").value = String(currentConfig.audio.bitrateKbps);
  $("audioEqBypass").checked = !!currentConfig.audio.eqBypass;
  $("audioFixedPga").checked = !!currentConfig.audio.fixedPga;

  renderBitrateOverrides();
  updatePreview();
}

function updateNrLabels() {
  $("lblLumaTnr").textContent = LUMA_LABELS[currentConfig.nr.lumaTnr];
  $("lblChromaTnr").textContent = CHROMA_LABELS[currentConfig.nr.chromaTnr];
  $("lblSpatialNr").textContent = ONOFF_LABELS[currentConfig.nr.spatialNr];
  $("lblSharpening").textContent = ONOFF_LABELS[currentConfig.nr.sharpening];
}

function readUiToConfig() {
  currentConfig.name = $("buildName").value.trim() || "Custom CineYi Build";
  currentConfig.color.flatSlot = $("flatSlot").value;
  currentConfig.color.yiSlot = $("yiSlot").value;

  currentConfig.nr.lumaTnr = Number($("lumaTnr").value);
  currentConfig.nr.chromaTnr = Number($("chromaTnr").value);
  currentConfig.nr.spatialNr = Number($("spatialNr").value);
  currentConfig.nr.sharpening = Number($("sharpening").value);
  updateNrLabels();

  currentConfig.encoding.bitratePreset = $("bitratePreset").value;
  currentConfig.encoding.gopHigh = Number($("gopHigh").value) || 1;
  currentConfig.encoding.gopMed = Number($("gopMed").value) || 8;
  currentConfig.encoding.gopLow = Number($("gopLow").value) || 24;
  currentConfig.encoding.trueIntegerFps = $("trueIntegerFps").checked;

  currentConfig.hardware.doubleTap1to1 = $("doubleTap1to1").checked;
  currentConfig.hardware.lcdDesqueeze = $("lcdDesqueeze").checked;
  currentConfig.hardware.vfMode = $("vfMode").value;

  currentConfig.audio.codec = $("audioCodec").value;
  currentConfig.audio.bitrateKbps = Number($("audioBitrate").value);
  currentConfig.audio.eqBypass = $("audioEqBypass").checked;
  currentConfig.audio.fixedPga = $("audioFixedPga").checked;

  updatePreview();
}

function updatePreview() {
  const ash = generateAutoexecAsh(currentConfig);
  const lines = ash.trim().split("\n");
  $("ashStats").textContent = `${lines.length} commands · ${ash.length} bytes`;
  $("ashPreview").textContent = lines.slice(0, 40).join("\n") + (lines.length > 40 ? `\n... (${lines.length - 40} more lines)` : "");
}

function downloadText(filename, text) {
  const blob = new Blob([text], { type: "text/plain" });
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  URL.revokeObjectURL(a.href);
}

function setStatus(msg) {
  $("statusMsg").textContent = msg;
  setTimeout(() => { if ($("statusMsg").textContent === msg) $("statusMsg").textContent = ""; }, 3000);
}

// --- Event Wiring ---
populateColorSelects();
populateSavedSelect();
syncUiFromConfig();

for (const id of [
  "buildName", "flatSlot", "yiSlot", "lumaTnr", "chromaTnr", "spatialNr", "sharpening",
  "bitratePreset", "gopHigh", "gopMed", "gopLow", "trueIntegerFps",
  "doubleTap1to1", "lcdDesqueeze", "vfMode", "audioCodec", "audioBitrate", "audioEqBypass", "audioFixedPga",
]) {
  $(id).addEventListener("input", () => {
    readUiToConfig();
    if (id === "bitratePreset") renderBitrateOverrides();
  });
}

document.querySelectorAll("[data-nr-preset]").forEach(btn => {
  btn.addEventListener("click", () => {
    const p = btn.dataset.nrPreset;
    if (p === "zero") currentConfig.nr = { lumaTnr: 0, chromaTnr: 0, spatialNr: 0, sharpening: 0 };
    if (p === "chroma1600") currentConfig.nr = { lumaTnr: 0, chromaTnr: 2, spatialNr: 0, sharpening: 0 };
    if (p === "stock") currentConfig.nr = { lumaTnr: 3, chromaTnr: 1, spatialNr: 1, sharpening: 1 };
    syncUiFromConfig();
  });
});

$("savedSelect").addEventListener("change", () => {
  const [kind, idxStr] = $("savedSelect").value.split(":");
  const idx = Number(idxStr);
  const src = kind === "builtin" ? BUILTIN_PRESETS[idx] : savedBuilds[idx];
  if (src) {
    currentConfig = structuredClone(src);
    syncUiFromConfig();
  }
});

$("btnSaveBuild").addEventListener("click", () => {
  readUiToConfig();
  const existingIdx = savedBuilds.findIndex(b => b.name === currentConfig.name);
  if (existingIdx >= 0) savedBuilds[existingIdx] = structuredClone(currentConfig);
  else savedBuilds.push(structuredClone(currentConfig));
  persistSavedBuilds();
  populateSavedSelect();
  setStatus(`Saved "${currentConfig.name}"`);
});

$("btnDeleteBuild").addEventListener("click", () => {
  const [kind, idxStr] = $("savedSelect").value.split(":");
  if (kind !== "user") { setStatus("Built-in presets cannot be deleted."); return; }
  savedBuilds.splice(Number(idxStr), 1);
  persistSavedBuilds();
  populateSavedSelect();
  setStatus("Deleted saved build.");
});

$("btnExportJson").addEventListener("click", () => {
  readUiToConfig();
  const slug = currentConfig.name.toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_|_$/g, "") || "cineyi_config";
  downloadText(`${slug}.json`, JSON.stringify(currentConfig, null, 2) + "\n");
});

$("btnImportJson").addEventListener("click", () => $("fileImportJson").click());
$("fileImportJson").addEventListener("change", async e => {
  const file = e.target.files?.[0];
  if (!file) return;
  try {
    const parsed = JSON.parse(await file.text());
    currentConfig = {
      ...structuredClone(DEFAULT_CONFIG),
      ...parsed,
      color: { ...DEFAULT_CONFIG.color, ...(parsed.color || {}) },
      nr: { ...DEFAULT_CONFIG.nr, ...(parsed.nr || {}) },
      encoding: { ...DEFAULT_CONFIG.encoding, ...(parsed.encoding || {}) },
      hardware: { ...DEFAULT_CONFIG.hardware, ...(parsed.hardware || {}) },
      audio: { ...DEFAULT_CONFIG.audio, ...(parsed.audio || {}) },
    };
    syncUiFromConfig();
    setStatus(`Imported "${currentConfig.name}"`);
  } catch {
    setStatus("Invalid .json config file.");
  }
  e.target.value = "";
});

$("btnDownloadAsh").addEventListener("click", () => {
  readUiToConfig();
  downloadText("autoexec.ash", generateAutoexecAsh(currentConfig));
});

$("btnDownloadUvc").addEventListener("click", () => {
  downloadText("autoexec.ash", generateUvcAsh());
});
