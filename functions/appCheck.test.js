const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

// The in-memory harness drops call options, so this reads how each function is declared.
test("every callable function refuses requests without App Check", () => {
  const source = path.join(__dirname, "src");
  const open = [];
  for (const name of fs.readdirSync(source).filter(file => file.endsWith(".js"))) {
    const code = fs.readFileSync(path.join(source, name), "utf8");
    // Options can span several lines, so everything before the handler counts.
    for (const [, exported, options] of code.matchAll(/^exports\.(\w+) = onCall\(([\s\S]*?)(?:async\b|;$)/gm)) {
      const shared = /^(?:\{\.\.\.)?(\w+)/.exec(options)?.[1];
      const declared = shared && new RegExp(`const ${shared} = \\{[^\\n]*enforceAppCheck: true`).test(code);
      if (!declared && !options.includes("enforceAppCheck: true")) open.push(exported);
    }
  }
  assert.deepEqual(open, []);
});
