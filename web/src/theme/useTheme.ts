import { useEffect, useState } from "react";
import {
  ALL_THEME_KEYS,
  THEME_TOKENS,
  resolveThemeKey,
  type ThemeKey
} from "@rootines/domain";

const STORAGE_KEY = "rootines.theme";

function readInitialTheme(): ThemeKey {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (raw && (ALL_THEME_KEYS as readonly string[]).includes(raw)) {
      return raw as ThemeKey;
    }
    if (
      typeof window.matchMedia === "function" &&
      window.matchMedia("(prefers-color-scheme: dark)").matches
    ) {
      return "bedtime-dark";
    }
  } catch {
    // Fallback to daylight when storage is unavailable
  }
  return "daylight";
}

export function useTheme() {
  const [themeKey, setThemeKey] = useState<ThemeKey>(readInitialTheme);
  const tokens = THEME_TOKENS[themeKey];

  useEffect(() => {
    document.documentElement.dataset.theme = themeKey;
    const metaTheme = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]');
    if (metaTheme) {
      metaTheme.content = tokens.themeColor;
    }
    try {
      window.localStorage.setItem(STORAGE_KEY, themeKey);
    } catch {
      // Ignore private-mode storage failures
    }
  }, [themeKey, tokens.themeColor]);

  const toggleDark = () => {
    setThemeKey((current) => {
      const cur = THEME_TOKENS[current];
      return resolveThemeKey({ isDark: !cur.isDark, isChristmas: cur.isChristmas });
    });
  };

  const toggleChristmas = () => {
    setThemeKey((current) => {
      const cur = THEME_TOKENS[current];
      return resolveThemeKey({ isDark: cur.isDark, isChristmas: !cur.isChristmas });
    });
  };

  return {
    themeKey,
    tokens,
    setThemeKey,
    toggleDark,
    toggleChristmas
  };
}
