import { describe, expect, it } from "vitest";
import {
  SPIKE_S1_DENYLIST_REGEX,
  normalizeBasePath,
  resolvePwaPaths
} from "../../pwaBasePath";

describe("normalizeBasePath", () => {
  it.each([undefined, "", "   ", "\t\n", "/", "///", " / "])(
    "normalizes %j to root path '/'",
    (input) => {
      expect(normalizeBasePath(input)).toBe("/");
    }
  );

  it.each(["/Rootines", "Rootines", "/Rootines/", "//Rootines//", " /Rootines/ "])(
    "normalizes %j to '/Rootines/'",
    (input) => {
      expect(normalizeBasePath(input)).toBe("/Rootines/");
    }
  );

  it("normalizes nested subpath values with single leading and trailing slashes", () => {
    expect(normalizeBasePath("apps/rootines")).toBe("/apps/rootines/");
    expect(normalizeBasePath("//apps/rootines///")).toBe("/apps/rootines/");
  });
});

describe("resolvePwaPaths", () => {
  it.each([undefined, "", "   ", "/"])(
    "resolves root-relative PWA paths when base is %j",
    (input) => {
      expect(resolvePwaPaths(input)).toEqual({
        base: "/",
        startUrl: "/",
        scope: "/",
        navigateFallback: "/index.html",
        icon192: "/icons/icon-192.png",
        icon512: "/icons/icon-512.png"
      });
    }
  );

  it.each(["/Rootines", "Rootines", "/Rootines/", "//Rootines//"])(
    "resolves subpath-prefixed PWA paths when base is %j",
    (input) => {
      expect(resolvePwaPaths(input)).toEqual({
        base: "/Rootines/",
        startUrl: "/Rootines/",
        scope: "/Rootines/",
        navigateFallback: "/Rootines/index.html",
        icon192: "/Rootines/icons/icon-192.png",
        icon512: "/Rootines/icons/icon-512.png"
      });
    }
  );
});

describe("SPIKE_S1_DENYLIST_REGEX", () => {
  it.each([
    "/Rootines/spike-s1",
    "/Rootines/spike-s1/",
    "/Rootines/spike-s1/index.html",
    "/spike-s1/"
  ])("matches Spike S1 path %s", (path) => {
    expect(SPIKE_S1_DENYLIST_REGEX.test(path)).toBe(true);
  });

  it.each(["/Rootines/", "/Rootines/index.html", "/Rootines/spike-s10/"])(
    "does not match non-Spike-S1 path %s",
    (path) => {
      expect(SPIKE_S1_DENYLIST_REGEX.test(path)).toBe(false);
    }
  );
});
