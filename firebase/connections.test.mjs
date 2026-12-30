import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { collection, deleteDoc, doc, getDoc, getDocs, serverTimestamp, setDoc, updateDoc } from 'firebase/firestore';
import { get, ref, set, update } from 'firebase/database';
import { readFile } from 'node:fs/promises';
import { after, before, test } from 'node:test';

// After ann removed bob. Cat is still connected to ann.
let env;
const HOUR = 3_600_000;
const EXPIRES = Date.now() + HOUR;
const as = uid => env.authenticatedContext(uid).firestore();
const live = uid => env.authenticatedContext(uid).database();

before(async () => {
  const rules = name => readFile(new URL(name, import.meta.url), 'utf8');
  env = await initializeTestEnvironment({ projectId: 'demo-olive-connections',
    firestore: { host: '127.0.0.1', port: 8180, rules: await rules('./firestore.rules') },
    database: { host: '127.0.0.1', port: 9100, rules: await rules('./database.rules.json') } });
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    const chat = { participantIds: ['ann', 'bob'], participantUsernames: { ann: 'ann_a', bob: 'bob_b' }, lastMessage: '',
      lastMessageId: 'm', friendshipId: 'ann--bob', type: 'DIRECT' };
    await setDoc(doc(db, 'conversations/ann--bob'), { ...chat, closedAt: new Date() });
    await setDoc(doc(db, 'conversations/ann--bob/messages/m'), { senderUid: 'ann', ciphertext: 'old', deleted: false });
    await setDoc(doc(db, 'conversations/ann--bob/callKeys/old'), { keys: {} });
    await setDoc(doc(db, 'conversations/ticket'), { ...chat, type: 'SUPPORT', closedAt: new Date() });
    for (const uid of ['ann', 'bob']) {
      await setDoc(doc(db, `messageDirectory/${chat.participantUsernames[uid]}`), { uid, publicKey: uid });
      await setDoc(doc(db, `messageDirectory/${chat.participantUsernames[uid]}/devices/phone`), { uid, publicKey: uid });
    }
    await setDoc(doc(db, 'connectionBlocks/ann/people/bob'), { username: 'bob_b', blockedAt: 1 });
    await setDoc(doc(db, 'connectionCleanups/ann--bob'), { actorUid: 'ann', otherUid: 'bob' });
  });
});

after(async () => { await env?.cleanup(); });

const seed = action => env.withSecurityRulesDisabled(context => action(context.database()));

test('only the person who blocked can read the block, and no app can write one', async () => {
  await assertSucceeds(getDoc(doc(as('ann'), 'connectionBlocks/ann/people/bob')));
  await assertSucceeds(getDocs(collection(as('ann'), 'connectionBlocks/ann/people')));
  for (const uid of ['bob', 'cat']) {
    await assertFails(getDoc(doc(as(uid), 'connectionBlocks/ann/people/bob')));
    await assertFails(getDocs(collection(as(uid), 'connectionBlocks/ann/people')));
  }
  await assertFails(deleteDoc(doc(as('ann'), 'connectionBlocks/ann/people/bob')));
  await assertFails(setDoc(doc(as('ann'), 'connectionBlocks/ann/people/cat'), { username: 'cat' }));
  for (const uid of ['ann', 'bob']) await assertFails(getDoc(doc(as(uid), 'connectionCleanups/ann--bob')));
});

test('a closed private chat keeps its history and accepts nothing new', async () => {
  const at = (uid, path) => doc(as(uid), `conversations/ann--bob/${path}`);
  for (const uid of ['ann', 'bob']) {
    await assertSucceeds(getDoc(at(uid, 'messages/m')));
    await assertFails(setDoc(at(uid, `messages/${uid}`), { senderUid: uid, senderUsername: `${uid}_${uid[0]}`, ciphertext: 'x',
      deleted: false, clientSentAt: 1 }));
    await assertFails(getDoc(at(uid, 'callKeys/old')));
    await assertFails(setDoc(at(uid, `readState/${uid}`), { upTo: 1, updatedAt: serverTimestamp() }));
    await assertFails(setDoc(at(uid, `avatars/${uid}`), { ciphertext: 'x', updatedAt: serverTimestamp() }));
    await assertFails(updateDoc(doc(as(uid), 'conversations/ann--bob'), { lastMessage: 'x', updatedAt: serverTimestamp() }));
  }
  const key = uid => ({ uid, deviceId: 'phone', publicKey: uid, wrappedKey: 'k', updatedAt: serverTimestamp() });
  await assertSucceeds(setDoc(at('ann', 'deviceKeys/ann--phone'), key('ann')));
  await assertFails(setDoc(at('ann', 'deviceKeys/bob--phone'), key('bob')));
  await assertSucceeds(setDoc(doc(as('ann'), 'conversations/ticket/deviceKeys/bob--phone'), key('bob')));
  // Without a connection the other person's keys cannot be fetched.
  await assertFails(getDoc(doc(as('bob'), 'messageDirectory/ann_a')));
  await assertFails(getDocs(collection(as('bob'), 'messageDirectory/ann_a/devices')));
});

test('a removed person cannot read live location, even when an old phone keeps naming them', async () => {
  const always = contact => ({ [contact]: { shareId: `share-${contact}`, wrappedKey: 'key', ciphertext: 'x', updatedAt: Date.now(), active: true } });
  await seed(async db => {
    await set(ref(db, 'endedConnections/ann/bob'), { id: 'one', expiresAt: EXPIRES });
    await set(ref(db, 'liveLocationAlways/ann'), { ...always('bob'), ...always('cat') });
  });
  const share = { ciphertext: 'x', updatedAt: Date.now(), active: true, expiresAt: EXPIRES, trailExpiresAt: EXPIRES,
    authorized: { bob: true, cat: true } };
  // The upload itself still works, because it also serves the people who are left.
  await assertSucceeds(set(ref(live('ann'), 'liveLocations/ann'), share));
  for (const path of ['liveLocations/ann', 'liveLocationTrails/ann']) {
    await assertFails(get(ref(live('bob'), path)));
    await assertSucceeds(get(ref(live('cat'), path)));
  }
  await assertFails(get(ref(live('bob'), 'liveLocationAlways/ann/bob')));
  await assertSucceeds(get(ref(live('cat'), 'liveLocationAlways/ann/cat')));
  await assertFails(set(ref(live('ann'), 'liveLocationAlways/ann/bob'), always('bob').bob));
  await assertSucceeds(update(ref(live('ann'), 'liveLocationAlways/ann/cat'), { ciphertext: 'y', updatedAt: Date.now() }));
  for (const uid of ['ann', 'bob']) {
    await assertFails(get(ref(live(uid), 'endedConnections/ann/bob')));
    await assertFails(set(ref(live(uid), 'endedConnections/ann/bob'), null));
  }

  // Connected again: the share from before stays closed to bob, and only a new one opens.
  await seed(db => set(ref(db, 'endedConnections/ann/bob'), { expiresAt: EXPIRES }));
  for (const path of ['liveLocations/ann', 'liveLocationTrails/ann']) await assertFails(get(ref(live('bob'), path)));
  const next = { expiresAt: EXPIRES + 1000, trailExpiresAt: EXPIRES + 1000 };
  await assertSucceeds(set(ref(live('ann'), 'liveLocations/ann'), { ...share, ...next }));
  for (const path of ['liveLocations/ann', 'liveLocationTrails/ann']) await assertSucceeds(get(ref(live('bob'), path)));
  await assertSucceeds(set(ref(live('ann'), 'liveLocationAlways/ann/bob'), { ...always('bob').bob, shareId: 'share-new', wrappedKey: 'new' }));
});

test('an SOS place does not depend on connections', async () => {
  await seed(async db => {
    await set(ref(db, 'openEmergencies/ann'), true);
    await set(ref(db, 'endedConnections/ann'), { bob: { id: 'one' } });
  });
  const owner = env.authenticatedContext('ann', { role: 'USER' }).database();
  await assertSucceeds(set(ref(owner, 'adminLiveLocations/ann'),
    { name: 'Ann', latitude: 1, longitude: 1, accuracy: 5, updatedAt: Date.now(), active: true }));
  await assertSucceeds(get(ref(env.authenticatedContext('admin', { role: 'ADMIN' }).database(), 'adminLiveLocations')));
});
