import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, setDoc, getDoc, getDocs, collection, updateDoc, deleteDoc, serverTimestamp } from 'firebase/firestore';
import { readFile } from 'node:fs/promises';
import { before, after, test } from 'node:test';

let env;
const ENDED = 1_700_000_000, KEY = 'chat-key-device-0001';

before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-olive-account-devices',
    firestore: { host: '127.0.0.1', port: 8180, rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8') } });
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'accountLoginDevices/amy'), { validAfter: ENDED });
    await setDoc(doc(db, 'accountLoginDevices/ben'), { baselineAt: new Date() });
    for (const uid of ['amy', 'ben', 'cat']) {
      await setDoc(doc(db, `messageDirectory/user_${uid}`), { uid, username: `user_${uid}`, publicKey: 'key', updatedAt: new Date() });
    }
    await setDoc(doc(db, 'conversations/c'), { participantIds: ['amy', 'ben', 'cat'] });
    await setDoc(doc(db, 'conversations/c/messages/m'), { senderUid: 'ben', ciphertext: 'x', deleted: false });
    await setDoc(doc(db, `conversations/c/deviceKeys/amy--${KEY}`), { uid: 'amy', deviceId: KEY, wrappedKey: 'x' });
    await setDoc(doc(db, 'emergencyReports/sos'), { ownerUid: 'amy' });
  });
});

after(async () => { await env?.cleanup(); });

const as = (uid, authTime = ENDED) => env.authenticatedContext(uid,
  { email: `user_${uid}@users.olive.invalid`, role: 'USER', auth_time: authTime }).firestore();
const key = (uid, publicKey = 'key') => ({ uid, deviceId: KEY, publicKey, platform: 'ANDROID', mgf1Digest: 'SHA-1', updatedAt: serverTimestamp() });
const token = uid => ({ uid, deviceId: 'notify-device-00001', token: 'push', updatedAt: serverTimestamp() });

test('a session that ended with a removed device loses chat keys, messages and push at once', async () => {
  const old = as('amy', ENDED - 1);
  await assertFails(getDocs(collection(old, 'conversations/c/messages')));
  await assertFails(getDoc(doc(old, `conversations/c/deviceKeys/amy--${KEY}`)));
  await assertFails(setDoc(doc(old, `messageDirectory/user_amy/devices/${KEY}`), key('amy')));
  await assertFails(updateDoc(doc(old, 'messageDirectory/user_amy'), { publicKey: 'other', updatedAt: serverTimestamp() }));
  await assertFails(setDoc(doc(old, 'notificationTokens/amy/devices/notify-device-00001'), token('amy')));
  await assertFails(deleteDoc(doc(old, 'messageDirectory/user_amy')));
  await assertFails(deleteDoc(doc(old, `messageDirectory/user_amy/devices/${KEY}`)));
  // SOS is never held back by this check.
  await assertSucceeds(getDoc(doc(old, 'emergencyReports/sos')));
});

test('a session that signed in again, and accounts that never removed a device, work as before', async () => {
  for (const [uid, time] of [['amy', ENDED], ['ben', 1], ['cat', 1]]) {
    const db = as(uid, time);
    await assertSucceeds(getDocs(collection(db, 'conversations/c/messages')));
    await assertSucceeds(getDoc(doc(db, `conversations/c/deviceKeys/amy--${KEY}`)));
    await assertSucceeds(setDoc(doc(db, `messageDirectory/user_${uid}/devices/${KEY}`), key(uid)));
    await assertSucceeds(setDoc(doc(db, `messageDirectory/user_${uid}/devices/${KEY}`), key(uid), { merge: true }));
    await assertSucceeds(updateDoc(doc(db, `messageDirectory/user_${uid}`), { publicKey: 'other', updatedAt: serverTimestamp() }));
    await assertSucceeds(setDoc(doc(db, `notificationTokens/${uid}/devices/notify-device-00001`), token(uid)));
  }
});

test('a chat key cannot be swapped under the same device', async () => {
  const db = as('cat', 1);
  await assertSucceeds(setDoc(doc(db, `messageDirectory/user_cat/devices/${KEY}`), key('cat')));
  await assertFails(setDoc(doc(db, `messageDirectory/user_cat/devices/${KEY}`), key('cat', 'swapped'), { merge: true }));
});

test('clients can neither read nor write the device records', async () => {
  for (const path of ['accountLoginDevices/ben', 'accountLoginDevices/ben/devices/x', 'accountLoginDevices/ben/keys/x']) {
    await assertFails(getDoc(doc(as('ben'), path)));
    await assertFails(setDoc(doc(as('ben'), path), { status: 'known' }));
    await assertFails(deleteDoc(doc(as('ben'), path)));
  }
});

const note = (id, people) => ({ id, ownerUid: 'amy', ciphertext: 'x', allowedUsers: people,
  wrappedKeys: Object.fromEntries(people.map(uid => [uid, 'key'])), createdAt: 1, updatedAt: 1 });

test('an ended session cannot share a note, stop sharing it, or read the open invite code', async () => {
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'friendInviteOwners/amy'), { ownerUid: 'amy', code: 'Abc234' });
    await setDoc(doc(db, 'privateEntries/shared'), note('shared', ['amy', 'ben']));
  });
  const old = as('amy', ENDED - 1), current = as('amy');
  await assertFails(getDoc(doc(old, 'friendInviteOwners/amy')));
  await assertFails(setDoc(doc(old, 'privateEntries/new'), note('new', ['amy', 'ben'])));
  await assertFails(setDoc(doc(old, 'privateEntries/shared'), note('shared', ['amy', 'ben', 'cat'])));
  await assertFails(setDoc(doc(old, 'privateEntries/shared'), note('shared', ['amy'])));
  // Writing down what happened is not held back.
  await assertSucceeds(setDoc(doc(old, 'privateEntries/own'), note('own', ['amy'])));
  await assertSucceeds(updateDoc(doc(old, 'privateEntries/shared'), { ciphertext: 'y' }));
  await assertSucceeds(getDoc(doc(current, 'friendInviteOwners/amy')));
  await assertSucceeds(setDoc(doc(current, 'privateEntries/new'), note('new', ['amy', 'ben'])));
  await assertSucceeds(setDoc(doc(current, 'privateEntries/shared'), note('shared', ['amy', 'ben', 'cat'])));
});
