// Plaintext OCR purge run: dry run, field-only deletion and cleanup, with a fake Admin SDK.
"use strict";

const assert = require("node:assert/strict");
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const DELETE = Symbol("delete");

function load({records, failRead = false, failWrite = ""}) {
  const state = {updates: [], apps: [], deleted: [], closed: 0};
  const document = ([id, data]) => ({ref: {id}, data: () => data});
  const firestore = {
    collection: name => ({select: (...fields) => ({get: async () => {
      if (failRead) throw new Error("read failed");
      state.query = {name, fields};
      return {docs: Object.entries(records).map(document)};
    }})}),
    bulkWriter: () => ({
      update: async (ref, value) => {
        if (ref.id === failWrite) throw new Error("write failed");
        state.updates.push([ref.id, value]);
      },
      close: async () => { state.closed++; },
    }),
  };
  const modules = {
    "firebase-admin/app": {
      initializeApp: (options, name) => { state.apps.push(options); return {name}; },
      deleteApp: async app => { state.deleted.push(app.name); },
    },
    "firebase-admin/firestore": {getFirestore: () => firestore, FieldValue: {delete: () => DELETE}},
  };
  const exports = {};
  const module = {exports};
  const source = fs.readFileSync(path.join(__dirname, "scripts/purgePlaintextOcr.js"), "utf8");
  vm.compileFunction(source, ["require", "module", "exports", "console"])(
      name => modules[name], module, exports, {log: () => {}, error: () => {}});
  return {...module.exports, state};
}

const records = {
  plain: {},
  text: {ocr_text: "private"},
  flags: {ocr_successful: false, ocr_confidence: 0},
};

test("a dry run counts affected records and writes nothing", async () => {
  const {purge, state} = load({records});
  assert.equal(await purge({projectId: "demo-ocr", apply: false}), 2);
  assert.deepEqual(state.updates, []);
  assert.deepEqual(state.query, {name: "files", fields: ["ocr_text", "ocr_confidence", "ocr_successful"]});
  assert.deepEqual(state.apps, [{projectId: "demo-ocr"}]);
  assert.equal(state.deleted.length, 1);
});

test("applying deletes only the three OCR fields from affected records", async () => {
  const {purge, state} = load({records});
  assert.equal(await purge({projectId: "demo-ocr", apply: true}), 2);
  const removed = {ocr_text: DELETE, ocr_confidence: DELETE, ocr_successful: DELETE};
  assert.deepEqual(state.updates, [["text", removed], ["flags", removed]]);
  assert.equal(state.closed, 1);
  assert.equal(state.deleted.length, 1);
});

test("a failed read still releases the app and reports the failure", async () => {
  const {purge, state} = load({records, failRead: true});
  await assert.rejects(purge({projectId: "demo-ocr", apply: true}), /read failed/);
  assert.equal(state.deleted.length, 1);
});

test("missing or flag-like values are refused before anything runs", () => {
  const {parseArgs} = load({records});
  for (const args of [[], ["--project"], ["--project", "--apply"], ["--apply", "--project", "demo"],
    ["--project", "demo", "--apply", "--confirm-project"]]) {
    assert.throws(() => parseArgs(args), /requires a value/, args.join(" "));
  }
});

test("a failed write is reported instead of claiming everything was removed", async () => {
  const {purge, state} = load({records, failWrite: "text"});
  await assert.rejects(purge({projectId: "demo-ocr", apply: true}), /1 of 2 file record\(s\) still contain/);
  assert.equal(state.updates.length, 1);
  assert.equal(state.deleted.length, 1);
});
