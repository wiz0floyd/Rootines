# Phase 0 Spike S1: Real iPhone/iPad Safari PWA Validation Harness

This zero-build static PWA validates the core iOS Safari & Android Chrome capabilities required for Rootines **before** starting Phase 1 implementation.

## What It Tests

1. **Home-Screen Standalone Install & Safe Areas** (`display: standalone`, `navigator.standalone`, Dynamic Island / notch / home-bar insets).
2. **Screen Wake Lock + Foreground Wall-Clock Timer** (`navigator.wakeLock.request('screen')`, automatic re-acquisition on `visibilitychange`, zero drift via `segmentEndEpochMs - Date.now()`).
3. **Web Audio Marimba & Sleigh-Bell Synthesis** — exact 22.05 kHz harmonic PCM synthesis ported from `ChimeAudioEngine.kt` (tests iOS gesture unlock + hardware mute switch behavior).
4. **Offline Service Worker & `IndexedDB` Vault Durability** — verifies `sw.js` offline launch (Airplane Mode) and `navigator.storage.persist()` + persisted stars across force-quit.
5. **Touch Drawing Canvas & Drag-to-Reorder** — verifies `touch-action: none` prevents Safari's edge-swipe-back and pull-to-refresh from hijacking a 4-year-old's drawing or card dragging.

## 3-Minute Physical iPhone/iPad Test Protocol

> **HTTPS Required:** iOS Safari requires HTTPS for Service Workers, Web App Manifests, and Screen Wake Lock.

1. Serve `spikes/phase0-safari-pwa/` over HTTPS (e.g., push branch and deploy the folder via Cloudflare Pages, Vercel, Netlify Drop, or GitHub Pages).
2. Open the HTTPS URL in **iPhone/iPad Safari**.
3. Tap **Share → Add to Home Screen → Add**, then **close Safari** and launch **Rootines Spike** from the Home Screen icon.
4. Confirm Card 1 switches from `Browser Tab` to **`Standalone PASS`**.
5. In Card 2, tap **Start 2m Timer + Wake Lock** → confirm **`Held PASS`**, switch to another app for 10 seconds, return, and confirm Wake Lock re-acquires and the countdown stayed accurate.
6. In Card 3, tap each chime with the iPhone mute switch OFF and ON to verify volume and warmth.
7. In Card 4, tap **+1 ★ Save** a few times, **force-quit** the PWA from the app switcher, turn on **Airplane Mode**, reopen from Home Screen, and confirm the app boots offline with the exact star count intact.
8. In Card 5, draw all the way to the left and right edges of the canvas and drag the 3 step handles up and down.
9. Tap **Copy JSON Report** in Card 6 to capture your device's exact capability results.
