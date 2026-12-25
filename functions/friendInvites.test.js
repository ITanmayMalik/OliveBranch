const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

function setup(overrides) {
  const f = fixture(overrides);
  for (const [uid, role] of [["owner", "USER"], ["contact", "SAFE_CONTACT"], ["other", "USER"]]) {
    f.users.set(uid, {uid, displayName: `example_${uid}`, customClaims: {role}});
    f.records.set(`accountDirectory/example_${uid}`, {uid, username: `example_${uid}`, role});
  }
  f.setCaller({uid: "owner", role: "USER"});
  return {...f, api: f.load("friendInvites")};
}
const hash = code => require("node:crypto").createHash("sha256").update(code).digest("hex");
// Capital, small letter and digit are all present; no symbols and no look-alikes.
const NEW_CODE = /^(?=.*[A-Z])(?=.*[a-z])(?=.*[2-9])[A-HJ-NP-Za-km-z2-9]{6,8}$/;
// Every code with the same seed is the same code, six characters long.
function seededCrypto(seeds) {
  let seed = 0;
  const randomInt = (min, max) => {
    if (max === undefined) return seed % min;
    seed = seeds.length > 1 ? seeds.shift() : seeds[0];
    return min;
  };
  return {...require("node:crypto"), randomInt};
}

test("invites are generated only on request, last 48 hours, and refresh revokes the old code", async () => {
  const f = setup();
  assert.equal(await f.api.friendInviteCurrent({}), null);
  assert.equal([...f.records.keys()].some(key => key.startsWith("friendInvite")), false);
  const start = Date.now();
  const first = await f.api.friendInviteCreate({});
  assert.match(first.code, NEW_CODE);
  assert.equal(first.link, `https://yourolivebranch.ca/get/?invite=${first.code}`);
  assert.ok(first.expiresAt >= start + 48 * 60 * 60 * 1000);
  assert.deepEqual(await f.api.friendInviteCreate({}), first);
  const second = await f.api.friendInviteCreate({data: {refresh: true}});
  assert.notEqual(second.code, first.code);
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  await assert.rejects(f.api.friendInviteClaim({data: {code: first.code}}), {code: "failed-precondition"});
});

test("claim connects both friends and a DM atomically and is one use with safe claimant retries", async () => {
  const f = setup();
  const invite = await f.api.friendInviteCreate({});
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  const result = await f.api.friendInviteClaim({data: {code: ` ${invite.code} `}});
  assert.equal(result.friendshipId, "contact--owner");
  assert.equal(f.records.get("friendLists/contact/friends/contact--owner").friendUid, "owner");
  assert.equal(f.records.get("friendLists/owner/friends/contact--owner").friendUid, "contact");
  assert.equal(f.records.get("conversations/contact--owner").type, "DIRECT");
  assert.deepEqual(f.records.get("conversations/contact--owner").participantIds, ["contact", "owner"]);
  assert.equal(f.records.get("friendInviteOwners/owner").claimedBy, "contact");
  assert.deepEqual(await f.api.friendInviteClaim({data: {code: invite.code}}), result);
  f.setCaller({uid: "other", role: "USER"});
  await assert.rejects(f.api.friendInviteClaim({data: {code: invite.code}}), {code: "failed-precondition"});
});

test("expiry, self claim, organization accounts, and deleted or disabled owners cannot create a connection", async () => {
  const f = setup();
  const invite = await f.api.friendInviteCreate({});
  await assert.rejects(f.api.friendInviteClaim({data: {code: invite.code}}), {code: "invalid-argument"});
  f.setCaller({uid: "staff", role: "STAFF"});
  await assert.rejects(f.api.friendInviteCreate({}), {code: "permission-denied"});
  await assert.rejects(f.api.friendInviteClaim({data: {code: invite.code}}), {code: "permission-denied"});
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  const value = f.records.get(`friendInvites/${hash(invite.code)}`);
  value.expiresAt = Date.now();
  await assert.rejects(f.api.friendInviteClaim({data: {code: invite.code}}), {code: "failed-precondition"});
  value.expiresAt = Date.now() + 1000;
  f.users.get("owner").disabled = true;
  await assert.rejects(f.api.friendInviteClaim({data: {code: invite.code}}), {code: "failed-precondition"});
  f.users.delete("owner");
  await assert.rejects(f.api.friendInviteClaim({data: {code: invite.code}}), {code: "failed-precondition"});
  assert.equal(f.records.has("friendships/contact--owner"), false);
});

test("repeat connections preserve chat history and do not impose a total friend limit", async () => {
  const f = setup();
  let invite = await f.api.friendInviteCreate({});
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  await f.api.friendInviteClaim({data: {code: invite.code}});
  f.records.get("conversations/contact--owner").lastMessageId = "preserve-this";
  f.setCaller({uid: "owner", role: "USER"});
  invite = await f.api.friendInviteCreate({});
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  await f.api.friendInviteClaim({data: {code: invite.code}});
  assert.equal(f.records.get("conversations/contact--owner").lastMessageId, "preserve-this");
  f.setCaller({uid: "other", role: "USER"});
  const third = await f.api.friendInviteCreate({});
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  await f.api.friendInviteClaim({data: {code: third.code}});
  assert.equal([...f.records.keys()].filter(key => key.startsWith("friendLists/contact/friends/")).length, 2);
});

test("code guesses are rate limited without consuming an owner's invite", async () => {
  const f = setup();
  const invite = await f.api.friendInviteCreate({});
  const wrong = invite.code === "00000000" ? "00000001" : "00000000";
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  for (let guess = 0; guess < 10; guess++) {
    await assert.rejects(f.api.friendInviteClaim({data: {code: wrong}}), {code: "failed-precondition"});
  }
  const limited = {code: "resource-exhausted", message: "Too many attempts. Try again in 15 minutes."};
  await assert.rejects(f.api.friendInviteClaim({data: {code: wrong}}), limited);
  await assert.rejects(f.api.friendInviteClaim({data: {code: invite.code}}), limited);
  assert.equal(f.records.get(`friendInvites/${hash(invite.code)}`).claimedBy, "");
  f.setCaller({uid: "other", role: "USER"});
  assert.equal((await f.api.friendInviteClaim({data: {code: invite.code}})).friendshipId, "other--owner");
});

test("the daily limit outlasts the short window and older attempt records still count", async () => {
  const f = setup();
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  const now = Date.now(), path = "friendInviteAttempts/contact";
  f.records.set(path, {windowStart: now - 16 * 60 * 1000, count: 10, dayStart: now - 60 * 60 * 1000, dayCount: 30});
  await assert.rejects(f.api.friendInviteClaim({data: {code: "12345678"}}),
    {code: "resource-exhausted", message: "Too many attempts. Try again tomorrow."});
  f.records.set(path, {windowStart: now, count: 60});
  await assert.rejects(f.api.friendInviteClaim({data: {code: "12345678"}}), {code: "resource-exhausted"});
  f.records.set(path, {windowStart: now - 16 * 60 * 1000, count: 10, dayStart: now - 25 * 60 * 60 * 1000, dayCount: 30});
  await assert.rejects(f.api.friendInviteClaim({data: {code: "12345678"}}), {code: "failed-precondition"});
});

test("a successful claim gives back one attempt but never resets earlier guesses", async () => {
  const f = setup();
  const invite = await f.api.friendInviteCreate({});
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  const now = Date.now();
  f.records.set("friendInviteAttempts/contact", {windowStart: now, count: 7, dayStart: now, dayCount: 20});
  await f.api.friendInviteClaim({data: {code: invite.code}});
  assert.deepEqual(f.records.get("friendInviteAttempts/contact"), {windowStart: now, count: 7, dayStart: now, dayCount: 20});
  assert.equal(f.records.get("friendInviteLimits/short-codes").count, 0);
});

test("short codes share one limit across accounts while longer codes keep working", async () => {
  const f = setup();
  const code = "AbCd-12_efGH", now = Date.now();
  const invite = {ownerUid: "owner", expiresAt: now + 60_000, claimedBy: "", revokedAt: 0};
  f.records.set(`friendInvites/${hash(code)}`, {...invite});
  f.records.set("friendInviteOwners/owner", {...invite, code, codeHash: hash(code)});
  f.records.set("friendInviteLimits/short-codes", {windowStart: now, count: 3000});
  assert.equal((await f.api.friendInviteCreate({})).code, code);
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  await assert.rejects(f.api.friendInviteClaim({data: {code: "12345678"}}), {code: "resource-exhausted"});
  assert.equal(f.records.has("friendInviteAttempts/contact"), false);
  assert.equal((await f.api.friendInviteClaim({data: {code}})).friendshipId, "contact--owner");
});

test("a few accounts at their own limits cannot block invites for everyone", async () => {
  const f = setup();
  const invite = await f.api.friendInviteCreate({});
  // Thirty accounts, each using its whole daily allowance within the same hour.
  f.records.set("friendInviteLimits/short-codes", {windowStart: Date.now(), count: 30 * 30});
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  assert.equal((await f.api.friendInviteClaim({data: {code: invite.code}})).friendshipId, "contact--owner");
});

test("new codes vary from 6 to 8 letters and digits with every kind present and no symbols", async () => {
  const f = setup();
  const codes = [];
  for (let turn = 0; turn < 600; turn++) codes.push((await f.api.friendInviteCreate({data: {refresh: true}})).code);
  for (const code of codes) assert.match(code, NEW_CODE);
  assert.deepEqual([...new Set(codes.map(code => code.length))].sort(), [6, 7, 8]);
  assert.equal(new Set(codes).size, codes.length);
  // The required kinds are shuffled, so none of them always comes first.
  for (const kind of [/^[A-Z]/, /^[a-z]/, /^[2-9]/]) assert.ok(codes.some(code => kind.test(code)));
});

test("codes are case sensitive, ignore typed spaces, and skip codes already issued", async () => {
  const f = setup({"node:crypto": seededCrypto([0, 0, 1])});
  const first = await f.api.friendInviteCreate({});
  f.setCaller({uid: "other", role: "USER"});
  const second = await f.api.friendInviteCreate({});
  assert.match(first.code, NEW_CODE);
  assert.match(second.code, NEW_CODE);
  assert.notEqual(second.code, first.code);
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  const swapped = [...first.code].map(c => c === c.toLowerCase() ? c.toUpperCase() : c.toLowerCase()).join("");
  await assert.rejects(f.api.friendInviteClaim({data: {code: swapped}}), {code: "failed-precondition"});
  const spaced = ` ${first.code.slice(0, 3)} ${first.code.slice(3)} `;
  assert.equal((await f.api.friendInviteClaim({data: {code: spaced}})).friendshipId, "contact--owner");
});

test("eight digit codes issued earlier still work, with leading zeros and grouped digits", async () => {
  const f = setup();
  const code = "00000042", now = Date.now();
  const invite = {ownerUid: "owner", expiresAt: now + 60_000, claimedBy: "", revokedAt: 0};
  f.records.set(`friendInvites/${hash(code)}`, {...invite});
  f.records.set("friendInviteOwners/owner", {...invite, code, codeHash: hash(code)});
  assert.equal((await f.api.friendInviteCreate({})).code, code);
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  assert.equal((await f.api.friendInviteClaim({data: {code: " 0000 0042 "}})).friendshipId, "contact--owner");
});

test("every 6 to 8 character code is held to the account and shared limits", async () => {
  const f = setup();
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  const guesses = ["aB3dE4", "aB3dE4f", "aB3dE4fG", "12345678"];
  const path = "friendInviteAttempts/contact";
  for (const [turn, code] of guesses.entries()) {
    await assert.rejects(f.api.friendInviteClaim({data: {code}}), {code: "failed-precondition"});
    assert.equal(f.records.get("friendInviteLimits/short-codes").count, turn + 1);
    assert.equal(f.records.get(path).count, turn + 1);
  }
  for (const code of ["aB3dE", "aB3d!6", "a".repeat(33)]) {
    await assert.rejects(f.api.friendInviteClaim({data: {code}}), {code: "invalid-argument"});
  }
  f.records.set("friendInviteLimits/short-codes", {windowStart: Date.now(), count: 3000});
  for (const code of guesses) {
    await assert.rejects(f.api.friendInviteClaim({data: {code}}),
      {code: "resource-exhausted", message: "Invites are busy. Try again in an hour."});
  }
  f.records.delete("friendInviteLimits/short-codes");
  f.records.set(path, {windowStart: Date.now(), count: 10, dayStart: Date.now(), dayCount: 10});
  for (const code of guesses) {
    await assert.rejects(f.api.friendInviteClaim({data: {code}}),
      {code: "resource-exhausted", message: "Too many attempts. Try again in 15 minutes."});
  }
});

test("creation stops safely when every tried code is taken", async () => {
  const f = setup({"node:crypto": seededCrypto([7])});
  const first = await f.api.friendInviteCreate({});
  f.setCaller({uid: "other", role: "USER"});
  await assert.rejects(f.api.friendInviteCreate({}), {code: "aborted"});
  assert.equal(f.records.has("friendInviteOwners/other"), false);
  assert.equal(f.records.get(`friendInvites/${hash(first.code)}`).ownerUid, "owner");
});

test("unconnected username discovery is denied while group key access is scoped to a conversation", async () => {
  const f = setup(), api = f.load("messagingPeerAccess");
  f.records.set("messageDirectory/example_contact", {uid: "contact", username: "example_contact", publicKey: "key"});
  await assert.rejects(api.messagingAuthorizePeer({data: {username: "example_contact"}}), {code: "permission-denied"});
  f.records.set("conversations/group", {participantIds: ["owner", "contact", "other"]});
  assert.deepEqual(await api.messagingAuthorizePeer({data: {username: "example_contact"}}), {uid: "contact"});
  assert.deepEqual(f.records.get("messagingPeerAccess/owner/peers/contact"), {conversationId: "group"});
  f.records.get("conversations/group").participantIds = ["other", "contact"];
  await assert.rejects(api.messagingAuthorizePeer({data: {username: "example_contact"}}), {code: "permission-denied"});
});
