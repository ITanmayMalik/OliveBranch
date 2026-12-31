import {initializeTestEnvironment, assertFails, assertSucceeds} from '@firebase/rules-unit-testing';
import {doc, setDoc, updateDoc, getDoc, serverTimestamp} from 'firebase/firestore';
import {readFile} from 'node:fs/promises';
import {test, before, after} from 'node:test';
let env;
const id = 'rotation-history';
const db = uid => env.authenticatedContext(uid).firestore();
const at = (uid, tail = '') => doc(db(uid), `conversations/${id}${tail}`);
const message = generation => ({senderUid: 'amy', senderUsername: 'amy_name', ciphertext: 'cipher', deleted: false, sentAt: serverTimestamp(), clientSentAt: 1, ...(generation === undefined ? {} : {keyGeneration: generation})});
before(async () => {
 env = await initializeTestEnvironment({projectId: 'demo-olive-rotation', firestore: {host: '127.0.0.1', port: 8180, rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8')}});
 await env.withSecurityRulesDisabled(async context => {
  const admin = context.firestore();
  await setDoc(doc(admin, `conversations/${id}`), {type: 'GROUP', ownerUid: 'amy', friendshipId: id, participantIds: ['amy', 'ben'], participantUsernames: {amy: 'amy_name', ben: 'ben_name'}, lastMessage: 'Secure message', lastMessageId: 'old', lastSenderUid: 'amy', createdAt: new Date(), updatedAt: new Date(), keyGeneration: 1, roomKeyGeneration: 0, roomKeys: {amy: 'old-a', ben: 'old-b'}, participantPublicKeys: {amy: 'amy-key', ben: 'ben-key'}});
  await setDoc(doc(admin, `conversations/${id}/messages/old`), message(0));
  for (const uid of ['amy', 'ben']) {
   await setDoc(doc(admin, `messageDirectory/${uid}_name`), {uid, username: `${uid}_name`, publicKey: `${uid}-key`});
   await setDoc(doc(admin, `messageDirectory/${uid}_name/devices/phone`), {uid, deviceId: 'phone', publicKey: `${uid}-key`});
  }
 });
});
after(async () => env?.cleanup());
test('a pending departure blocks both stale and prematurely labelled sends; only its prepared generation unlocks sending', async () => {
 await assertSucceeds(setDoc(at('amy', '/deviceKeys/amy--phone'), {uid: 'amy', deviceId: 'phone', publicKey: 'amy-key', wrappedKey: 'history-recovery', keyGeneration: 0, updatedAt: serverTimestamp()}));
 await assertFails(setDoc(at('amy', '/messages/stale'), message(0)));
 await assertFails(setDoc(at('amy', '/messages/premature'), message(1)));
 await assertFails(updateDoc(at('amy'), {keyGeneration: 2}));
 await assertFails(updateDoc(at('amy'), {roomKeyGeneration: 1, keyHistory: ''}));
 await assertSucceeds(updateDoc(at('amy'), {roomKeys: {amy: 'new-a', ben: 'new-b'}, participantPublicKeys: {amy: 'amy-key', ben: 'ben-key'}, roomKeyGeneration: 1, keyHistory: 'encrypted-history', accountRoomKeys: {}, accountRoomKeyGeneration: 1, updatedAt: serverTimestamp()}));
 await assertSucceeds(setDoc(at('amy', '/messages/current'), message(1)));
 await assertFails(setDoc(at('amy', '/messages/old-app'), message(undefined)));
 await assertFails(setDoc(at('amy', '/messages/stale-again'), message(0)));
 await assertSucceeds(getDoc(at('ben', '/messages/old')));
 await assertFails(getDoc(at('leaver', '/messages/old')));
 await assertFails(updateDoc(at('amy'), {roomKeyGeneration: 0}));
 await assertFails(updateDoc(at('amy'), {keyHistory: ''}));
 await assertFails(updateDoc(at('amy'), {roomKeys: {amy: 'replacement', ben: 'replacement'}, updatedAt: serverTimestamp()}));
});
test('stale devices, avatars, reactions and call envelopes cannot be published after the key change', async () => {
 const device = {uid: 'amy', deviceId: 'phone', publicKey: 'amy-key', wrappedKey: 'new-envelope', updatedAt: serverTimestamp()};
 await assertFails(setDoc(at('amy', '/deviceKeys/amy--phone'), device));
 await assertSucceeds(setDoc(at('amy', '/deviceKeys/amy--phone'), {...device, keyGeneration: 1}));
 await assertFails(setDoc(at('amy', '/avatars/amy'), {ciphertext: 'picture', updatedAt: serverTimestamp()}));
 await assertSucceeds(setDoc(at('amy', '/avatars/amy'), {ciphertext: 'picture', keyGeneration: 1, updatedAt: serverTimestamp()}));
 await assertFails(updateDoc(at('ben', '/messages/old'), {'reactions.ben': '0:YWJj'}));
 await assertSucceeds(updateDoc(at('ben', '/messages/old'), {'reactions.ben': '1:YWJj'}));
 const call = {callKey: 'rotation-call-0001', epoch: 0, createdBy: 'amy', keys: {'amy--phone': 'sealed'}, createdAt: serverTimestamp(), expiresAt: new Date(Date.now() + 86400000)};
 await assertFails(setDoc(at('amy', '/callKeys/rotation-call-0001_0'), call));
 await assertSucceeds(setDoc(at('amy', '/callKeys/rotation-call-0001_0'), {...call, keyGeneration: 1}));
});

test('a call changes its key while the chat key change after a removal is still pending', async () => {
 await env.withSecurityRulesDisabled(async context => { await setDoc(doc(context.firestore(), 'conversations/pending'), {type: 'GROUP', participantIds: ['amy', 'ben'], keyGeneration: 2, roomKeyGeneration: 1}); });
 const key = (epoch, keyGeneration) => setDoc(doc(db('amy'), `conversations/pending/callKeys/pending-call-0001_${epoch}`), {callKey: 'pending-call-0001', epoch, createdBy: 'amy', keys: {'amy--phone': 'sealed'}, createdAt: serverTimestamp(), expiresAt: new Date(Date.now() + 86400000), keyGeneration});
 await assertFails(key(0, 0));
 await assertFails(key(0, 2));
 await assertSucceeds(key(0, 1));
 await assertFails(setDoc(doc(db('leaver'), 'conversations/pending/callKeys/pending-call-0001_1'), {callKey: 'pending-call-0001', epoch: 1, createdBy: 'leaver', keys: {x: 'sealed'}, createdAt: serverTimestamp(), expiresAt: new Date(Date.now() + 86400000), keyGeneration: 1}));
});

test('a six-person group can complete a key change within the rules evaluation limit', async () => {
 const name = 'rotation-six';
 const ids = ['one', 'two', 'three', 'four', 'five', 'six'];
 const names = Object.fromEntries(ids.map(uid => [uid, `${uid}_name`]));
 const publicKeys = Object.fromEntries(ids.map(uid => [uid, `${uid}-key`]));
 await env.withSecurityRulesDisabled(async context => {
  const admin = context.firestore();
  for (const uid of ids) await setDoc(doc(admin, `messageDirectory/${names[uid]}`), {uid, username: names[uid], publicKey: publicKeys[uid]});
  await setDoc(doc(admin, `conversations/${name}`), {type: 'GROUP', ownerUid: ids[0], friendshipId: name, participantIds: ids, participantUsernames: names, lastMessage: 'Secure message', lastMessageId: 'history', lastSenderUid: ids[0], createdAt: new Date(), updatedAt: new Date(), keyGeneration: 2, roomKeyGeneration: 1, roomKeys: Object.fromEntries(ids.map(uid => [uid, 'old-wrap'])), participantPublicKeys: publicKeys});
 });
 await assertSucceeds(updateDoc(doc(db(ids[0]), `conversations/${name}`), {roomKeys: Object.fromEntries(ids.map(uid => [uid, 'new-wrap'])), participantPublicKeys: publicKeys, roomKeyGeneration: 2, keyHistory: 'encrypted-history', accountRoomKeys: {}, accountRoomKeyGeneration: 2, updatedAt: serverTimestamp()}));
});

test('replaced keys can be read by members and written by nobody', async () => {
 await env.withSecurityRulesDisabled(async context => { await setDoc(doc(context.firestore(), `conversations/${id}/keyArchive/0`), {generation: 0}); });
 await assertSucceeds(getDoc(at('amy', '/keyArchive/0')));
 await assertFails(getDoc(at('mallory', '/keyArchive/0')));
 await assertFails(setDoc(at('amy', '/keyArchive/0'), {generation: 0}));
 await assertFails(setDoc(at('amy', '/keyArchive/9'), {generation: 9}));
});
