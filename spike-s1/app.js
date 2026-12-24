// Phase 0 Spike S1: iOS Safari & Chrome PWA capability validation harness
// Validates standalone install, Wake Lock re-acquisition, exact ChimeAudioEngine PCM synthesis,
// offline Service Worker + IndexedDB durability, and edge-safe touch canvas / drag-reorder.

const SAMPLE_RATE = 22050;
const IDB_NAME = 'rootines_phase0_spike';
const IDB_STORE = 'vault';

const diagnostics = {
  timestamp: new Date().toISOString(),
  userAgent: navigator.userAgent,
  standalone: false,
  viewport: `${window.innerWidth}x${window.innerHeight} @${window.devicePixelRatio}x`,
  online: navigator.onLine,
  serviceWorker: 'pending',
  wakeLockSupported: 'wakeLock' in navigator,
  wakeLockAcquisitions: 0,
  wakeLockReleases: 0,
  audioState: 'uninitialized',
  audioPlayedCues: [],
  storagePersisted: null,
  storageUsageBytes: null,
  storageQuotaBytes: null,
  indexedDbStars: 0,
  canvasStrokes: 0,
  reorderSwaps: 0
};

function setBadge(id, label, level) {
  const el = document.getElementById(id);
  if (!el) return;
  el.textContent = label;
  el.className = `badge badge-${level}`;
}

function renderKV(containerId, entries) {
  const el = document.getElementById(containerId);
  if (!el) return;
  el.innerHTML = '';
  for (const [k, v] of entries) {
    const dt = document.createElement('dt');
    dt.textContent = k;
    const dd = document.createElement('dd');
    dd.textContent = String(v);
    el.append(dt, dd);
  }
}

// ---- 1. Environment & Standalone Check ----
function checkEnvironment() {
  const standaloneMedia = window.matchMedia && window.matchMedia('(display-mode: standalone)').matches;
  const standaloneIOS = window.navigator.standalone === true;
  diagnostics.standalone = Boolean(standaloneMedia || standaloneIOS);
  diagnostics.viewport = `${window.innerWidth}x${window.innerHeight} @${window.devicePixelRatio}x`;
  diagnostics.online = navigator.onLine;

  const banner = document.getElementById('install-banner');
  if (banner) banner.hidden = diagnostics.standalone;

  setBadge('badge-env', diagnostics.standalone ? 'Standalone PASS' : 'Browser Tab', diagnostics.standalone ? 'ok' : 'warn');
  renderKV('env-details', [
    ['Standalone Mode', diagnostics.standalone ? 'Yes (Home Screen)' : 'No (in browser tab)'],
    ['Viewport', diagnostics.viewport],
    ['Network', navigator.onLine ? 'Online' : 'Offline'],
    ['Wake Lock API', diagnostics.wakeLockSupported ? 'Supported' : 'Unsupported'],
    ['Touch Points', navigator.maxTouchPoints ?? 0]
  ]);
}

// ---- 2. Epoch Timer + Wake Lock ----
let timerRunning = false;
let segmentEndEpochMs = 0;
let timerIntervalId = null;
let wakeLockSentinel = null;

async function acquireWakeLock(reason) {
  const logEl = document.getElementById('wakelock-log');
  if (!('wakeLock' in navigator)) {
    setBadge('badge-wakelock', 'Unsupported', 'fail');
    logEl.textContent = 'navigator.wakeLock is not available in this browser.';
    return;
  }
  try {
    wakeLockSentinel = await navigator.wakeLock.request('screen');
    diagnostics.wakeLockAcquisitions += 1;
    setBadge('badge-wakelock', 'Held PASS', 'ok');
    logEl.textContent = `Wake Lock held (${reason}; acquisitions=${diagnostics.wakeLockAcquisitions}, releases=${diagnostics.wakeLockReleases})`;
    wakeLockSentinel.addEventListener('release', () => {
      diagnostics.wakeLockReleases += 1;
      wakeLockSentinel = null;
      if (timerRunning && document.visibilityState === 'visible') {
        setBadge('badge-wakelock', 'Released', 'warn');
      }
      logEl.textContent = `Wake Lock released (acquisitions=${diagnostics.wakeLockAcquisitions}, releases=${diagnostics.wakeLockReleases})`;
    });
  } catch (err) {
    setBadge('badge-wakelock', 'Error', 'fail');
    logEl.textContent = `Wake Lock failed: ${err.name} — ${err.message}`;
  }
}

async function releaseWakeLock() {
  if (wakeLockSentinel) {
    try { await wakeLockSentinel.release(); } catch (_) {}
    wakeLockSentinel = null;
  }
}

function formatMs(ms) {
  const overtime = ms < 0;
  const totalSec = overtime ? Math.floor(Math.abs(ms) / 1000) : Math.ceil(ms / 1000);
  const mins = String(Math.floor(totalSec / 60)).padStart(2, '0');
  const secs = String(totalSec % 60).padStart(2, '0');
  return overtime ? `+${mins}:${secs}` : `${mins}:${secs}`;
}

function tickTimer() {
  if (!timerRunning) return;
  const remaining = segmentEndEpochMs - Date.now();
  document.getElementById('timer-display').textContent = formatMs(remaining);
}

function initTimerControls() {
  const startBtn = document.getElementById('btn-timer-start');
  const stopBtn = document.getElementById('btn-timer-stop');

  startBtn.addEventListener('click', async () => {
    timerRunning = true;
    segmentEndEpochMs = Date.now() + 120_000;
    startBtn.disabled = true;
    stopBtn.disabled = false;
    tickTimer();
    clearInterval(timerIntervalId);
    timerIntervalId = setInterval(tickTimer, 250);
    await acquireWakeLock('timer start');
    await playCue('chime');
  });

  stopBtn.addEventListener('click', async () => {
    timerRunning = false;
    clearInterval(timerIntervalId);
    startBtn.disabled = false;
    stopBtn.disabled = true;
    document.getElementById('timer-display').textContent = '02:00';
    await releaseWakeLock();
    setBadge('badge-wakelock', 'Idle', 'warn');
  });

  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && timerRunning) {
      tickTimer();
      acquireWakeLock('visibility resume');
    }
  });
}

// ---- 3. Exact Web Audio PCM Synthesis (ported from ChimeAudioEngine.kt) ----
let audioCtx = null;

function ensureAudioContext() {
  if (!audioCtx) {
    const Ctx = window.AudioContext || window.webkitAudioContext;
    if (!Ctx) return null;
    audioCtx = new Ctx();
  }
  return audioCtx;
}

function notesForCue(cue, isChristmas) {
  const SLEIGH = (freq, startMs, durationMs, gain) => ({ freq, startMs, durationMs, gain, sleigh: true });
  const NOTE = (freq, startMs, durationMs, gain) => ({ freq, startMs, durationMs, gain, sleigh: false });

  if (cue === 'starPop') {
    if (isChristmas) {
      return [
        NOTE(659.25, 0, 140, 0.40), NOTE(659.25, 110, 140, 0.40),
        NOTE(783.99, 220, 200, 0.44), NOTE(1046.50, 330, 380, 0.44),
        SLEIGH(2349.32, 0, 120, 0.17), SLEIGH(2637.02, 110, 130, 0.18),
        SLEIGH(3135.96, 220, 190, 0.18), SLEIGH(3520.00, 330, 260, 0.16)
      ];
    }
    return [
      NOTE(587.33, 0, 150, 0.40), NOTE(783.99, 95, 170, 0.42),
      NOTE(987.77, 190, 200, 0.44), NOTE(1174.66, 290, 380, 0.42)
    ];
  }
  if (cue === 'overtime') {
    return [NOTE(587.33, 0, 260, 0.34), NOTE(440.00, 170, 380, 0.34)];
  }
  if (cue === 'celebration') {
    const base = [
      NOTE(523.25, 0, 180, 0.42), NOTE(659.25, 130, 180, 0.42),
      NOTE(783.99, 260, 180, 0.44), NOTE(1046.50, 390, 220, 0.46),
      NOTE(987.77, 560, 180, 0.42), NOTE(1046.50, 700, 620, 0.48),
      NOTE(1318.51, 700, 620, 0.30)
    ];
    return isChristmas
      ? base.concat([SLEIGH(2637.02, 0, 140, 0.17), SLEIGH(3135.96, 260, 200, 0.20), SLEIGH(3520.00, 700, 320, 0.20)])
      : base;
  }
  const chime = [NOTE(523.25, 0, 260, 0.42), NOTE(659.25, 110, 300, 0.44), NOTE(783.99, 220, 420, 0.45)];
  return isChristmas ? chime.concat([SLEIGH(2093.0, 120, 140, 0.14), SLEIGH(2637.0, 230, 170, 0.14)]) : chime;
}

function synthesizePCM(notes) {
  const totalMs = notes.reduce((acc, n) => Math.max(acc, n.startMs + n.durationMs), 400);
  const totalSamples = Math.floor(((totalMs + 40) * SAMPLE_RATE) / 1000);
  const buffer = new Float32Array(totalSamples);

  for (const note of notes) {
    const startSample = Math.floor((note.startMs * SAMPLE_RATE) / 1000);
    const durSamples = Math.floor((note.durationMs * SAMPLE_RATE) / 1000);
    for (let i = 0; i < durSamples; i++) {
      const idx = startSample + i;
      if (idx >= totalSamples) break;
      const t = i / SAMPLE_RATE;
      let wave;
      if (note.sleigh) {
        const attack = Math.min(i / (SAMPLE_RATE * 0.004), 1.0);
        const decay = Math.exp(-t * 14.5);
        const shimmer = 0.72 + 0.28 * Math.sin(2 * Math.PI * 32.0 * t);
        const partials =
          Math.sin(2 * Math.PI * note.freq * t) +
          0.65 * Math.sin(2 * Math.PI * note.freq * 1.498 * t) +
          0.45 * Math.sin(2 * Math.PI * note.freq * 2.13 * t) +
          0.28 * Math.sin(2 * Math.PI * note.freq * 2.76 * t);
        wave = partials * shimmer * attack * decay * note.gain * 0.48;
      } else {
        const attack = Math.min(i / (SAMPLE_RATE * 0.012), 1.0);
        const decay = Math.exp(-t * 6.5);
        const tone =
          Math.sin(2 * Math.PI * note.freq * t) +
          0.28 * Math.sin(2 * Math.PI * note.freq * 2.0 * t) * Math.exp(-t * 10.0) +
          0.10 * Math.sin(2 * Math.PI * note.freq * 3.0 * t) * Math.exp(-t * 15.0);
        wave = tone * attack * decay * note.gain;
      }
      buffer[idx] = Math.max(-0.95, Math.min(0.95, buffer[idx] + wave));
    }
  }
  return buffer;
}

async function playCue(cue) {
  const logEl = document.getElementById('audio-log');
  const ctx = ensureAudioContext();
  if (!ctx) {
    setBadge('badge-audio', 'Unsupported', 'fail');
    logEl.textContent = 'Web Audio API unavailable.';
    return;
  }
  try {
    if (ctx.state === 'suspended') {
      await ctx.resume();
    }
    const isChristmas = document.getElementById('toggle-christmas').checked;
    const pcm = synthesizePCM(notesForCue(cue, isChristmas));
    const audioBuf = ctx.createBuffer(1, pcm.length, SAMPLE_RATE);
    audioBuf.copyToChannel(pcm, 0);
    const src = ctx.createBufferSource();
    src.buffer = audioBuf;
    src.connect(ctx.destination);
    src.start();

    diagnostics.audioState = ctx.state;
    if (!diagnostics.audioPlayedCues.includes(cue)) diagnostics.audioPlayedCues.push(cue);
    setBadge('badge-audio', 'Unlocked PASS', 'ok');
    logEl.textContent = `Played "${cue}" (christmas=${isChristmas}, AudioContext=${ctx.state}, sr=${ctx.sampleRate}Hz)`;
  } catch (err) {
    setBadge('badge-audio', 'Error', 'fail');
    logEl.textContent = `Audio failed: ${err.message}`;
  }
}

function initAudioControls() {
  document.querySelectorAll('[data-cue]').forEach((btn) => {
    btn.addEventListener('click', () => playCue(btn.dataset.cue));
  });
}

// ---- 4. Service Worker & IndexedDB Vault ----
function openVaultDb() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(IDB_NAME, 1);
    req.onupgradeneeded = () => {
      if (!req.result.objectStoreNames.contains(IDB_STORE)) {
        req.result.createObjectStore(IDB_STORE);
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

async function idbGet(key) {
  const db = await openVaultDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(IDB_STORE, 'readonly');
    const req = tx.objectStore(IDB_STORE).get(key);
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

async function idbSet(key, val) {
  const db = await openVaultDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(IDB_STORE, 'readwrite');
    tx.objectStore(IDB_STORE).put(val, key);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}

async function refreshStorageStatus() {
  if ('storage' in navigator && navigator.storage.persist) {
    try {
      const already = await navigator.storage.persisted();
      diagnostics.storagePersisted = already || (await navigator.storage.persist());
    } catch (_) {
      diagnostics.storagePersisted = false;
    }
  }
  if ('storage' in navigator && navigator.storage.estimate) {
    try {
      const est = await navigator.storage.estimate();
      diagnostics.storageUsageBytes = est.usage ?? null;
      diagnostics.storageQuotaBytes = est.quota ?? null;
    } catch (_) {}
  }

  const stars = (await idbGet('stars')) ?? 0;
  diagnostics.indexedDbStars = stars;
  document.getElementById('stars-count').textContent = `${stars} ★ saved in IndexedDB`;

  const swOk = diagnostics.serviceWorker === 'active';
  setBadge('badge-storage', swOk ? 'Offline Ready PASS' : diagnostics.serviceWorker, swOk ? 'ok' : 'warn');
  renderKV('storage-details', [
    ['Service Worker', diagnostics.serviceWorker],
    ['Persistent Storage', diagnostics.storagePersisted === null ? 'API unavailable' : String(diagnostics.storagePersisted)],
    ['Quota Estimate', diagnostics.storageQuotaBytes ? `${Math.round(diagnostics.storageQuotaBytes / 1024 / 1024)} MB` : 'n/a']
  ]);
}

async function initStorageAndSW() {
  if ('serviceWorker' in navigator) {
    try {
      const reg = await navigator.serviceWorker.register('./sw.js');
      diagnostics.serviceWorker = reg.active ? 'active' : 'installing';
      await navigator.serviceWorker.ready;
      diagnostics.serviceWorker = 'active';
    } catch (err) {
      diagnostics.serviceWorker = `failed (${err.message})`;
    }
  } else {
    diagnostics.serviceWorker = 'unsupported';
  }

  document.getElementById('btn-add-star').addEventListener('click', async () => {
    const next = ((await idbGet('stars')) ?? 0) + 1;
    await idbSet('stars', next);
    await refreshStorageStatus();
    await playCue('starPop');
  });

  document.getElementById('btn-reset-stars').addEventListener('click', async () => {
    await idbSet('stars', 0);
    await refreshStorageStatus();
  });

  await refreshStorageStatus();
}

// ---- 5. Touch Canvas & Drag-to-Reorder ----
function initCanvas() {
  const canvas = document.getElementById('sketch-canvas');
  const ctx = canvas.getContext('2d');
  const logEl = document.getElementById('canvas-log');
  const strokes = [];
  let activeStroke = null;
  let lastCssW = 0;
  let lastCssH = 0;
  let lastDpr = 0;

  function ensureCanvasReady() {
    const rect = canvas.getBoundingClientRect();
    const cssW = Math.round(rect.width);
    const cssH = Math.round(rect.height);
    const dpr = window.devicePixelRatio || 1;
    if (cssW <= 0 || cssH <= 0) return false;
    if (cssW !== lastCssW || cssH !== lastCssH || dpr !== lastDpr) {
      lastCssW = cssW;
      lastCssH = cssH;
      lastDpr = dpr;
      canvas.width = Math.max(1, Math.round(cssW * dpr));
      canvas.height = Math.max(1, Math.round(cssH * dpr));
      diagnostics.canvasRect = `${cssW}x${cssH}`;
      diagnostics.canvasBacking = `${canvas.width}x${canvas.height}`;
      redrawAll();
    }
    return true;
  }

  function redrawAll() {
    if (lastCssW <= 0 || lastCssH <= 0) return;
    ctx.setTransform(lastDpr, 0, 0, lastDpr, 0, 0);
    ctx.clearRect(0, 0, lastCssW, lastCssH);
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    ctx.lineWidth = 6;
    ctx.strokeStyle = '#246135';
    ctx.fillStyle = '#246135';

    for (const pts of strokes) {
      if (pts.length === 0) continue;
      if (pts.length === 1) {
        ctx.beginPath();
        ctx.arc(pts[0].x * lastCssW, pts[0].y * lastCssH, 3, 0, Math.PI * 2);
        ctx.fill();
      } else {
        ctx.beginPath();
        ctx.moveTo(pts[0].x * lastCssW, pts[0].y * lastCssH);
        for (let i = 1; i < pts.length; i++) {
          ctx.lineTo(pts[i].x * lastCssW, pts[i].y * lastCssH);
        }
        ctx.stroke();
      }
    }
  }

  if (typeof ResizeObserver !== 'undefined') {
    new ResizeObserver(() => ensureCanvasReady()).observe(canvas);
  }
  window.addEventListener('resize', ensureCanvasReady);
  requestAnimationFrame(ensureCanvasReady);

  function normalizedPoint(ev) {
    const r = canvas.getBoundingClientRect();
    const w = Math.max(1, r.width);
    const h = Math.max(1, r.height);
    return {
      x: Math.max(0, Math.min(1, (ev.clientX - r.left) / w)),
      y: Math.max(0, Math.min(1, (ev.clientY - r.top) / h))
    };
  }

  diagnostics.canvasMoveEvents = 0;

  canvas.addEventListener('pointerdown', (ev) => {
    ev.preventDefault();
    ensureCanvasReady();
    try { canvas.setPointerCapture(ev.pointerId); } catch (_) {}
    const p = normalizedPoint(ev);
    activeStroke = [p];
    strokes.push(activeStroke);
    diagnostics.canvasStrokes = strokes.length;
    redrawAll();
    logEl.textContent = `Strokes: ${strokes.length} (${diagnostics.canvasRect || 'measuring'})`;
    setBadge('badge-touch', 'Touch Active PASS', 'ok');
  });

  canvas.addEventListener('pointermove', (ev) => {
    if (!activeStroke) return;
    ev.preventDefault();
    const coalesced = typeof ev.getCoalescedEvents === 'function' ? ev.getCoalescedEvents() : [ev];
    const events = coalesced && coalesced.length > 0 ? coalesced : [ev];
    for (const item of events) {
      activeStroke.push(normalizedPoint(item));
    }
    diagnostics.canvasMoveEvents += 1;
    redrawAll();
  });

  const endStroke = () => { activeStroke = null; };
  canvas.addEventListener('pointerup', endStroke);
  canvas.addEventListener('pointercancel', endStroke);

  document.getElementById('btn-clear-canvas').addEventListener('click', () => {
    strokes.length = 0;
    activeStroke = null;
    diagnostics.canvasStrokes = 0;
    diagnostics.canvasMoveEvents = 0;
    redrawAll();
    logEl.textContent = 'Strokes: 0';
  });
}

function initReorderList() {
  const list = document.getElementById('reorder-list');
  let activeItem = null;

  list.querySelectorAll('.drag-handle').forEach((handle) => {
    handle.addEventListener('pointerdown', (ev) => {
      ev.preventDefault();
      handle.setPointerCapture(ev.pointerId);
      activeItem = handle.closest('.reorder-item');
      activeItem.classList.add('dragging');
    });

    handle.addEventListener('pointermove', (ev) => {
      if (!activeItem) return;
      ev.preventDefault();
      const items = Array.from(list.children).filter((el) => el !== activeItem);
      for (const sibling of items) {
        const rect = sibling.getBoundingClientRect();
        const midY = rect.top + rect.height / 2;
        if (ev.clientY < midY && sibling.compareDocumentPosition(activeItem) & Node.DOCUMENT_POSITION_FOLLOWING) {
          list.insertBefore(activeItem, sibling);
          diagnostics.reorderSwaps += 1;
          setBadge('badge-touch', 'Touch Active PASS', 'ok');
          break;
        }
        if (ev.clientY > midY && sibling.compareDocumentPosition(activeItem) & Node.DOCUMENT_POSITION_PRECEDING) {
          list.insertBefore(activeItem, sibling.nextSibling);
          diagnostics.reorderSwaps += 1;
          setBadge('badge-touch', 'Touch Active PASS', 'ok');
          break;
        }
      }
    });

    const endDrag = () => {
      if (activeItem) activeItem.classList.remove('dragging');
      activeItem = null;
    };
    handle.addEventListener('pointerup', endDrag);
    handle.addEventListener('pointercancel', endDrag);
  });
}

// ---- 6. Copy Diagnostics Report ----
function initCopyReport() {
  const btn = document.getElementById('btn-copy-report');
  const logEl = document.getElementById('copy-log');
  btn.addEventListener('click', async () => {
    diagnostics.timestamp = new Date().toISOString();
    diagnostics.online = navigator.onLine;
    const text = JSON.stringify(diagnostics, null, 2);
    try {
      await navigator.clipboard.writeText(text);
      logEl.textContent = 'Copied diagnostics JSON to clipboard!';
    } catch (_) {
      logEl.textContent = text;
    }
  });
}

window.addEventListener('online', checkEnvironment);
window.addEventListener('offline', checkEnvironment);
window.addEventListener('resize', checkEnvironment);

checkEnvironment();
initTimerControls();
initAudioControls();
initStorageAndSW();
initCanvas();
initReorderList();
initCopyReport();
