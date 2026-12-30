import { execFileSync } from "node:child_process";
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import { VitePWA } from "vite-plugin-pwa";
import { APP_IDENTITY, THEME_TOKENS } from "@rootines/domain";
import packageJson from "./package.json";
import { SPIKE_S1_DENYLIST_REGEX, resolvePwaPaths } from "./pwaBasePath";

const pwa = resolvePwaPaths(process.env.VITE_BASE_PATH);

function readCommit(): string {
  try {
    return execFileSync("git", ["rev-parse", "--short=7", "HEAD"], { encoding: "utf8" }).trim();
  } catch {
    return "unknown";
  }
}

export default defineConfig({
  base: pwa.base,
  define: { __APP_VERSION__: JSON.stringify(`${packageJson.version} (${readCommit()})`) },
  plugins: [
    react(),
    VitePWA({
      registerType: "autoUpdate",
      injectRegister: "auto",
      strategies: "generateSW",
      manifestFilename: "manifest.webmanifest",
      includeAssets: [
        "icons/apple-touch-icon.png",
        "icons/icon-192.png",
        "icons/icon-512.png"
      ],
      manifest: {
        id: APP_IDENTITY.reverseDnsId,
        name: APP_IDENTITY.appName,
        short_name: APP_IDENTITY.shortName,
        description: APP_IDENTITY.tagline,
        start_url: pwa.startUrl,
        scope: pwa.scope,
        display: "standalone",
        orientation: "any",
        background_color: THEME_TOKENS.daylight.paper,
        theme_color: THEME_TOKENS.daylight.themeColor,
        icons: [
          {
            src: pwa.icon192,
            sizes: "192x192",
            type: "image/png",
            purpose: "any"
          },
          {
            src: pwa.icon192,
            sizes: "192x192",
            type: "image/png",
            purpose: "maskable"
          },
          {
            src: pwa.icon512,
            sizes: "512x512",
            type: "image/png",
            purpose: "any"
          },
          {
            src: pwa.icon512,
            sizes: "512x512",
            type: "image/png",
            purpose: "maskable"
          }
        ]
      },
      workbox: {
        importScripts: ["push-sw.js"],
        globPatterns: ["**/*.{js,css,html,ico,png,svg,webp,woff2,ttf}"],
        navigateFallback: pwa.navigateFallback,
        navigateFallbackDenylist: [SPIKE_S1_DENYLIST_REGEX]
      }
    })
  ]
});
