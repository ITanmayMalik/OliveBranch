import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, setDoc, getDoc, getDocs, collection, updateDoc, deleteDoc, deleteField, serverTimestamp } from 'firebase/firestore';
import { readFile } from 'node:fs/promises';
import { before, after, test } from 'node:test';

let env;

before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-olive-chat-extras',
    firestore: { host: '127.0.0.1', port: 8180, rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8') } });
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    for (const [id, extra] of [['open', {}], ['closed', { closedAt: new Date() }]]) {
      await setDoc(doc(db, `conversations/${id}`), { participantIds: ['amy', 'ben'], ...extra });
      await setDoc(doc(db, `conversations/${id}/messages/m1`), { senderUid: 'amy', senderUsername: 'amy', sentAt: new Date(0), clientSentAt: 0, ciphertext: 'x', deleted: false });
      await setDoc(doc(db, `conversations/${id}/messages/gone`), { senderUid: 'amy', senderUsername: 'amy', sentAt: new Date(0), clientSentAt: 0, ciphertext: 'x', deleted: true });
    }
  });
});

after(async () => { await env?.cleanup(); });

const as = uid => env.authenticatedContext(uid).firestore();

test('members record only their own read position', async () => {
  const mark = { upTo: 1000, updatedAt: serverTimestamp() };
  await assertSucceeds(setDoc(doc(as('ben'), 'conversations/open/readState/ben'), mark));
  await assertSucceeds(setDoc(doc(as('ben'), 'conversations/open/readState/ben'), { ...mark, upTo: 2000 }));
  await assertSucceeds(getDocs(collection(as('amy'), 'conversations/open/readState')));
  await assertFails(setDoc(doc(as('ben'), 'conversations/open/readState/amy'), mark));
  await assertFails(setDoc(doc(as('ben'), 'conversations/open/readState/ben'), { ...mark, note: 'x' }));
  await assertFails(setDoc(doc(as('ben'), 'conversations/open/readState/ben'), { ...mark, upTo: 'now' }));
  await assertFails(deleteDoc(doc(as('ben'), 'conversations/open/readState/ben')));
  await assertFails(getDoc(doc(as('eve'), 'conversations/open/readState/ben')));
  await assertFails(setDoc(doc(as('eve'), 'conversations/open/readState/eve'), mark));
});

test('members change only their own reaction on a live message in an open chat', async () => {
  const message = uid => doc(as(uid), 'conversations/open/messages/m1');
  await assertSucceeds(updateDoc(message('ben'), { 'reactions.ben': 'sealed' }));
  await assertSucceeds(updateDoc(message('amy'), { 'reactions.amy': 'sealed' }));
  await assertFails(updateDoc(message('ben'), { 'reactions.amy': 'forged' }));
  await assertFails(updateDoc(message('ben'), { 'reactions.amy': deleteField() }));
  await assertFails(updateDoc(message('ben'), { 'reactions.ben': 'x'.repeat(201) }));
  await assertFails(updateDoc(message('ben'), { 'reactions.ben': 'sealed', ciphertext: 'edited' }));
  await assertFails(updateDoc(message('eve'), { 'reactions.eve': 'sealed' }));
  await assertSucceeds(updateDoc(message('ben'), { 'reactions.ben': deleteField() }));
  await assertFails(updateDoc(doc(as('ben'), 'conversations/open/messages/gone'), { 'reactions.ben': 'sealed' }));
  await assertFails(updateDoc(doc(as('ben'), 'conversations/closed/messages/m1'), { 'reactions.ben': 'sealed' }));
  // Unsending still works on a message that has reactions.
  await assertSucceeds(updateDoc(message('amy'), { deleted: true, ciphertext: 'Message unsent', deletedAt: serverTimestamp() }));
});
