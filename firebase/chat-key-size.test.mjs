import {initializeTestEnvironment, assertFails, assertSucceeds} from '@firebase/rules-unit-testing';
import {doc, setDoc, updateDoc, serverTimestamp, writeBatch} from 'firebase/firestore';
import {readFile} from 'node:fs/promises';
import {test, before, after, beforeEach} from 'node:test';

// The app sets and changes a chat key with one write that covers every member. Firestore refuses a write whose rule
// needs more than 1000 expressions, so these send what the Android app and the website send, at every chat size.
let env;
const sizes = [2, 3, 4, 6, 7, 12, 25];
const keyId = '123e4567-e89b-42d3-a456-426614174000';
const people = size => Array.from({length: size}, (_, index) => `person-${index}`);
const name = uid => uid.replace('-', '_');
const each = (ids, value) => Object.fromEntries(ids.map(uid => [uid, value(uid)]));
const publicKeys = ids => each(ids, uid => `${uid}-key`);
const recovery = (uid, extra = {}) => ({keyId, epoch: 1, algorithm: 'RSA-OAEP-256', wrappedKey: `${uid}-recovery`, ...extra});
const token = {firebase: {sign_in_provider: 'password'}, auth_time: 2000};
const db = (uid, role = 'USER') => env.authenticatedContext(uid, {...token, role}).firestore();

// What a group looks like when the server has just made it.
const newGroup = (id, ids) => ({type: 'GROUP', ownerUid: ids[0], friendshipId: id, participantIds: ids,
  participantUsernames: each(ids, name), createdAt: new Date(), updatedAt: new Date(),
  lastMessage: '', lastMessageId: '', lastSenderUid: ''});
// The same group in use, just after the server removed somebody and asked for a new key.
const afterLeaving = (id, ids) => ({...newGroup(id, ids), lastMessage: 'Secure message', lastMessageId: 'm1', lastSenderUid: ids[0],
  keyGeneration: 2, roomKeyGeneration: 1, keyHistory: 'history-1', roomKeys: each(ids, uid => `${uid}-old`),
  participantPublicKeys: publicKeys(ids), accountRoomKeys: each(ids, uid => recovery(uid, {wrappedKey: 'old'})), accountRoomKeyGeneration: 1});
// A ticket with every optional field.
const ticket = (id, ids, base) => ({...base(id, ids), type: 'SUPPORT', staffUid: ids[1], adminUid: ids[2] ?? '', supportOrigin: 'SUPPORT',
  supportTag: 'NEEDS_ADMIN', ticketNumber: 4, requestSource: 'GROUP_CHAT', sourceConversationId: 'source', supportConversationId: 'other',
  staffClockedOutAt: 5, staffHandoverChoice: 'WAIT', plansCompleted: true});

const firstKey = ids => ({roomKeys: each(ids, uid => `${uid}-wrap`), participantPublicKeys: publicKeys(ids), roomKeyGeneration: 0,
  keyHistory: '', updatedAt: serverTimestamp()});
const keyChange = (ids, generation, keyHistory = 'history-2') => ({...firstKey(ids), roomKeyGeneration: generation, keyHistory,
  accountRoomKeys: each(ids, uid => recovery(uid)), accountRoomKeyGeneration: generation});

const save = (id, data) => env.withSecurityRulesDisabled(context => setDoc(doc(context.firestore(), `conversations/${id}`), data));
const send = (id, uid, data, role) => updateDoc(doc(db(uid, role), `conversations/${id}`), data);

before(async () => {
  env = await initializeTestEnvironment({projectId: 'demo-olive-key-size', firestore: {host: '127.0.0.1', port: 8180,
    rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8')}});
});
after(async () => env?.cleanup());
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async context => {
    const batch = writeBatch(context.firestore());
    for (const uid of people(40)) {
      batch.set(doc(context.firestore(), `messageDirectory/${name(uid)}`), {uid, username: name(uid), publicKey: `${uid}-key`});
      batch.set(doc(context.firestore(), `accountKeyDirectories/${uid}`), {ownerUid: uid, keyId, epoch: 1, algorithm: 'RSA-OAEP-256'});
      batch.set(doc(context.firestore(), `accountLoginDevices/${uid}`), {validAfter: 1000});
    }
    await batch.commit();
  });
});

for (const size of sizes) {
  const ids = people(size);
  const last = ids[size - 1];
  for (const [kind, wrap, id, role] of [['group', (i, p, base) => base(i, p), 'size-group', 'USER'],
    ['ticket', ticket, `support-${ids[0]}-ticket`, 'STAFF']]) {
    test(`a ${kind} of ${size} sets its first key`, async () => {
      await save(id, wrap(id, ids, newGroup));
      await assertSucceeds(send(id, last, firstKey(ids), role));
    });
    test(`a ${kind} of ${size} sets its first key after the website prepared it`, async () => {
      await save(id, {...wrap(id, ids, newGroup), keyGeneration: 1});
      await assertSucceeds(send(id, last, keyChange(ids, 1, ''), role));
    });
    test(`a ${kind} of ${size} changes its key after a member leaves`, async () => {
      await save(id, wrap(id, ids, afterLeaving));
      await assertSucceeds(send(id, last, keyChange(ids, 2), role));
      await assertSucceeds(send(id, last, {lastMessage: 'Secure message', lastMessageId: 'm2', lastSenderUid: last,
        updatedAt: serverTimestamp()}, role));
    });
    test(`a ${kind} of ${size} changes its key when everybody also has a new public key`, async () => {
      await save(id, {...wrap(id, ids, afterLeaving), participantPublicKeys: each(ids, uid => `${uid}-older`)});
      await assertSucceeds(send(id, last, keyChange(ids, 2), role));
    });
    test(`a ${kind} of ${size} replaces an unused key and stores recovery copies`, async () => {
      await save(id, {...wrap(id, ids, newGroup), ...firstKey(ids)});
      await assertSucceeds(send(id, last, {...firstKey(ids), roomKeys: each(ids, () => 'again')}, role));
      await assertSucceeds(send(id, last, {accountRoomKeys: each(ids, uid => recovery(uid)), accountRoomKeyGeneration: 0,
        updatedAt: serverTimestamp()}, role));
    });
  }
}

// Two people with a new phone when somebody leaves: the change must look up both keys, wherever they are listed.
for (const [size, renewed] of [[7, [5, 6]], [7, [2, 6]], [7, [2, 3, 4, 5]], [25, [24]], [25, [23, 24]], [25, [2, 24]], [25, [0, 1, 17, 24]]]) {
  test(`a group of ${size} changes its key when members ${renewed.join(', ')} have new public keys`, async () => {
    const ids = people(size);
    await save('size-group', {...afterLeaving('size-group', ids),
      participantPublicKeys: each(ids, uid => `${uid}-${renewed.includes(ids.indexOf(uid)) ? 'older' : 'key'}`)});
    for (const index of renewed) {
      const change = keyChange(ids, 2);
      change.participantPublicKeys[ids[index]] = 'forged';
      await assertFails(send('size-group', ids[1], change));
    }
    await assertSucceeds(send('size-group', ids[1], keyChange(ids, 2)));
  });
}

// Every refusal below differs in one way from a write that is allowed at the end, so the limit is not what stops it.
for (const size of [3, 6, 7, 25]) {
  test(`a group of ${size} refuses a key change that breaks a rule`, async () => {
    const ids = people(size);
    const last = ids[size - 1];
    const id = 'size-group';
    const good = keyChange(ids, 2);
    const without = (values, uid) => Object.fromEntries(Object.entries(values).filter(([key]) => key !== uid));
    await save(id, afterLeaving(id, ids));
    await assertFails(send(id, 'person-39', good));
    for (const uid of [ids[0], ids[1], ids[2], last]) {
      await assertFails(send(id, ids[1], {...good, participantPublicKeys: {...good.participantPublicKeys, [uid]: 'forged'}}));
      await assertFails(send(id, ids[1], {...good, roomKeys: without(good.roomKeys, uid)}));
    }
    for (const bad of [
      // The person who left cannot be given the new key.
      {roomKeys: {...good.roomKeys, 'person-39': 'wrap'}},
      {participantPublicKeys: {...good.participantPublicKeys, 'person-39': 'person-39-key'}},
      {accountRoomKeys: {...good.accountRoomKeys, 'person-39': recovery('person-39')}},
      // Only the server picks the generation, and history cannot be dropped.
      {roomKeyGeneration: 1}, {roomKeyGeneration: 3}, {keyGeneration: 3}, {keyHistory: ''}, {accountRoomKeyGeneration: 1},
      // Copies must be well formed, and recovery copies must match the published account key.
      {roomKeys: {...good.roomKeys, [ids[0]]: 5}}, {roomKeys: {...good.roomKeys, [ids[1]]: 'x'.repeat(1001)}},
      ...[{keyId: 'forged'}, {epoch: 2}, {algorithm: 'none'}, {wrappedKey: ''}, {wrappedKey: 5}, {wrappedKey: 'x'.repeat(769)}, {note: 'x'}]
        .map(extra => ({accountRoomKeys: {...good.accountRoomKeys, [ids[1]]: recovery(ids[1], extra)}})),
      // Nothing else may change with the key.
      {participantIds: ids.slice(0, 2)}, {ownerUid: ids[1]}, {lastMessageId: ''}, {lastMessage: 'x'}, {type: 'SUPPORT'}, {note: 'x'},
    ]) await assertFails(send(id, ids[1], {...good, ...bad}));
    await assertSucceeds(send(id, ids[1], good));
    // The change is finished, so the same write cannot replace the key again.
    await assertFails(send(id, ids[1], {...good, roomKeys: each(ids, () => 'again')}));
    await assertFails(send(id, ids[1], keyChange(ids, 3)));
  });
}
