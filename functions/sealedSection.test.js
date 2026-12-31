const test = require("node:test");
const assert = require("node:assert/strict");
const {mergeFields} = require("./src/safetyPlanPolicy");

const sealed = (text) => JSON.stringify({oliveSealed: 1, payload: text, keys: {}});
const change = (value, extra = {}) => ({key: "primary_travel", value, revision: 1, mutationId: "m2", ...extra});
const stored = (value) => ({primary_travel: {value, revision: 1, mutationId: "m1"}});

test("sealed text is saved as sent and may be longer than readable text", () => {
  const value = sealed("x".repeat(6000));
  const {fields, conflicts} = mergeFields(stored("old"), {}, [change(value)]);
  assert.equal(fields.primary_travel.value, value);
  assert.deepEqual(conflicts, []);
  assert.throws(() => mergeFields({}, {}, [change("x".repeat(4001))]));
  assert.throws(() => mergeFields({}, {}, [change(sealed("x".repeat(32000)))]));
});

test("readable text never replaces sealed text, and is returned as a conflict", () => {
  const old = sealed("a");
  const extra = {writerId: "w", clientSequence: 3};
  const writer = {primary_travel: {value: old, revision: 1, mutationId: "m1", writerUid: "u", writerId: "w", clientSequence: 2}};
  for (const [existing, uid] of [[stored(old), ""], [writer, "u"]]) {
    const result = mergeFields(existing, {}, [change("plain", extra)], uid);
    assert.equal(result.fields.primary_travel.value, old);
    assert.equal(result.conflictValues.primary_travel, "plain");
    assert.deepEqual(result.conflicts, ["primary_travel"]);
  }
});

test("two sealed edits of one revision conflict instead of being merged", () => {
  const result = mergeFields({primary_travel: {value: sealed("a"), revision: 2, mutationId: "m1"}}, {},
      [change(sealed("b"), {baseValue: sealed("c")})]);
  assert.equal(result.fields.primary_travel.value, sealed("a"));
  assert.deepEqual(result.conflicts, ["primary_travel"]);
});

test("sealed documents sections must name their files", () => {
  const documents = {key: "primary_documents", value: sealed("a"), revision: 0, mutationId: "m"};
  assert.throws(() => mergeFields({}, {}, [documents]));
  assert.throws(() => mergeFields({}, {}, [{...documents, attachmentIds: [""]}]));
  const {fields} = mergeFields({}, {}, [{...documents, attachmentIds: ["file-1"]}]);
  assert.deepEqual(fields.primary_documents.attachmentIds, ["file-1"]);
});

test("a sealed starting value creates nothing and replaces nothing", () => {
  const {fields} = mergeFields({}, {primary_travel: sealed("a")}, []);
  assert.deepEqual(fields, {});
});
