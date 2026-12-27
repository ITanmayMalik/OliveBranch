// Web server settings: loads temporary env files with fake values, never the project's own.
import { afterEach, expect, it } from "vitest";
import { execFileSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { pathToFileURL } from "node:url";

const folders = [];
afterEach(() => folders.splice(0).forEach((folder) => rmSync(folder, { recursive: true, force: true })));

// Runs a copy of the loader in a child process so this process's environment is never touched.
function load(files, environment = {}) {
  const root = mkdtempSync(join(tmpdir(), "olive-env-"));
  folders.push(root);
  mkdirSync(join(root, "server"));
  const loader = join(root, "server", "serverEnvironment.mjs");
  copyFileSync(resolve(import.meta.dirname, "serverEnvironment.mjs"), loader);
  for (const [name, text] of Object.entries(files)) writeFileSync(join(root, name), text);
  const code = `await import(${JSON.stringify(pathToFileURL(loader).href)});
    process.stdout.write(JSON.stringify(Object.fromEntries(
      Object.entries(process.env).filter(([name]) => name.startsWith("OLIVE_FAKE_")))));`;
  return JSON.parse(
    execFileSync(process.execPath, ["--input-type=module", "-e", code], {
      cwd: tmpdir(),
      env: { SystemRoot: process.env.SystemRoot, ...environment },
      encoding: "utf8",
    }),
  );
}

it("prefers the host environment, then .env.local, then .env", () => {
  const files = {
    ".env.local": "OLIVE_FAKE_BOTH=local\nOLIVE_FAKE_HOSTED=local\n",
    ".env": "OLIVE_FAKE_BOTH=shared\nOLIVE_FAKE_HOSTED=shared\nOLIVE_FAKE_SHARED=shared\n",
  };
  expect(load(files, { OLIVE_FAKE_HOSTED: "host" })).toEqual({
    OLIVE_FAKE_BOTH: "local",
    OLIVE_FAKE_HOSTED: "host",
    OLIVE_FAKE_SHARED: "shared",
  });
});

it("starts when either or both settings files are missing", () => {
  expect(load({})).toEqual({});
  expect(load({ ".env": "OLIVE_FAKE_ONLY=shared\n" })).toEqual({ OLIVE_FAKE_ONLY: "shared" });
  expect(load({ ".env.local": "OLIVE_FAKE_ONLY=local\n" })).toEqual({ OLIVE_FAKE_ONLY: "local" });
});
