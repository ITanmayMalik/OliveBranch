import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, setDoc, getDoc, getDocs, collection, query, where, updateDoc, serverTimestamp } from 'firebase/firestore';
import { ref as place, get, set } from 'firebase/database';
import { ref as file, uploadBytes, getBytes } from 'firebase/storage';
import { readFile } from 'node:fs/promises';
import { before, after, test } from 'node:test';

let env;
const ENDED = 1_700_000_000, ALIAS = '123456789012345678901234', PLAN = 'support-owner-1';
const rules = name => readFile(new URL(`./${name}`, import.meta.url), 'utf8');

before(async () => {
  env = await initializeTestEnvironment({ projectId: 'demo-olive-rules',
    firestore: { host: '127.0.0.1', port: 8180, rules: await rules('firestore.rules') },
    database: { host: '127.0.0.1', port: 9100, rules: await rules('database.rules.json') },
    storage: { host: '127.0.0.1', port: 9199, rules: await rules('storage.rules') } });
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    for (const uid of ['staff', 'admin', 'owner']) {
      await setDoc(doc(db, `accountLoginDevices/${uid}`), { validAfter: ENDED });
      await set(place(context.database(), `endedSessions/${uid}`), ENDED);
    }
    await setDoc(doc(db, `conversations/${PLAN}`), { type: 'SUPPORT', ownerUid: 'owner', staffUid: 'staff', adminUid: 'admin',
      supportOrigin: 'SUPPORT', supportTag: 'NEEDS_ADMIN', friendshipId: PLAN, participantIds: ['owner', 'staff', 'admin'],
      participantUsernames: { owner: ALIAS, staff: 'staff_name', admin: 'admin_name' }, lastMessage: '', lastMessageId: '', lastSenderUid: '' });
    await setDoc(doc(db, 'emergencyReports/sos'), { ownerUid: 'owner' });
    await setDoc(doc(db, 'emergencyResponses/sos'), { ownerUid: 'owner' });
    await setDoc(doc(db, 'files/plan-file'), { owner_id: 'owner', allowed_users: ['owner', 'staff'] });
    await set(place(context.database(), 'adminLiveLocations/owner'),
      { name: 'x', latitude: 1, longitude: 1, accuracy: 1, updatedAt: 1, active: true });
    await uploadBytes(file(context.storage(), 'users/owner/media/plan-file'), new Uint8Array([1]));
  });
});
after(async () => { await env?.cleanup(); });

const as = (uid, role, authTime) => env.authenticatedContext(uid, { role, auth_time: authTime,
  email: `${uid}_name@${role === 'USER' ? 'users' : role.toLowerCase()}.olive.invalid` });
const reads = (uid, role, time) => {
  const context = as(uid, role, time), db = context.firestore();
  return [
    () => getDoc(doc(db, `conversations/${PLAN}`)),
    () => getDocs(query(collection(db, 'conversations'), where('participantIds', 'array-contains', uid))),
    () => getDocs(collection(db, `conversations/${PLAN}/membershipEvents`)),
    ...(role === 'ADMIN' ? [() => getDoc(doc(db, 'emergencyReports/sos')), () => getDoc(doc(db, 'emergencyResponses/sos')),
      () => getDocs(collection(db, 'emergencyReports'))]
      : [() => getBytes(file(context.storage(), 'users/owner/media/plan-file'))]),
    () => get(place(context.database(), 'adminLiveLocations')),
  ];
};

test('staff and admins whose session ended can open nothing with the ID token they still have', async () => {
  for (const [uid, role] of [['staff', 'STAFF'], ['admin', 'ADMIN']]) {
    for (const read of reads(uid, role, ENDED - 1)) await assertFails(read());
    await assertFails(updateDoc(doc(as(uid, role, ENDED - 1).firestore(), `conversations/${PLAN}`),
      { lastMessage: 'x', updatedAt: serverTimestamp() }));
  }
});

test('staff and admins who signed in again, or never had a session ended, work as before', async () => {
  for (const [uid, role] of [['staff', 'STAFF'], ['admin', 'ADMIN']]) {
    for (const read of reads(uid, role, ENDED)) await assertSucceeds(read());
    await assertSucceeds(updateDoc(doc(as(uid, role, ENDED).firestore(), `conversations/${PLAN}`),
      { lastMessage: 'x', updatedAt: serverTimestamp() }));
  }
  await assertSucceeds(get(place(as('other', 'STAFF', 1).database(), 'adminLiveLocations')));
  await assertSucceeds(getDoc(doc(as('other', 'ADMIN', 1).firestore(), 'emergencyReports/sos')));
});

test('an ended session never closes an emergency or a ticket for the person who needs help', async () => {
  const db = as('owner', 'USER', ENDED - 1).firestore();
  await assertSucceeds(getDoc(doc(db, 'emergencyReports/sos')));
  await assertSucceeds(getDoc(doc(db, `conversations/${PLAN}`)));
});

test('clients cannot read or write the ended session marks', async () => {
  const db = as('staff', 'STAFF', ENDED).database();
  await assertFails(get(place(db, 'endedSessions/staff')));
  await assertFails(set(place(db, 'endedSessions/staff'), 0));
  for (const path of ['endedAccounts/staff', 'maintenance/ticketOwnerNames', 'organizationLoginAttempts/a']) {
    await assertFails(getDoc(doc(as('staff', 'STAFF', ENDED).firestore(), path)));
  }
});

test('a ticket owner signs with the number, an older app with the own username, and nobody with another name', async () => {
  const write = (uid, role, id, senderUsername) => setDoc(doc(as(uid, role, ENDED).firestore(), `conversations/${PLAN}/messages/${id}`),
    { senderUid: uid, senderUsername, ciphertext: 'x', deleted: false, sentAt: serverTimestamp(), clientSentAt: 1 });
  await assertSucceeds(write('owner', 'USER', 'm1', ALIAS));
  await assertSucceeds(write('owner', 'USER', 'm2', 'owner_name'));
  await assertFails(write('owner', 'USER', 'm3', 'somebody_else'));
  await assertFails(write('staff', 'STAFF', 'm4', ALIAS));
  await assertSucceeds(write('staff', 'STAFF', 'm5', 'staff_name'));
});
