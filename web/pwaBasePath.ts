export interface PwaPaths {
  base: string;
  startUrl: string;
  scope: string;
  navigateFallback: string;
  icon192: string;
  icon512: string;
}

/**
 * Prevents the root PWA service worker from intercepting navigation requests
 * to the preserved Spike S1 harness hosted under `<base>/spike-s1/`.
 */
export const SPIKE_S1_DENYLIST_REGEX = /\/spike-s1(\/|$)/;

export function normalizeBasePath(raw?: string): string {
  const trimmed = (raw ?? "").trim().replace(/^\/+|\/+$/g, "");
  return trimmed.length === 0 ? "/" : `/${trimmed}/`;
}

export function resolvePwaPaths(rawBase?: string): PwaPaths {
  const base = normalizeBasePath(rawBase);
  return {
    base,
    startUrl: base,
    scope: base,
    navigateFallback: `${base}index.html`,
    icon192: `${base}icons/icon-192.png`,
    icon512: `${base}icons/icon-512.png`
  };
}
