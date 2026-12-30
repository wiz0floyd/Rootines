import { defineConfig } from "vitest/config";
import react from "@vitejs/plugin-react";

// Node 25 ships its own `localStorage` global that shadows jsdom's and has no working methods
const execArgv = Number(process.versions.node.split(".")[0]) >= 25 ? ["--no-experimental-webstorage"] : [];

export default defineConfig({
  plugins: [react()],
  test: {
    environment: "jsdom",
    globals: true,
    setupFiles: ["./src/testSetup.ts"],
    include: ["src/**/*.test.{ts,tsx}"],
    poolOptions: { forks: { execArgv } }
  }
});
