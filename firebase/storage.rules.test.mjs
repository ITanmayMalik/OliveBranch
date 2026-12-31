import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} from "@firebase/rules-unit-testing";
import {
  ref,
  uploadString,
  getBytes,
  deleteObject,
  updateMetadata,
  getMetadata,
} from "firebase/storage";
import { deleteDoc, doc, setDoc } from "firebase/firestore";
import { readFile } from "node:fs/promises";
import { before, after, test } from "node:test";

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-olive-rules",
    storage: {
      host: "127.0.0.1",
      port: 9199,
      rules: await readFile(
        new URL("./storage.rules", import.meta.url),
        "utf8",
      ),
    },
    firestore: {
      host: "127.0.0.1",
      port: 8180,
      rules: await readFile(
        new URL("./firestore.rules", import.meta.url),
        "utf8",
      ),
    },
  });
});

after(async () => {
  await env?.cleanup();
});

test("the published Android installer is public but cannot be changed by clients", async () => {
  const path = "public/android/releases/10001/OliveBranchv1.0.0.0.apk";
  await env.withSecurityRulesDisabled(async (context) => {
    await uploadString(ref(context.storage(), path), "signed apk");
  });
  const anonymous = env.unauthenticatedContext().storage();
  const signedIn = env.authenticatedContext("alice-uid").storage();
  await assertSucceeds(getBytes(ref(anonymous, path)));
  await assertSucceeds(getBytes(ref(signedIn, path)));
  await assertFails(uploadString(ref(anonymous, path), "replacement"));
  await assertFails(uploadString(ref(signedIn, path), "replacement"));
  await assertFails(deleteObject(ref(signedIn, path)));
});

test("only the account owner can read and write its profile object", async () => {
  const alice = env.authenticatedContext("alice-uid").storage();
  const bob = env.authenticatedContext("bob-uid").storage();
  const anonymous = env.unauthenticatedContext().storage();
  const path = "accounts/alice-uid/profile.json";
  const body = JSON.stringify({ username: "alice", fullName: "Test Person" });
  await assertSucceeds(
    uploadString(ref(alice, path), body, "raw", {
      contentType: "application/json",
    }),
  );
  await assertSucceeds(getBytes(ref(alice, path)));
  await assertFails(getBytes(ref(bob, path)));
  await assertFails(
    uploadString(ref(bob, path), body, "raw", {
      contentType: "application/json",
    }),
  );
  await assertFails(getBytes(ref(anonymous, path)));
  await assertSucceeds(deleteObject(ref(alice, path)));
});

test("profile objects enforce their path, type and size", async () => {
  const owner = env.authenticatedContext("alice-uid").storage();
  await assertFails(
    uploadString(ref(owner, "accounts/alice-uid/extra.json"), "{}", "raw", {
      contentType: "application/json",
    }),
  );
  await assertFails(
    uploadString(ref(owner, "accounts/alice-uid/profile.json"), "{}", "raw", {
      contentType: "text/plain",
    }),
  );
  await assertFails(
    uploadString(
      ref(owner, "accounts/alice-uid/profile.json"),
      "x".repeat(64 * 1024 + 1),
      "raw",
      { contentType: "application/json" },
    ),
  );
});

test("activity history belongs to its account and accepts only small JSON events", async () => {
  const owner = env.authenticatedContext("alice-uid").storage();
  const other = env.authenticatedContext("bob-uid").storage();
  const path = "accounts/alice-uid/history/settings/12345678-1234.json";
  await assertSucceeds(
    uploadString(ref(owner, path), '{"action":"saved"}', "raw", {
      contentType: "application/json",
    }),
  );
  await assertSucceeds(getBytes(ref(owner, path)));
  await assertFails(getBytes(ref(other, path)));
  await assertFails(
    uploadString(ref(other, path), "{}", "raw", {
      contentType: "application/json",
    }),
  );
  await assertFails(
    uploadString(
      ref(owner, "accounts/alice-uid/history/other/12345678-1234.json"),
      "{}",
      "raw",
      { contentType: "application/json" },
    ),
  );
  await assertFails(
    uploadString(ref(owner, path), "{}", "raw", { contentType: "text/plain" }),
  );
  await assertFails(
    uploadString(ref(owner, path), "x".repeat(64 * 1024 + 1), "raw", {
      contentType: "application/json",
    }),
  );
});

test("private notes and incident records belong only to their account", async () => {
  const owner = env.authenticatedContext("alice-uid").storage();
  const other = env.authenticatedContext("bob-uid").storage();
  const path = "accounts/alice-uid/history/private_entries/12345678-1234.json";
  const body = JSON.stringify({
    kind: "Incident",
    title: "Private record",
    body: "Sensitive details",
  });
  await assertSucceeds(
    uploadString(ref(owner, path), body, "raw", {
      contentType: "application/json",
    }),
  );
  await assertSucceeds(getBytes(ref(owner, path)));
  await assertSucceeds(
    uploadString(
      ref(owner, path),
      JSON.stringify({ body: "Edited private details" }),
      "raw",
      { contentType: "application/json" },
    ),
  );
  await assertSucceeds(
    uploadString(
      ref(owner, path),
      JSON.stringify({ edits: "x".repeat(70 * 1024) }),
      "raw",
      { contentType: "application/json" },
    ),
  );
  await assertFails(getBytes(ref(other, path)));
  await assertFails(
    uploadString(ref(other, path), body, "raw", {
      contentType: "application/json",
    }),
  );
  await assertSucceeds(deleteObject(ref(owner, path)));
});

test("fitness summaries sync only with their signed-in owner", async () => {
  const owner = env.authenticatedContext("fitness-owner").storage();
  const other = env.authenticatedContext("fitness-other").storage();
  const path = "accounts/fitness-owner/fitness/summary.json";
  const options = {contentType: "application/json"};
  await assertSucceeds(uploadString(ref(owner, path), '{"days":[]}', "raw", options));
  await assertSucceeds(getBytes(ref(owner, path)));
  await assertFails(getBytes(ref(other, path)));
  await assertFails(uploadString(ref(other, path), "{}", "raw", options));
  await assertFails(uploadString(ref(owner, path), "{}", "raw", {contentType: "text/plain"}));
  await assertFails(uploadString(ref(owner, path), "x".repeat(128 * 1024 + 1), "raw", options));
});

test("media files follow protected object sharing metadata", async () => {
  const path = "users/media-alice/media/storage-media-1";
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "files/storage-media-1"), {
      owner_id: "media-alice",
      storage_path: path,
      file_name: "Evidence file",
      file_type: "image/jpeg",
      allowed_users: ["media-alice", "media-bob"],
      created_at: new Date(),
    });
  });
  const alice = env.authenticatedContext("media-alice").storage();
  const bob = env.authenticatedContext("media-bob").storage();
  const charlie = env.authenticatedContext("media-charlie").storage();
  const anonymous = env.unauthenticatedContext().storage();
  await assertSucceeds(
    uploadString(ref(alice, path), "private media", "raw", {
      customMetadata: {
        "access_media-alice": "true",
        "access_media-bob": "true",
      },
    }),
  );
  await assertSucceeds(getBytes(ref(alice, path)));
  await assertSucceeds(getBytes(ref(bob, path)));
  await assertFails(getBytes(ref(charlie, path)));
  await assertFails(getBytes(ref(anonymous, path)));
  await assertFails(uploadString(ref(bob, path), "replacement"));
  await assertFails(
    updateMetadata(ref(bob, path), {
      customMetadata: { "access_media-charlie": "true" },
    }),
  );
  await assertFails(deleteObject(ref(bob, path)));
  await assertSucceeds(deleteObject(ref(alice, path)));
});

test("media owners can read their own object before sharing metadata is available", async () => {
  const path = "users/private-owner/media/private-media-1";
  const owner = env.authenticatedContext("private-owner").storage();
  const other = env.authenticatedContext("another-user").storage();
  await assertSucceeds(uploadString(ref(owner, path), "private media"));
  await assertSucceeds(getBytes(ref(owner, path)));
  await assertFails(getBytes(ref(other, path)));
  await assertSucceeds(deleteObject(ref(owner, path)));
});

test("public Android download paths are case-sensitive", async () => {
  await env.withSecurityRulesDisabled(async (context) => {
    await uploadString(ref(context.storage(), "public/Android/olive-branch.apk"), "case variant");
  });
  const anonymous = env.unauthenticatedContext().storage();
  await assertFails(getBytes(ref(anonymous, "public/Android/olive-branch.apk")));
});

test("history object names and category boundaries are exact", async () => {
  const owner = env.authenticatedContext("history-owner").storage();
  const options = { contentType: "application/json" };
  await assertSucceeds(uploadString(ref(owner, "accounts/history-owner/history/settings/12345678.json"), "{}", "raw", options));
  await assertSucceeds(uploadString(ref(owner, `accounts/history-owner/history/private_entries/${"a".repeat(64)}.json`), "{}", "raw", options));
  await assertFails(uploadString(ref(owner, "accounts/history-owner/history/settings/1234567.json"), "{}", "raw", options));
  await assertFails(uploadString(ref(owner, `accounts/history-owner/history/settings/${"a".repeat(65)}.json`), "{}", "raw", options));
  await assertFails(uploadString(ref(owner, "accounts/history-owner/history/notes/12345678.json"), "{}", "raw", options));
  await assertFails(uploadString(ref(owner, "accounts/history-owner/history/settings/../../profile.json"), "{}", "raw", options));
});

test("profile writes cannot use metadata tricks or another account path", async () => {
  const owner = env.authenticatedContext("profile-owner").storage();
  const other = env.authenticatedContext("profile-other").storage();
  const path = "accounts/profile-owner/profile.json";
  await assertSucceeds(uploadString(ref(owner, path), "{}", "raw", {contentType:"application/json",customMetadata:{purpose:"profile"}}));
  await assertFails(updateMetadata(ref(other, path), {contentType:"application/json"}));
  await assertFails(deleteObject(ref(other, path)));
  await assertFails(uploadString(ref(owner, "accounts/profile-owner/profile.JSON"), "{}", "raw", {contentType:"application/json"}));
  await assertFails(uploadString(ref(owner, path), "{}", "raw", {contentType:"application/json; charset=utf-8"}));
});

test("a sharing record opens only media in its own owner's folder", async () => {
  const victimPath = "users/bound-victim/media/bound-media-1";
  await env.withSecurityRulesDisabled(async (context) => {
    await uploadString(ref(context.storage(), victimPath), "private media");
  });
  const attacker = env.authenticatedContext("bound-attacker");
  const record = (owner, id, allowed) => ({
    owner_id: owner,
    storage_path: `users/${owner}/media/${id}`,
    file_name: "File",
    file_type: "image/jpeg",
    allowed_users: allowed,
    created_at: new Date(),
  });
  // The attacker may create a record for this ID under their own account.
  await assertSucceeds(
    setDoc(
      doc(attacker.firestore(), "files/bound-media-1"),
      record("bound-attacker", "bound-media-1", ["bound-attacker"]),
    ),
  );
  await assertFails(getBytes(ref(attacker.storage(), victimPath)));
  // The real owner's record still shares the file without any object metadata.
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(
      doc(context.firestore(), "files/bound-media-1"),
      record("bound-victim", "bound-media-1", ["bound-victim", "bound-friend"]),
    );
  });
  const friend = env.authenticatedContext("bound-friend").storage();
  await assertSucceeds(getBytes(ref(friend, victimPath)));
  await assertFails(getBytes(ref(attacker.storage(), victimPath)));
});

test("a locked account cannot delete or overwrite its files and records, but can still stop sharing", async () => {
  const uid = "locked-user";
  const profile = `accounts/${uid}/profile.json`;
  const json = { contentType: "application/json" };
  await env.withSecurityRulesDisabled(async (context) => {
    await uploadString(ref(context.storage(), profile), "{}", "raw", json);
    const store = context.firestore();
    await setDoc(doc(store, `accountDeletions/${uid}`), { eraseAt: 1 });
    await setDoc(doc(store, `users/${uid}`), { username: "locked_name" });
    await setDoc(doc(store, `privateEntries/entry-locked`), { ownerUid: uid, allowedUsers: [uid] });
    await setDoc(doc(store, `sharedLocations/${uid}/recipients/friend`), { ownerUid: uid });
  });
  const client = env.authenticatedContext(uid);
  await assertFails(deleteObject(ref(client.storage(), profile)));
  await assertFails(uploadString(ref(client.storage(), profile), "[]", "raw", json));
  await assertFails(deleteDoc(doc(client.firestore(), `users/${uid}`)));
  await assertFails(deleteDoc(doc(client.firestore(), `privateEntries/entry-locked`)));
  await assertSucceeds(deleteDoc(doc(client.firestore(), `sharedLocations/${uid}/recipients/friend`)));
  await env.withSecurityRulesDisabled((context) => deleteDoc(doc(context.firestore(), `accountDeletions/${uid}`)));
  await assertSucceeds(deleteObject(ref(client.storage(), profile)));
  await assertSucceeds(deleteDoc(doc(client.firestore(), `users/${uid}`)));
});

test("encrypted entries and receipts belong to their owner, and a receipt is never rewritten", async () => {
  const owner = env.authenticatedContext("alice-uid").storage();
  const other = env.authenticatedContext("mallory-uid").storage();
  const json = { contentType: "application/json" };
  const sealed = "accounts/alice-uid/encrypted_entries/12345678-1234.json";
  const receipt = "accounts/alice-uid/entry_receipts/12345678-1234.1700000000000000.json";
  for (const path of [sealed, receipt]) {
    await assertFails(uploadString(ref(other, path), "{}", "raw", json));
    await assertSucceeds(uploadString(ref(owner, path), "{}", "raw", json));
    await assertSucceeds(getBytes(ref(owner, path)));
    await assertFails(getBytes(ref(other, path)));
    await assertFails(deleteObject(ref(other, path)));
  }
  await assertSucceeds(uploadString(ref(owner, sealed), "{}", "raw", json));
  await assertFails(uploadString(ref(owner, receipt), "{}", "raw", json));
  await assertFails(uploadString(ref(owner, "accounts/alice-uid/entry_receipts/12345678-1234.json"), "{}", "raw", json));
});

test("a removed device cannot read or destroy the owner's private files, or delete media", async () => {
  await env.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "accountLoginDevices/removed-owner"), { validAfter: 1_700_000_000 });
  });
  const json = { contentType: "application/json" };
  const storage = (authTime) => env.authenticatedContext("removed-owner", { auth_time: authTime }).storage();
  const paths = [
    "accounts/removed-owner/history/private_entries/entry-0001.json",
    "accounts/removed-owner/encrypted_entries/entry-0001.json",
    "accounts/removed-owner/profile.json",
  ];
  const media = "users/removed-owner/media/file-0001";
  for (const path of paths) await assertSucceeds(uploadString(ref(storage(1_700_000_000), path), "{}", "raw", json));
  const old = storage(1_699_999_999);
  // An SOS may upload media, so creating it is never held back.
  await assertSucceeds(uploadString(ref(old, media), "evidence"));
  for (const path of paths) {
    await assertFails(getBytes(ref(old, path)));
    await assertFails(uploadString(ref(old, path), "[]", "raw", json));
    await assertFails(deleteObject(ref(old, path)));
  }
  await assertFails(deleteObject(ref(old, media)));
  for (const path of paths) await assertSucceeds(deleteObject(ref(storage(1_700_000_000), path)));
  await assertSucceeds(deleteObject(ref(storage(1_700_000_000), media)));
});

test("an encrypted profile is not replaced from a stale copy or made readable again once locked", async () => {
  const storage = env.authenticatedContext("sealed-uid").storage();
  const profile = ref(storage, "accounts/sealed-uid/profile.json");
  const upload = (customMetadata) => uploadString(profile, "{}", "raw",
    { contentType: "application/json", ...(customMetadata ? { customMetadata } : {}) });
  await assertSucceeds(upload({ sealed: "copy" }));
  const first = (await getMetadata(profile)).generation;
  await assertSucceeds(upload({ sealed: "copy", baseGeneration: first }));
  await assertFails(upload({ sealed: "copy", baseGeneration: first }));
  // Older apps send no metadata. They may write until the readable fields are locked away.
  await assertSucceeds(upload());
  await assertSucceeds(upload({ sealed: "locked" }));
  await assertFails(upload());
  await assertFails(upload({ sealed: "copy" }));
  await assertSucceeds(upload({ sealed: "clean", baseGeneration: (await getMetadata(profile)).generation }));
  await assertSucceeds(upload());
});
