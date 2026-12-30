const test = require("node:test");
const assert = require("node:assert/strict");
const {readFileSync, existsSync} = require("node:fs");
const path = require("node:path");
const root = path.resolve(__dirname, "../..");
const read = file => readFileSync(path.join(root, file), "utf8");

test("tour source, published bundle and manifests do not claim encrypted location or server-blind sign-in", () => {
  const html = read("website/olive-tour/index.html");
  const bundle = html.match(/src="\/tour\/assets\/([^"]+\.js)"/)[1];
  for (const file of ["presentation/tour/tour.js", "presentation/tour/SCRIPT.md", "presentation/tour/tools/lines.txt", `website/olive-tour/assets/${bundle}`]) {
    const text = read(file);
    assert.doesNotMatch(text, /location sharing is end-to-end encrypted|keeps her password out of the server|AI Coach|an AI coach/);
    assert.match(text, /last known position stays until removed/);
    assert.match(text, /Firebase Authentication receives the sign-in password/);
  }
  for (const file of ["presentation/tour/audio/manifest.json", "website/olive-tour/audio/manifest.json"]) {
    const manifest = JSON.parse(read(file));
    assert.doesNotMatch(Object.keys(manifest).join("\n"), /location sharing is end-to-end|keeps her password out|an AI coach/);
  }
});

test("published tour references only available local assets", () => {
  const html = read("website/olive-tour/index.html");
  for (const [, asset] of html.matchAll(/(?:src|href)="\/tour\/assets\/([^"]+)"/g)) {
    assert.ok(existsSync(path.join(root, "website/olive-tour/assets", asset)), asset);
  }
});

test("every changed spoken line has a recording replacement entry and no stale clip mapping", () => {
  const report = read("presentation/AUDIO-RERECORD.md");
  for (const clip of ["87ca117eb50f.ogg", "e96d2fe2c6c5.ogg", "190ed921fe7f.ogg"]) {
    assert.ok(report.includes(clip));
    for (const file of ["presentation/tour/audio/manifest.json", "website/olive-tour/audio/manifest.json"]) {
      assert.ok(!Object.values(JSON.parse(read(file))).includes(clip));
    }
  }
});

test("all five Android locales supply the safety-critical walkthrough explanations", () => {
  const locales = ["values", "values-fr", "values-es", "values-ar", "values-zh-rCN"];
  const keys = ["walkthrough_topic_cover_step_2", "walkthrough_topic_docs_step_3", "walkthrough_topic_staff_step_1", "walkthrough_topic_emergency_step_1", "walkthrough_topic_emergency_step_2", "walkthrough_topic_hotlines_step_3", "walkthrough_topic_chat_step_3"];
  const english = read("app/src/main/res/values/walkthrough.xml");
  for (const locale of locales) {
    const text = read(`app/src/main/res/${locale}/walkthrough.xml`);
    for (const key of keys) {
      const pattern = new RegExp(`<string name="${key}">([^<]+)</string>`, "g");
      const matches = [...text.matchAll(pattern)];
      assert.equal(matches.length, 1, `${locale}/${key}`);
      if (locale !== "values") assert.notEqual(matches[0][1], [...english.matchAll(pattern)][0][1]);
    }
  }
  assert.match(english, /all saved, non-deleted incidents/);
  assert.match(english, /never contacts emergency services/);
  assert.match(english, /does not connect or alert them/);
});

test("web walkthrough does not offer Safe Contacts a shared User location", () => {
  const source = read("web/src/users/shared/safe_app/WalkthroughCatalog.ts");
  assert.doesNotMatch(source, /See locations shared with you/);
  assert.match(source, /Safe Contacts on Android, not on web/);
});

test("readme and current guide disclose server-readable notes and platform limits", () => {
  for (const file of ["README.md", "docs/SAFETY-IMPLEMENTATION.md"]) {
    const text = read(file);
    for (const phrase of ["Morning Puzzles", "Park Out", "Zen", "English only", "fitness only", "planned", "server", "private notes"]) assert.ok(text.includes(phrase), `${file}: ${phrase}`);
  }
  assert.equal(read("docs/SAFETY-IMPLEMENTATION.md"), read("website/dev-guide/docs/1-start-here/1.4-safety.md"));
});
