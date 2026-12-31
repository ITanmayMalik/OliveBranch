const test = require("node:test");
const assert = require("node:assert/strict");
const {cleanPrivateEntries} = require("./src/privateEntryCleanup")._test;

const DAY = 24 * 60 * 60 * 1000;
const now = Date.parse("2027-01-01T00:00:00Z");
const legacy = "accounts/a/history/private_entries/entry-0001.json";
const sealed = "accounts/a/encrypted_entries/entry-0001.json";
const receipt = "accounts/a/entry_receipts/entry-0001.7.json";

function world({enabled = true, age = 31, generation = "7", enrolled = true, envelope = {}} = {}) {
  const files = new Map([
    [legacy, {generation}],
    [sealed, {body: JSON.stringify({format: "olivebranch.privateEntry", version: 1, accountId: "a",
      entryId: "entry-0001", key: {keyId: "k", epoch: 1, wrappedKey: "w"}, payload: "x".repeat(60), ...envelope})}],
    [receipt, {timeCreated: new Date(now - age * DAY).toISOString()}],
  ]);
  const file = (name) => ({
    name,
    getMetadata: async () => {
      if (!files.has(name)) throw Object.assign(new Error("missing"), {code: 404});
      return [files.get(name)];
    },
    download: async () => [Buffer.from(files.get(name).body)],
    delete: async () => void files.delete(name),
  });
  const docs = {
    "system/privateEntryCleanup": {enabled},
    "accountKeysets/a": {keyId: "k", epoch: 1, ...(enrolled ? {passwordRecovery: {}} : {})},
  };
  return {
    files,
    db: {collection: (c) => ({doc: (d) => ({get: async () => ({data: () => docs[`${c}/${d}`]})})})},
    bucket: {file, getFiles: async () => [[...files.keys()].filter((n) => n.includes("/entry_receipts/")).map(file)]},
  };
}

async function run(options) {
  const state = world(options);
  await cleanPrivateEntries({...state, now});
  return state.files;
}

test("removes a readable entry 30 days after its encrypted copy was verified", async () => {
  const files = await run();
  assert.deepEqual([...files.keys()], [sealed]);
});

test("keeps the readable entry unless every condition holds", async () => {
  for (const options of [{enabled: false}, {age: 29}, {generation: "8"}, {enrolled: false},
    {envelope: {entryId: "other-entry"}}, {envelope: {version: 2}}, {envelope: {key: {keyId: "old", epoch: 1}}}]) {
    assert.ok((await run(options)).has(legacy), JSON.stringify(options));
  }
});
