import { defineConfig } from "@playwright/test";

/**
 * Two browsers against a real Supabase stack. Start one with `supabase start` (a local stack, never
 * the production project), then set SUPABASE_URL and SUPABASE_ANON_KEY and run
 * `pnpm --filter @rootines/web test:e2e:cloud`.
 */
const PORT = 4274;

export default defineConfig({
  testDir: "./e2e-cloud",
  fullyParallel: true,
  workers: 4,
  timeout: 60_000,
  expect: { timeout: 15_000 },
  reporter: "list",
  use: { baseURL: `http://127.0.0.1:${PORT}`, trace: "retain-on-failure" },
  webServer: {
    command: `npx vite build --outDir dist-cloud && npx vite preview --outDir dist-cloud --host 127.0.0.1 --port ${PORT} --strictPort`,
    url: `http://127.0.0.1:${PORT}`,
    timeout: 90_000,
    env: {
      VITE_SUPABASE_URL: process.env.SUPABASE_URL ?? "",
      VITE_SUPABASE_ANON_KEY: process.env.SUPABASE_ANON_KEY ?? ""
    }
  }
});
