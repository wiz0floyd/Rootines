import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { readAppVersion } from "../../buildVersion";

describe("App version from release tags (docs/features/app-version.md)", () => {
  let repo: string;

  const git = (...args: string[]): string =>
    execFileSync(
      "git",
      ["-c", "user.name=Test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false", ...args],
      { cwd: repo, encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] }
    ).trim();
  const commit = (): string => {
    git("commit", "-q", "--allow-empty", "-m", "change");
    return git("rev-parse", "--short=7", "HEAD");
  };

  beforeEach(() => {
    repo = fs.mkdtempSync(path.join(os.tmpdir(), "rootines-version-"));
    git("init", "-q");
  });
  afterEach(() => fs.rmSync(repo, { recursive: true, force: true }));

  it("AC-VER1: shows only the release number on the released commit", () => {
    commit();
    git("tag", "web-v1.2.0");
    expect(readAppVersion(repo)).toBe("1.2.0");
  });

  it("AC-VER2: adds the build hash after a release", () => {
    commit();
    git("tag", "-a", "web-v1.2.0-beta.1", "-m", "release");
    const hash = commit();
    expect(readAppVersion(repo)).toBe(`1.2.0-beta.1 (${hash})`);
  });

  it("AC-VER3: ignores newer Android tags", () => {
    commit();
    git("tag", "web-v1.2.0");
    const hash = commit();
    git("tag", "v25.0");
    expect(readAppVersion(repo)).toBe(`1.2.0 (${hash})`);
  });

  it("AC-VER4: shows dev and the hash without a web release tag", () => {
    const hash = commit();
    git("tag", "v25.0");
    expect(readAppVersion(repo)).toBe(`dev (${hash})`);
  });

  it("AC-VER4: still builds when git cannot read a checkout", () => {
    // An invalid .git file, because the temp folder can itself sit inside a git repo.
    fs.rmSync(path.join(repo, ".git"), { recursive: true, force: true });
    fs.writeFileSync(path.join(repo, ".git"), "not a repository");
    expect(readAppVersion(repo)).toBe("dev (unknown)");
  });
});
