// Runs the production check-in transactions and rules against the local Firestore emulator.
import {after, before, test} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createRequire} from 'node:module';
import {compileFunction} from 'node:vm';
import {assertFails, assertSucceeds, initializeTestEnvironment} from '@firebase/rules-unit-testing';
import {collection, deleteDoc, doc, getDoc, getDocs, setDoc, updateDoc} from 'firebase/firestore';

process.env.FIRESTORE_EMULATOR_HOST ??= '127.0.0.1:8180';
const PROJECT = 'demo-olive-check-in';
const ID = '11111111-1111-4111-8111-111111111111';
const require = createRequire(new URL('../functions/package.json', import.meta.url));
const {initializeApp, deleteApp} = require('firebase-admin/app');
const {getFirestore, FieldValue} = require('firebase-admin/firestore');
const {HttpsError} = require('firebase-functions/v2/https');

let env, app, db;
const api = {};

before(async () => {
  env = await initializeTestEnvironment({projectId: PROJECT,
    firestore: {host: '127.0.0.1', port: 8180, rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8')}});
  app = initializeApp({projectId: PROJECT}, 'check-in');
  db = getFirestore(app);
  const caller = async request => ({uid: request.auth.uid, role: 'USER'});
  const imports = {
    'firebase-functions/v2/https': {onCall: (_, fn) => fn, HttpsError},
    'firebase-functions/v2/scheduler': {onSchedule: (_, fn) => fn},
    './firebaseAdminClient': {db, auth: {getUser: async uid => ({uid, disabled: false})}, FieldValue, messaging: {sendEachForMulticast: async () => ({responses: []})}},
    './safetyPlanAccess': {safetyCaller: caller, currentCaller: caller},
    './emailService': {EMAIL_SECRETS: [], resolveEmailRecipient: async () => null},
  };
  compileFunction(await readFile(new URL('../functions/src/checkIns.js', import.meta.url), 'utf8'), ['require', 'exports'])(
    name => imports[name] ?? require(name), api,
  );
});

after(async () => {
  await db?.terminate();
  if (app) await deleteApp(app);
  await env?.cleanup();
});

async function arm(uid) {
  const chat = `${uid}--friend`;
  await db.doc(`friendships/${chat}`).set({participantIds: [uid, 'friend']});
  await db.doc(`conversations/${chat}`).set({participantIds: [uid, 'friend'], participantUsernames: {[uid]: uid, friend: 'friend'},
    lastMessageId: 'earlier', roomKeys: {[uid]: 'k', friend: 'k'}});
  await api.checkIn({auth: {uid}, data: {action: 'start', id: ID, minutes: 15,
    people: [{uid: 'friend', conversationId: chat, alert: 'locked'}]}});
  return chat;
}

test('only the owner reads a timer and no app can write one', async () => {
  await arm('amy');
  const as = uid => env.authenticatedContext(uid).firestore();
  await assertSucceeds(getDoc(doc(as('amy'), 'checkIns/amy')));
  await assertSucceeds(getDoc(doc(as('zoe'), 'checkIns/zoe')));
  await assertFails(getDoc(doc(as('friend'), 'checkIns/amy')));
  await assertFails(getDoc(doc(env.unauthenticatedContext().firestore(), 'checkIns/amy')));
  await assertFails(getDocs(collection(as('amy'), 'checkIns')));
  await assertFails(updateDoc(doc(as('amy'), 'checkIns/amy'), {state: 'OK'}));
  await assertFails(deleteDoc(doc(as('amy'), 'checkIns/amy')));
  await assertFails(setDoc(doc(as('zoe'), 'checkIns/zoe'), {state: 'ACTIVE', nextAt: 0}));
});

test("I'm OK racing the alert always ends in one truthful result", async () => {
  const uids = Array.from({length: 8}, (_, index) => `racer${index}`);
  const chats = await Promise.all(uids.map(arm));
  api._test.setNow(() => Date.now() + 16 * 60_000);
  const [, ...answers] = await Promise.all([
    Promise.all([api.checkInSweep(), api.checkInSweep()]),
    ...uids.map(uid => api.checkIn({auth: {uid}, data: {action: 'end', id: ID, outcome: 'OK'}})),
  ]);
  api._test.setNow(() => Date.now() + 60 * 60_000);
  await api.checkInSweep();
  for (const [index, answer] of answers.entries()) {
    const messages = await db.collection(`conversations/${chats[index]}/messages`).get();
    assert.ok(['OK', 'SENT'].includes(answer.state));
    assert.equal(messages.size, answer.state === 'SENT' ? 1 : 0, `${uids[index]} was told ${answer.state}`);
    assert.equal((await db.doc(`checkIns/${uids[index]}`).get()).get('state'), answer.state);
  }
});
