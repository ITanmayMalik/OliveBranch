import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, setDoc, getDoc, getDocs, collection, deleteDoc, serverTimestamp } from 'firebase/firestore';
import { readFile } from 'node:fs/promises';
import { before, after, test } from 'node:test';

let env;

before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-olive-chat-avatars',
    firestore: { host: '127.0.0.1', port: 8180, rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8') } });
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'conversations/pair'), { participantIds: ['amy', 'ben'] });
    await setDoc(doc(db, 'conversations/ticket'), { type: 'SUPPORT', participantIds: ['amy', 'sam'], ownerUid: 'amy', staffUid: 'sam' });
    await setDoc(doc(db, 'conversations/ticket/avatars/amy'), { ciphertext: 'x', updatedAt: new Date(0) });
  });
});

after(async () => { await env?.cleanup(); });

const as = uid => env.authenticatedContext(uid).firestore();
const picture = () => ({ ciphertext: 'sealed', updatedAt: serverTimestamp() });

test('members of a personal chat write only their own picture and read each other', async () => {
  await assertSucceeds(setDoc(doc(as('amy'), 'conversations/pair/avatars/amy'), picture()));
  await assertSucceeds(getDoc(doc(as('ben'), 'conversations/pair/avatars/amy')));
  await assertSucceeds(getDocs(collection(as('ben'), 'conversations/pair/avatars')));
  await assertFails(setDoc(doc(as('ben'), 'conversations/pair/avatars/amy'), picture()));
  await assertFails(deleteDoc(doc(as('ben'), 'conversations/pair/avatars/amy')));
  await assertFails(setDoc(doc(as('amy'), 'conversations/pair/avatars/amy'), { ...picture(), note: 'x' }));
  await assertFails(setDoc(doc(as('amy'), 'conversations/pair/avatars/amy'), { ...picture(), ciphertext: 'x'.repeat(60001) }));
  await assertSucceeds(deleteDoc(doc(as('amy'), 'conversations/pair/avatars/amy')));
});

test('outsiders and signed out visitors see and write no pictures', async () => {
  await assertFails(getDocs(collection(as('eve'), 'conversations/pair/avatars')));
  await assertFails(setDoc(doc(as('eve'), 'conversations/pair/avatars/eve'), picture()));
  await assertFails(getDocs(collection(env.unauthenticatedContext().firestore(), 'conversations/pair/avatars')));
});

test('a staff ticket never accepts or serves a picture', async () => {
  await assertFails(setDoc(doc(as('amy'), 'conversations/ticket/avatars/amy'), picture()));
  await assertFails(getDoc(doc(as('sam'), 'conversations/ticket/avatars/amy')));
  await assertFails(getDocs(collection(as('sam'), 'conversations/ticket/avatars')));
});
