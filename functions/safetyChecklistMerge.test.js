// Safety checklist merge: deletions, attachments, malformed input and size limits.
"use strict";

const assert = require("node:assert/strict");
const test = require("node:test");
const {mergeChecklist} = require("./src/safetyChecklistMerge");

const encode = items => JSON.stringify({oliveSafetyChecklist: 1, items});
const items = value => JSON.parse(value).items;
const row = (id, extra) => ({id, text: id, checked: false, ...extra});

test("a row deleted on one side and untouched on the other stays deleted", () => {
  const base = encode([row("a"), row("b"), row("c")]);
  const result = mergeChecklist(base, encode([row("b"), row("c")]), encode([row("a"), row("b")]));
  assert.equal(result.conflicted, false);
  assert.deepEqual(items(result.localValue).map(item => item.id), ["b"]);
  assert.equal(result.localValue, result.remoteValue);
});

test("deleting a row the other side edited conflicts and keeps both choices", () => {
  const base = encode([row("a")]);
  const edited = encode([row("a", {checked: true})]);
  for (const [local, remote] of [[encode([]), edited], [edited, encode([])]]) {
    const result = mergeChecklist(base, local, remote);
    assert.equal(result.conflicted, true);
    assert.deepEqual(items(result.localValue), items(local));
    assert.deepEqual(items(result.remoteValue), items(remote));
  }
});

test("rows added on both sides are all kept, incoming order first", () => {
  const result = mergeChecklist(encode([]), encode([row("mine")]), encode([row("theirs")]));
  assert.equal(result.conflicted, false);
  assert.deepEqual(items(result.localValue).map(item => item.id), ["theirs", "mine"]);
});

test("attachment additions combine and a removal on either side wins", () => {
  for (const key of ["attachmentIds", "excludedAttachmentIds"]) {
    const base = encode([row("a", {[key]: ["keep", "gone-mine", "gone-theirs"]})]);
    const local = encode([row("a", {[key]: ["keep", "gone-theirs", "new-mine"]})]);
    const remote = encode([row("a", {[key]: ["keep", "gone-mine", "new-theirs"]})]);
    const result = mergeChecklist(base, local, remote);
    assert.equal(result.conflicted, false);
    assert.deepEqual(items(result.localValue)[0][key], ["keep", "new-theirs", "new-mine"]);
    assert.equal(result.localValue, result.remoteValue);
  }
});

test("malformed, duplicated or oversized inputs are refused rather than partly merged", () => {
  const good = encode([row("a")]);
  const bad = [
    "", "not json", "null", JSON.stringify({items: []}),
    JSON.stringify({oliveSafetyChecklist: 2, items: []}),
    encode([row("a"), row("a")]), encode([row("")]), encode([null]),
    encode([{id: "a", text: "a", checked: "yes"}]), encode([{id: "a", checked: true}]),
    encode(Array.from({length: 81}, (_, index) => row(`r${index}`))),
  ];
  for (const value of bad) {
    for (let position = 0; position < 3; position++) {
      const input = [good, good, good];
      input[position] = value;
      assert.equal(mergeChecklist(...input), null, `${position}: ${value.slice(0, 80)}`);
    }
  }
});

test("a merge that would exceed the row or length limit is refused", () => {
  const rows = (prefix, count, text = "") =>
    encode(Array.from({length: count}, (_, index) => row(`${prefix}${index}`, {text})));
  const full = mergeChecklist(encode([]), rows("m", 40), rows("t", 40));
  assert.equal(items(full.localValue).length, 80);
  assert.equal(mergeChecklist(encode([]), rows("m", 41), rows("t", 40)), null);
  const long = "x".repeat(1900);
  const local = rows("m", 1, long);
  const remote = rows("t", 2, long);
  assert.ok(local.length <= 4000 && remote.length <= 4000);
  assert.equal(mergeChecklist(encode([]), local, remote), null);
});
