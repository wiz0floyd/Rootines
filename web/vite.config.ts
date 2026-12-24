import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import { VitePWA } from "vite-plugin-pwa";
import { APP_IDENTITY, THEME_TOKENS } from "@rootines/domain";

export default defineConfig({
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
        start_url: "/",
        scope: "/",
        display: "standalone",
        orientation: "any",
        background_color: THEME_TOKENS.daylight.paper,
        theme_color: THEME_TOKENS.daylight.themeColor,
        icons: [
          {
            src: "/icons/icon-192.png",
            sizes: "192x192",
            type: "image/png",
            purpose: "any maskable"
          },
          {
            src: "/icons/icon-512.png",
            sizes: "512x512",
            type: "image/png",
            purpose: "any maskable"
          }
        ]
      },
      workbox: {
        globPatterns: ["**/*.{js,css,html,ico,png,svg,woff2}"],
        navigateFallback: "/index.html"
      }
    })
  ]
});
