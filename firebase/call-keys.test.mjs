import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { collection, deleteDoc, doc, getDocs, query, serverTimestamp, setDoc, updateDoc, where } from 'firebase/firestore';
import { readFile } from 'node:fs/promises';
import { after, before, test } from 'node:test';

let env;
const CALL = 'call-key-name-0001';

before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-olive-call-keys',
    firestore: { host: '127.0.0.1', port: 8180, rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8') } });
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    for (const [id, extra] of [['open', {}], ['closed', { closedAt: new Date() }], ['ticket', { type: 'SUPPORT' }]]) {
      await setDoc(doc(db, `conversations/${id}`), { participantIds: ['amy', 'ben', 'old'], ...extra });
    }
    await setDoc(doc(db, 'accountLoginDevices/old'), { validAfter: 9999999999 });
  });
});

after(async () => { await env?.cleanup(); });

const as = uid => env.authenticatedContext(uid).firestore();
const key = (uid, epoch, extra = {}) => ({ callKey: CALL, epoch, createdBy: uid, keys: { 'amy--phone': 'sealed' },
  createdAt: serverTimestamp(), expiresAt: new Date(Date.now() + 86400000), ...extra });
const at = (uid, epoch, chat = 'open', name = CALL) => doc(as(uid), `conversations/${chat}/callKeys/${name}_${epoch}`);

test('members share call keys in order and nobody can change or remove one', async () => {
  await assertFails(setDoc(at('amy', 1), key('amy', 1)));
  await assertSucceeds(setDoc(at('amy', 0), key('amy', 0)));
  await assertSucceeds(setDoc(at('ben', 1), key('ben', 1)));
  await assertFails(setDoc(at('amy', 1), key('amy', 1)));
  await assertFails(updateDoc(at('ben', 1), { keys: { 'amy--phone': 'forged' } }));
  await assertFails(deleteDoc(at('ben', 1)));
  await assertSucceeds(getDocs(query(collection(as('ben'), 'conversations/open/callKeys'), where('callKey', '==', CALL))));
});

test('outsiders, ended sessions, closed chats and support tickets have no call keys', async () => {
  for (const uid of ['eve', 'old']) {
    await assertFails(getDocs(collection(as(uid), 'conversations/open/callKeys')));
    await assertFails(setDoc(at(uid, 0, 'open', 'another-key-name-01'), key(uid, 0, { callKey: 'another-key-name-01' })));
  }
  await assertFails(setDoc(at('amy', 0, 'closed'), key('amy', 0)));
  await assertFails(setDoc(at('amy', 0, 'ticket'), key('amy', 0)));
  await assertFails(getDocs(collection(as('amy'), 'conversations/ticket/callKeys')));
});

test('a call key must be well formed and signed with the sender\'s own account', async () => {
  const name = 'third-key-name-0001';
  const bad = extra => setDoc(at('amy', 0, 'open', name), key('amy', 0, { callKey: name, ...extra }));
  await assertFails(bad({ createdBy: 'ben' }));
  await assertFails(bad({ callKey: 'some-other-name-01' }));
  await assertFails(bad({ secret: 'plain' }));
  await assertFails(bad({ keys: {} }));
  await assertFails(bad({ epoch: 5 }));
  await assertFails(bad({ expiresAt: new Date(Date.now() + 30 * 86400000) }));
  await assertSucceeds(bad({}));
});
