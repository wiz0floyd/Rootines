import { execFileSync } from "node:child_process";

function git(cwd: string, ...args: string[]): string | null {
  try {
    return execFileSync("git", args, { cwd, encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }).trim();
  } catch {
    return null;
  }
}

/**
 * The version shown in Parents Corner, read from the newest `web-v*` release tag:
 * `1.2.0` on the released commit, `1.2.0 (abc1234)` after it. The version in
 * package.json is not used.
 */
export function readAppVersion(cwd: string = process.cwd()): string {
  const commit = git(cwd, "rev-parse", "--short=7", "HEAD") ?? "unknown";
  const described = git(cwd, "describe", "--tags", "--long", "--match", "web-v[0-9]*", "HEAD");
  const [, release, commitsSince] = /^web-v(.+)-(\d+)-g[0-9a-f]+$/.exec(described ?? "") ?? [];
  if (!release) return `dev (${commit})`;
  return commitsSince === "0" ? release : `${release} (${commit})`;
}
