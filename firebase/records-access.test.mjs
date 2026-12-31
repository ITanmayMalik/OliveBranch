// Emergency reports, notes and incidents: who can read or delete them, against the local emulator only.
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import {
  collection, deleteDoc, doc, getDoc, getDocs, query, serverTimestamp, setDoc, updateDoc, where,
} from 'firebase/firestore';
import { readFile } from 'node:fs/promises';
import { before, after, test } from 'node:test';

let env;

before(async () => {
  env = await initializeTestEnvironment({projectId: 'demo-olive-records',
    firestore: {host: '127.0.0.1', port: 8180, rules: await readFile(new URL('./firestore.rules', import.meta.url), 'utf8')}});
});

after(async () => { await env?.cleanup(); });

const as = (uid, claims) => env.authenticatedContext(uid, claims).firestore();
const anonymous = () => env.unauthenticatedContext().firestore();
const seed = rows => env.withSecurityRulesDisabled(async context => {
  for (const [path, value] of Object.entries(rows)) await setDoc(doc(context.firestore(), path), value);
});

test('emergency reports are read only by their owner and administrators', async () => {
  await seed({'emergencyReports/r1': {ownerUid: 'amy', status: 'ready', mediaId: 'm'},
    'emergencyReports/r2': {ownerUid: 'bea', status: 'ready', mediaId: ''}});
  const admin = as('boss', {role: 'ADMIN'});
  await assertSucceeds(getDoc(doc(as('amy'), 'emergencyReports/r1')));
  await assertSucceeds(getDoc(doc(admin, 'emergencyReports/r1')));
  for (const other of [as('bea'), as('staffer', {role: 'STAFF'}), as('pal', {role: 'SAFE_CONTACT'}), anonymous()]) {
    await assertFails(getDoc(doc(other, 'emergencyReports/r1')));
  }
  await assertSucceeds(getDocs(query(collection(as('amy'), 'emergencyReports'), where('ownerUid', '==', 'amy'))));
  await assertFails(getDocs(query(collection(as('amy'), 'emergencyReports'), where('ownerUid', '==', 'bea'))));
  await assertFails(getDocs(collection(as('amy'), 'emergencyReports')));
  await assertSucceeds(getDocs(collection(admin, 'emergencyReports')));
});

test('only administrators read who is answering an emergency, and no app can change it', async () => {
  await seed({'emergencyReports/r3': {ownerUid: 'amy'},
    'emergencyResponses/r3': {ownerUid: 'amy', open: true, assignedUid: 'boss', assignedName: 'Boss'},
    'emergencyResponses/r3/events/e1': {action: 'took', uid: 'boss'},
    'emergencyResponses/r3/deliveries/2': {delivered: ['boss/phone']}});
  const admin = as('boss', {role: 'ADMIN'});
  await assertSucceeds(getDoc(doc(admin, 'emergencyResponses/r3')));
  await assertSucceeds(getDocs(query(collection(admin, 'emergencyResponses'), where('open', '==', true))));
  await assertSucceeds(getDocs(collection(admin, 'emergencyResponses/r3/events')));
  // Above all the person who asked for help: their phone may be in somebody else's hands.
  for (const other of [as('amy', {role: 'USER'}), as('amy'), as('staffer', {role: 'STAFF'}), as('pal', {role: 'SAFE_CONTACT'}), anonymous()]) {
    await assertFails(getDoc(doc(other, 'emergencyResponses/r3')));
    await assertFails(getDocs(query(collection(other, 'emergencyResponses'), where('ownerUid', '==', 'amy'))));
    await assertFails(getDocs(collection(other, 'emergencyResponses/r3/events')));
  }
  for (const who of [as('amy'), admin, anonymous()]) {
    await assertFails(updateDoc(doc(who, 'emergencyResponses/r3'), {assignedUid: ''}));
    await assertFails(setDoc(doc(who, 'emergencyResponses/new'), {open: true}));
    await assertFails(deleteDoc(doc(who, 'emergencyResponses/r3')));
    await assertFails(setDoc(doc(who, 'emergencyResponses/r3/events/e2'), {action: 'took'}));
    await assertFails(getDoc(doc(who, 'emergencyResponses/r3/deliveries/2')));
  }
});

test('no app can create, change or delete an emergency report or its upload link', async () => {
  await seed({'emergencyReports/keep': {ownerUid: 'amy', status: 'ready'},
    'emergencyUploads/job': {ownerUid: 'amy', emergencyId: 'keep'}});
  for (const who of [as('amy'), as('boss', {role: 'ADMIN'}), anonymous()]) {
    await assertFails(deleteDoc(doc(who, 'emergencyReports/keep')));
    await assertFails(updateDoc(doc(who, 'emergencyReports/keep'), {resolvedAt: 1}));
    await assertFails(setDoc(doc(who, 'emergencyReports/forged'), {ownerUid: 'amy'}));
    await assertFails(getDoc(doc(who, 'emergencyUploads/job')));
    await assertFails(deleteDoc(doc(who, 'emergencyUploads/job')));
  }
});

test('an administrator opens only the media that a report actually names', async () => {
  const media = id => ({owner_id: 'amy', object_key: `users/amy/media/${id}`, encrypted_metadata: 'ciphertext',
    wrapped_keys: {amy: 'key'}, allowed_users: ['amy'], ciphertext_size: 10, ciphertext_sha256: 'a'.repeat(64),
    encryption_version: 1, created_at: serverTimestamp(), emergency_id: 'report'});
  await seed({'emergencyReports/report': {ownerUid: 'amy', mediaId: 'named'},
    'files/named': media('named'), 'files/other': media('other')});
  const admin = as('boss', {role: 'ADMIN'});
  await assertSucceeds(getDoc(doc(admin, 'files/named')));
  await assertFails(getDoc(doc(admin, 'files/other')));
  await assertFails(getDoc(doc(as('staffer', {role: 'STAFF'}), 'files/named')));
  await assertFails(deleteDoc(doc(admin, 'files/named')));
  await assertFails(deleteDoc(doc(as('amy'), 'files/named')));
});

const entry = (id, recipients = ['reader']) => {
  const users = ['author', ...recipients];
  return {id, ownerUid: 'author', ciphertext: 'encrypted', allowedUsers: users,
    wrappedKeys: Object.fromEntries(users.map(uid => [uid, `${uid}-key`])), createdAt: 1, updatedAt: 1};
};

test('only the author deletes a shared note or incident, and it then disappears for readers', async () => {
  await assertSucceeds(setDoc(doc(as('author'), 'privateEntries/note'), entry('note')));
  for (const other of [as('reader'), as('stranger'), as('boss', {role: 'ADMIN'}), anonymous()]) {
    await assertFails(deleteDoc(doc(other, 'privateEntries/note')));
  }
  await assertSucceeds(getDoc(doc(as('reader'), 'privateEntries/note')));
  await assertSucceeds(deleteDoc(doc(as('author'), 'privateEntries/note')));
  await assertFails(getDoc(doc(as('reader'), 'privateEntries/note')));
});

test('shared entries are listed only for the caller and never opened by role alone', async () => {
  await seed({'privateEntries/listed': entry('listed', ['lister']), 'privateEntries/unshared': entry('unshared', [])});
  const mine = uid => query(collection(as(uid), 'privateEntries'), where('allowedUsers', 'array-contains', uid));
  await assertSucceeds(getDocs(mine('lister')));
  await assertFails(getDocs(query(collection(as('stranger'), 'privateEntries'), where('allowedUsers', 'array-contains', 'lister'))));
  await assertFails(getDocs(collection(as('lister'), 'privateEntries')));
  for (const other of [as('lister'), as('boss', {role: 'ADMIN'}), as('staffer', {role: 'STAFF'}), anonymous()]) {
    await assertFails(getDoc(doc(other, 'privateEntries/unshared')));
  }
});

test('a reader cannot take over an entry or shut out anyone else', async () => {
  await seed({'privateEntries/guard': entry('guard', ['reader', 'second'])});
  const target = doc(as('reader'), 'privateEntries/guard');
  const only = users => ({allowedUsers: users,
    wrappedKeys: Object.fromEntries(users.map(uid => [uid, `${uid}-key`]))});
  await assertFails(updateDoc(target, {ownerUid: 'reader'}));
  await assertFails(updateDoc(target, only(['author', 'reader'])));
  await assertFails(updateDoc(target, only(['reader', 'second'])));
  await assertFails(updateDoc(target, {createdAt: 2}));
  await assertFails(updateDoc(doc(as('stranger'), 'privateEntries/guard'), only(['author', 'reader', 'second', 'stranger'])));
});

test('only the plan owner reads who opened the plan, and nobody can change that log', async () => {
  const entry = {byUid: 'staffer', byName: 'staffer', byRole: 'STAFF', action: 'READ', sections: ['primary_travel'], reason: ''};
  await seed({
    'safetyPlans/amy': {ownerUid: 'amy', staffUid: 'staffer', adminUid: 'boss', consultationRequested: true, safeContactUids: ['pal'], fields: {}},
    'safetyPlans/amy/accessLog/one': {...entry, at: new Date()},
    'safetyPlans/amy/emergencyReads/boss': {reason: 'A typed reason', startedAt: 1, expiresAt: 2},
  });
  const amy = as('amy', {role: 'USER'});
  await assertSucceeds(getDoc(doc(amy, 'safetyPlans/amy/accessLog/one')));
  await assertSucceeds(getDocs(collection(amy, 'safetyPlans/amy/accessLog')));
  const others = [as('staffer', {role: 'STAFF'}), as('boss', {role: 'ADMIN'}), as('pal', {role: 'SAFE_CONTACT'}),
    as('bea', {role: 'USER'}), anonymous()];
  for (const other of others) {
    await assertFails(getDoc(doc(other, 'safetyPlans/amy/accessLog/one')));
    await assertFails(getDocs(collection(other, 'safetyPlans/amy/accessLog')));
  }
  for (const who of [amy, ...others]) {
    await assertFails(setDoc(doc(who, 'safetyPlans/amy/accessLog/forged'), entry));
    await assertFails(updateDoc(doc(who, 'safetyPlans/amy/accessLog/one'), {byName: 'someone else'}));
    await assertFails(deleteDoc(doc(who, 'safetyPlans/amy/accessLog/one')));
    await assertFails(getDoc(doc(who, 'safetyPlans/amy/emergencyReads/boss')));
    await assertFails(setDoc(doc(who, 'safetyPlans/amy/emergencyReads/boss'), {expiresAt: 9e15}));
  }
});
