import {initializeTestEnvironment, assertFails, assertSucceeds} from '@firebase/rules-unit-testing';
import {deleteDoc, doc, getDocs, collection, setDoc, updateDoc, serverTimestamp} from 'firebase/firestore';
import {readFile} from 'node:fs/promises';
import {test, before, after, beforeEach} from 'node:test';

// One member of a chat must not be able to overwrite another member's working key copies.
let env;
const id = 'key-protection';
const ids = Array.from({length: 8}, (_, index) => `member-${index}`);
const name = uid => uid.replace('-', '_');
const db = uid => env.authenticatedContext(uid).firestore();
const chat = uid => doc(db(uid), `conversations/${id}`);
const deviceKey = (uid, owner) => doc(db(uid), `conversations/${id}/deviceKeys/${owner}--phone`);
const copy = (owner, extra = {}) => ({uid: owner, deviceId: 'phone', publicKey: `${owner}-key`, wrappedKey: 'good',
  keyGeneration: 1, updatedAt: serverTimestamp(), ...extra});
const recovery = (wrappedKey, keyId = 'k1') => ({keyId, epoch: 1, algorithm: 'RSA-OAEP-256', wrappedKey});
const write = (uid, accountRoomKeys) => updateDoc(chat(uid), {accountRoomKeys, accountRoomKeyGeneration: 1, updatedAt: serverTimestamp()});
const all = wrappedKey => Object.fromEntries(ids.map(uid => [uid, recovery(wrappedKey)]));

before(async () => {
  env = await initializeTestEnvironment({projectId: 'demo-olive-key-protection', firestore: {host: '127.0.0.1', port: 8180,
    rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8')}});
});
after(async () => { await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async context => {
    const admin = context.firestore();
    await setDoc(doc(admin, `conversations/${id}`), {type: 'GROUP', ownerUid: ids[0], friendshipId: id, participantIds: ids,
      participantUsernames: Object.fromEntries(ids.map(uid => [uid, name(uid)])), lastMessage: 'Secure message',
      lastMessageId: 'm1', lastSenderUid: ids[0], createdAt: new Date(), updatedAt: new Date(), keyGeneration: 1,
      roomKeyGeneration: 1, keyHistory: 'history', accountRoomKeyGeneration: 1, accountRoomKeys: all('good'),
      roomKeys: Object.fromEntries(ids.map(uid => [uid, 'good'])),
      participantPublicKeys: Object.fromEntries(ids.map(uid => [uid, `${uid}-key`]))});
    for (const uid of ids) {
      await setDoc(doc(admin, `messageDirectory/${name(uid)}`), {uid, username: name(uid), publicKey: `${uid}-key`});
      await setDoc(doc(admin, `messageDirectory/${name(uid)}/devices/phone`), {uid, deviceId: 'phone', publicKey: `${uid}-key`});
      await setDoc(doc(admin, `accountKeyDirectories/${uid}`), {ownerUid: uid, keyId: 'k1', epoch: 1});
    }
  });
});

test('a member can fill in a missing device copy but cannot overwrite a current one', async () => {
  await assertSucceeds(setDoc(deviceKey(ids[1], ids[0]), copy(ids[0])));
  await assertFails(setDoc(deviceKey(ids[1], ids[0]), copy(ids[0], {wrappedKey: 'junk'})));
  await assertSucceeds(setDoc(deviceKey(ids[0], ids[0]), copy(ids[0], {wrappedKey: 'renewed by its owner'})));
  await assertSucceeds(getDocs(collection(db(ids[1]), `conversations/${id}/deviceKeys`)));
});

test('a copy from before a key change can be renewed by any member', async () => {
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), `conversations/${id}/deviceKeys/${ids[0]}--phone`), copy(ids[0], {keyGeneration: 0}));
  });
  await assertSucceeds(setDoc(deviceKey(ids[1], ids[0]), copy(ids[0])));
});

test('only the owner of a device copy can remove it', async () => {
  await assertSucceeds(setDoc(deviceKey(ids[0], ids[0]), copy(ids[0])));
  await assertFails(deleteDoc(deviceKey(ids[1], ids[0])));
  await assertSucceeds(deleteDoc(deviceKey(ids[0], ids[0])));
});

test('a member cannot replace another member\'s current recovery copy', async () => {
  for (const victim of [ids[0], ids[3], ids[7]]) {
    await assertFails(write(ids[1], {...all('good'), [victim]: recovery('junk')}));
    await assertFails(write(ids[1], {...all('good'), [victim]: recovery('junk', 'forged')}));
  }
  await assertSucceeds(write(ids[1], {...all('good'), [ids[1]]: recovery('mine')}));
  await assertSucceeds(write(ids[7], {...all('good'), [ids[1]]: recovery('mine'), [ids[7]]: recovery('mine')}));
});

test('a missing recovery copy can be published for another member, who alone can change it', async () => {
  const missing = all('good');
  delete missing[ids[2]];
  await env.withSecurityRulesDisabled(async context => {
    await updateDoc(doc(context.firestore(), `conversations/${id}`), {accountRoomKeys: missing});
  });
  await assertSucceeds(write(ids[1], {...missing, [ids[2]]: recovery('added')}));
  await assertFails(write(ids[1], {...missing, [ids[2]]: recovery('changed')}));
  await assertSucceeds(write(ids[2], {...missing, [ids[2]]: recovery('changed')}));
});

const publicKeys = changes => ({...Object.fromEntries(ids.map(uid => [uid, `${uid}-key`])), ...changes});
const rekey = (uid, changes, members = ids) => updateDoc(chat(uid), {
  participantPublicKeys: {...publicKeys({}), ...changes},
  roomKeys: {...Object.fromEntries(members.map(member => [member, 'good'])),
    ...Object.fromEntries(Object.keys(changes).map(member => [member, 'junk']))},
  updatedAt: serverTimestamp()});

test('a later member\'s key is replaced only with the key they published', async () => {
  for (const victim of [ids[2], ids[5], ids[6], ids[7]]) {
    await assertFails(rekey(ids[1], {[victim]: 'forged'}));
  }
  await env.withSecurityRulesDisabled(async context => {
    for (const uid of [ids[6], ids[7]]) {
      await updateDoc(doc(context.firestore(), `messageDirectory/${name(uid)}`), {publicKey: `${uid}-new`});
    }
  });
  await assertSucceeds(rekey(ids[1], {[ids[6]]: `${ids[6]}-new`, [ids[7]]: `${ids[7]}-new`}));
});

test('a large chat can replace a late member\'s key, and only with the published one', async () => {
  const many = Array.from({length: 20}, (_, index) => `member-${index}`);
  const keys = Object.fromEntries(many.map(uid => [uid, `${uid}-key`]));
  await env.withSecurityRulesDisabled(async context => {
    const admin = context.firestore();
    await updateDoc(doc(admin, `conversations/${id}`), {participantIds: many, participantPublicKeys: keys,
      participantUsernames: Object.fromEntries(many.map(uid => [uid, name(uid)])),
      roomKeys: Object.fromEntries(many.map(uid => [uid, 'good']))});
    for (const uid of many) {
      await setDoc(doc(admin, `messageDirectory/${name(uid)}`), {uid, username: name(uid), publicKey: uid === many[19] ? `${uid}-new` : `${uid}-key`});
    }
  });
  const replace = (member, key = `${member}-new`) => updateDoc(chat(ids[1]), {participantPublicKeys: {...keys, [member]: key},
    roomKeys: {...Object.fromEntries(many.map(uid => [uid, 'good'])), [member]: 'renewed'}, updatedAt: serverTimestamp()});
  await assertFails(replace(many[19], 'forged'));
  await assertSucceeds(replace(many[19]));
});

test('a chat with no messages can have every current copy replaced, and no longer once it has one', async () => {
  await assertSucceeds(setDoc(deviceKey(ids[0], ids[0]), copy(ids[0])));
  await env.withSecurityRulesDisabled(async context => {
    await updateDoc(doc(context.firestore(), `conversations/${id}`), {lastMessageId: ''});
  });
  await assertSucceeds(setDoc(deviceKey(ids[1], ids[0]), copy(ids[0], {wrappedKey: 'new key'})));
  await assertSucceeds(write(ids[1], all('new key')));
  await env.withSecurityRulesDisabled(async context => {
    await updateDoc(doc(context.firestore(), `conversations/${id}`), {lastMessageId: 'm1'});
  });
  await assertFails(setDoc(deviceKey(ids[1], ids[0]), copy(ids[0], {wrappedKey: 'junk'})));
  await assertFails(write(ids[1], {...all('new key'), [ids[6]]: recovery('junk')}));
});

test('a later member added to a chat gets the key they published', async () => {
  const added = publicKeys({});
  delete added[ids[7]];
  await env.withSecurityRulesDisabled(async context => {
    await updateDoc(doc(context.firestore(), `conversations/${id}`), {participantPublicKeys: added});
  });
  await assertFails(rekey(ids[1], {[ids[7]]: 'forged'}));
  await assertSucceeds(rekey(ids[1], {[ids[7]]: `${ids[7]}-key`}));
});

test('two keys can be checked at once, wherever their members are listed', async () => {
  const many = Array.from({length: 25}, (_, index) => `member-${index}`);
  const keys = Object.fromEntries(many.map(uid => [uid, `${uid}-key`]));
  for (const changed of [[6], [13], [21], [22], [24], [6, 7], [2, 24], [17, 24]].map(list => list.map(index => many[index]))) {
    await env.withSecurityRulesDisabled(async context => {
      const admin = context.firestore();
      await updateDoc(doc(admin, `conversations/${id}`), {participantIds: many, participantPublicKeys: keys,
        participantUsernames: Object.fromEntries(many.map(uid => [uid, name(uid)])),
        roomKeys: Object.fromEntries(many.map(uid => [uid, 'good']))});
      for (const uid of many) {
        await setDoc(doc(admin, `messageDirectory/${name(uid)}`),
          {uid, username: name(uid), publicKey: changed.includes(uid) ? `${uid}-new` : `${uid}-key`});
      }
    });
    const replace = forged => updateDoc(chat(ids[1]), {
      participantPublicKeys: {...keys, ...Object.fromEntries(changed.map(uid => [uid, uid === forged ? 'forged' : `${uid}-new`]))},
      roomKeys: {...Object.fromEntries(many.map(uid => [uid, 'good'])), ...Object.fromEntries(changed.map(uid => [uid, 'renewed']))},
      updatedAt: serverTimestamp()});
    for (const uid of changed) await assertFails(replace(uid));
    await assertSucceeds(replace());
  }
});
