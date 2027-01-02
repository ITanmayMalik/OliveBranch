import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';

import {
  doc, setDoc, getDoc, collection, getDocs, query, where,
  serverTimestamp, writeBatch, updateDoc, deleteDoc, deleteField, onSnapshot
} from 'firebase/firestore';
import { ref, set, get, remove, update, serverTimestamp as databaseTime } from 'firebase/database';

import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

import { before, after, test } from 'node:test';



let env;

const profile = { username:'alice_user', fullName:'Test Person', affectedNames:'', dob:'2000-01-01', language:'English', situation:'', region:'', triggerHash:'', contacts:[] };

before(async () => {

  env = await initializeTestEnvironment({ projectId:'demo-olive-rules',
    firestore:{host:'127.0.0.1',port:8180,rules:await readFile(new URL('./firestore.rules', import.meta.url),'utf8')},
    database:{host:'127.0.0.1',port:9100,rules:await readFile(new URL('./database.rules.json', import.meta.url),'utf8')} });

});

after(async () => { await env?.cleanup(); });

test('VoIP call records and push-token registrations are server-only', async () => {
  const alice = env.authenticatedContext('alice-uid').database();
  await env.withSecurityRulesDisabled(async context => {
    const admin = context.database();
    await set(ref(admin, 'calls/call-1'), { callerId: 'alice-uid' });
    await set(ref(admin, 'users/alice-uid/fcmTokens/phone'), 'fcm-token');
  });
  await assertFails(get(ref(alice, 'calls/call-1')));
  await assertFails(set(ref(alice, 'calls/call-2'), { callerId: 'alice-uid' }));
  await assertFails(get(ref(alice, 'users/alice-uid/fcmTokens/phone')));
  await assertFails(set(ref(alice, 'users/alice-uid/fcmTokens/phone'), 'forged-token'));
});

test('sync invalidation markers are owner-readable and server-write-only', async () => {
  const alice = env.authenticatedContext('sync-alice').firestore();
  const bob = env.authenticatedContext('sync-bob').firestore();
  const anonymous = env.unauthenticatedContext().firestore();
  const marker = {
    ownerUid:'sync-alice', allowedUsers:['sync-alice'], revision:5, urgentRevision:2,
    safetyRevision:1, mediaRevision:2, conversationRevision:3, accountRevision:4,
    updatedAt:serverTimestamp(),
  };
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(),'syncInvalidations/sync-alice'),marker);
  });

  await assertSucceeds(getDoc(doc(alice,'syncInvalidations/sync-alice')));
  await assertFails(getDoc(doc(bob,'syncInvalidations/sync-alice')));
  await assertFails(getDoc(doc(anonymous,'syncInvalidations/sync-alice')));
  await assertFails(getDocs(collection(alice,'syncInvalidations')));
  await assertFails(setDoc(doc(alice,'syncInvalidations/sync-alice'),marker));
  await assertFails(updateDoc(doc(alice,'syncInvalidations/sync-alice'),{revision:6}));
  await assertFails(deleteDoc(doc(alice,'syncInvalidations/sync-alice')));
});

test('a new account can reconcile before a marker or safety plan exists', async () => {
  const uid = 'sync-bootstrap-user';
  const owner = env.authenticatedContext(uid, {role:'USER'}).firestore();
  const other = env.authenticatedContext('sync-bootstrap-other', {role:'USER'}).firestore();
  for (const path of ['syncInvalidations', 'safetyPlans']) {
    const empty = await assertSucceeds(getDoc(doc(owner, path, uid)));
    if (empty.exists()) throw new Error('Bootstrap fixture unexpectedly exists');
    await assertFails(getDoc(doc(other, path, uid)));
  }
});

test('an open sync marker listener receives a later server write', {timeout: 15000}, async (t) => {
  const uid = 'sync-listener-user';
  const client = env.authenticatedContext(uid).firestore();
  await new Promise((resolve, reject) => {
    let published = false;
    const stop = onSnapshot(doc(client, 'syncInvalidations', uid), snapshot => {
      if (snapshot.metadata.fromCache) return;
      if (snapshot.get('revision') === 1) {
        resolve();
      } else if (!published) {
        published = true;
        env.withSecurityRulesDisabled(context => setDoc(doc(context.firestore(), 'syncInvalidations', uid), {
          ownerUid: uid, allowedUsers: [uid], revision: 1, urgentRevision: 0, safetyRevision: 1,
          mediaRevision: 0, conversationRevision: 0, accountRevision: 0, updatedAt: serverTimestamp(),
        })).catch(reject);
      }
    }, reject);
    t.after(stop);
  });
});

test('malformed server sync markers are unreadable even by their path owner', async () => {
  const alice = env.authenticatedContext('sync-shape-alice').firestore();
  const base = {
    ownerUid:'sync-shape-alice', allowedUsers:['sync-shape-alice'], revision:1, urgentRevision:1,
    safetyRevision:1, mediaRevision:1, conversationRevision:1, accountRevision:1,
    updatedAt:serverTimestamp(),
  };
  const malformed = {
    extra:{...base, unexpected:'schema pollution'},
    wrongOwner:{...base, ownerUid:'sync-other'},
    mixedReaders:{...base, allowedUsers:['sync-shape-alice','sync-other']},
    missingRevision:{ownerUid:base.ownerUid, allowedUsers:base.allowedUsers, urgentRevision:1,
      safetyRevision:1, mediaRevision:1, conversationRevision:1, accountRevision:1,
      updatedAt:serverTimestamp()},
    missingUrgentRevision:{ownerUid:base.ownerUid, allowedUsers:base.allowedUsers, revision:1,
      safetyRevision:1, mediaRevision:1, conversationRevision:1, accountRevision:1,
      updatedAt:serverTimestamp()},
    negativeUrgentRevision:{...base, urgentRevision:-1},
    wrongUrgentRevisionType:{...base, urgentRevision:'1'},
    fractionalUrgentRevision:{...base, urgentRevision:1.5},
    negative:{...base, safetyRevision:-1},
    wrongType:{...base, mediaRevision:'1'},
    fractional:{...base, conversationRevision:1.5},
    domainAheadOfGlobal:{...base, revision:1, accountRevision:2},
    urgentAheadOfGlobal:{...base, revision:1, urgentRevision:2},
    wrongTimestamp:{...base, updatedAt:Date.now()},
  };
  await env.withSecurityRulesDisabled(async context => {
    for (const [id, value] of Object.entries(malformed)) {
      await setDoc(doc(context.firestore(),`syncInvalidations/${id}`),value);
    }
  });

  // Seed malformed rows at the authenticated owner's path one at a time to prove the schema gate,
  // not only the path ownership check, denies every invalid shape.
  for (const value of Object.values(malformed)) {
    await env.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(),'syncInvalidations/sync-shape-alice'),value);
    });
    await assertFails(getDoc(doc(alice,'syncInvalidations/sync-shape-alice')));
  }
});

test('account sync revisions are owner-only, exact, and monotonic', async () => {
  const alice = env.authenticatedContext('account-sync-alice').firestore();
  const bob = env.authenticatedContext('account-sync-bob').firestore();
  const newAccount = env.authenticatedContext('account-sync-new').firestore();
  const anonymous = env.unauthenticatedContext().firestore();
  const target = doc(alice,'accountSync/account-sync-alice');

  await assertSucceeds(setDoc(target,{revision:1,updatedAt:serverTimestamp()}));
  await assertSucceeds(getDoc(target));
  await assertFails(getDoc(doc(bob,'accountSync/account-sync-alice')));
  await assertFails(getDoc(doc(anonymous,'accountSync/account-sync-alice')));
  await assertFails(getDocs(collection(alice,'accountSync')));
  await assertSucceeds(setDoc(target,{revision:2,updatedAt:serverTimestamp()}));
  await assertFails(setDoc(target,{revision:1,updatedAt:serverTimestamp()}));
  await assertFails(setDoc(target,{revision:4,updatedAt:serverTimestamp()}));
  await assertFails(setDoc(target,{revision:'3',updatedAt:serverTimestamp()}));
  await assertFails(setDoc(target,{revision:3,updatedAt:serverTimestamp(),extra:true}));
  await assertFails(setDoc(doc(newAccount,'accountSync/account-sync-new'),{revision:2,updatedAt:serverTimestamp()}));
  await assertFails(setDoc(doc(bob,'accountSync/account-sync-alice'),{revision:3,updatedAt:serverTimestamp()}));
  await assertFails(deleteDoc(target));
});

test('account keysets are owner-only immutable ciphertext envelopes', async () => {
  const uid = 'keyset-alice';
  const alice = env.authenticatedContext(uid).firestore();
  const bob = env.authenticatedContext('keyset-bob').firestore();
  const anonymous = env.unauthenticatedContext().firestore();
  const target = doc(alice, 'accountKeysets', uid);
  await assertSucceeds(getDoc(target));
  await assertFails(getDoc(doc(bob, 'accountKeysets', uid)));
  await assertFails(getDoc(doc(anonymous, 'accountKeysets', uid)));
  const envelope = {
    version: 1,
    accountId: uid,
    keyId: '123e4567-e89b-12d3-a456-426614174000',
    epoch: 1,
    algorithm: 'RSA-OAEP-256',
    publicKey: 'A'.repeat(400),
    iv: 'A'.repeat(16),
    ciphertext: 'A'.repeat(2000),
    updatedAt: serverTimestamp(),
  };

  await assertSucceeds(setDoc(target, envelope));
  await assertSucceeds(getDoc(target));
  await assertSucceeds(setDoc(target, {...envelope, updatedAt: serverTimestamp()}));
  await assertFails(setDoc(target, {...envelope, ciphertext: 'B'.repeat(2000), updatedAt: serverTimestamp()}));
  await assertFails(getDoc(doc(bob, 'accountKeysets', uid)));
  await assertFails(getDoc(doc(anonymous, 'accountKeysets', uid)));
  await assertFails(getDocs(collection(alice, 'accountKeysets')));

  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'accountKeysets', uid), {
      ...envelope,
      updatedAt: Date.now(),
    });
  });
  await assertFails(getDoc(target));

  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'accountKeysets', uid), {
      ...envelope,
      passwordRecovery: {
        version: 1,
        accountId: uid,
        opaqueRecordId: 'rec_1234567890123456',
        algorithm: 'OPAQUE-3DH-HKDF-SHA256-AES-256-GCM',
        salt: `${'A'.repeat(43)}=`,
        iv: 'A'.repeat(16),
        ciphertext: 'A'.repeat(64),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      },
      updatedAt: serverTimestamp(),
    });
  });
  await assertSucceeds(getDoc(target));
  await assertSucceeds(setDoc(target, { ...envelope, updatedAt: serverTimestamp() }, { merge: true }));
  await assertFails(setDoc(target, { ...envelope, updatedAt: serverTimestamp() }));

  await env.withSecurityRulesDisabled(async context => {
    await updateDoc(doc(context.firestore(), 'accountKeysets', uid), {
      'passwordRecovery.salt': 'invalid',
    });
  });
  await assertFails(getDoc(target));

  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'accountKeysets', uid), {
      ...envelope,
      version: 2,
      updatedAt: serverTimestamp(),
    });
  });
  await assertFails(getDoc(target));
});

test('account key directory exposes exact public wrapping keys without enumeration', async () => {
  const uid = 'key-directory-alice';
  const alice = env.authenticatedContext(uid).firestore();
  const bob = env.authenticatedContext('key-directory-bob').firestore();
  const anonymous = env.unauthenticatedContext().firestore();
  const target = doc(alice, 'accountKeyDirectories', uid);
  const keysetTarget = doc(alice, 'accountKeysets', uid);
  const directory = {
    ownerUid: uid,
    keyId: '123e4567-e89b-12d3-a456-426614174000',
    epoch: 1,
    algorithm: 'RSA-OAEP-256',
    publicKey: 'A'.repeat(400),
    updatedAt: serverTimestamp(),
  };
  const envelope = {
    version: 1, accountId: uid, keyId: directory.keyId, epoch: directory.epoch,
    algorithm: directory.algorithm, publicKey: directory.publicKey,
    iv: 'A'.repeat(16), ciphertext: 'A'.repeat(2000), updatedAt: serverTimestamp(),
  };

  const publish = writeBatch(alice);
  publish.set(keysetTarget, envelope);
  publish.set(target, directory);
  await assertSucceeds(publish.commit());
  await assertSucceeds(getDoc(target));
  await assertSucceeds(getDoc(doc(bob, 'accountKeyDirectories', uid)));
  await assertFails(getDoc(doc(anonymous, 'accountKeyDirectories', uid)));
  await assertFails(getDocs(collection(alice, 'accountKeyDirectories')));
  await assertFails(setDoc(doc(bob, 'accountKeyDirectories', uid), directory));
  await assertFails(setDoc(target, {...directory, ownerUid: 'key-directory-bob'}));
  await assertFails(setDoc(target, {...directory, algorithm: 'RSA-OAEP'}));
  await assertSucceeds(setDoc(target, {...directory, updatedAt: serverTimestamp()}));
  await assertFails(setDoc(target, {...directory, epoch: 2, updatedAt: serverTimestamp()}));
  await assertFails(setDoc(target, {...directory, publicKey: 'B'.repeat(400), updatedAt: serverTimestamp()}));
  await assertFails(deleteDoc(target));
});

test('passkey recovery factors are callable-service-only', async () => {
  const uid = 'passkey-alice';
  const alice = env.authenticatedContext(uid).firestore();
  const bob = env.authenticatedContext('passkey-bob').firestore();
  const credentialPath = `accountRecoveryPasskeys/${uid}/credentials/credential_abcdefghijklmnop`;
  const challengePath = `accountRecoveryPasskeys/${uid}/challenges/challenge_abcdefghijklmnop`;
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), credentialPath), {ownerUid: uid, ciphertext: 'opaque'});
    await setDoc(doc(context.firestore(), challengePath), {ownerUid: uid, challenge: 'server-only'});
  });

  for (const client of [alice, bob, env.unauthenticatedContext().firestore()]) {
    await assertFails(getDoc(doc(client, credentialPath)));
    await assertFails(getDoc(doc(client, challengePath)));
    await assertFails(setDoc(doc(client, credentialPath), {ownerUid: uid, ciphertext: 'forged'}));
  }
});

test('opaque recovery throttling state is callable-service-only', async () => {
  const uid = 'opaque-throttle-alice';
  const alice = env.authenticatedContext(uid).firestore();
  const bob = env.authenticatedContext('opaque-throttle-bob').firestore();
  const throttlePath = `accountRecoveryOpaqueThrottle/${uid}`;
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), throttlePath), {failedAttempts: 5, lockedUntil: Date.now() + 60000});
  });

  for (const client of [alice, bob, env.unauthenticatedContext().firestore()]) {
    await assertFails(getDoc(doc(client, throttlePath)));
    await assertFails(getDocs(collection(client, 'accountRecoveryOpaqueThrottle')));
    await assertFails(setDoc(doc(client, throttlePath), {failedAttempts: 0, lockedUntil: 0}));
    await assertFails(updateDoc(doc(client, throttlePath), {failedAttempts: 0}));
    await assertFails(deleteDoc(doc(client, throttlePath)));
  }
});

test('safety plan reads require valid path identity and bounded access fields', async () => {
  const ownerUid='rules-plan-owner';
  const owner=env.authenticatedContext(ownerUid,{role:'USER'}).firestore();
  const contact=env.authenticatedContext('rules-plan-contact',{role:'SAFE_CONTACT'}).firestore();
  const staff=env.authenticatedContext('rules-plan-staff',{role:'STAFF'}).firestore();
  const admin=env.authenticatedContext('rules-plan-admin',{role:'ADMIN'}).firestore();
  const stranger=env.authenticatedContext('rules-plan-stranger',{role:'SAFE_CONTACT'}).firestore();
  const valid={ownerUid,ownerName:'Owner',staffUid:'rules-plan-staff',staffName:'Staff',
    adminUid:'rules-plan-admin',adminName:'',consultationRequested:true,safeContactUids:['rules-plan-contact'],
    safeContactNames:{'rules-plan-contact':'Contact'},supportSafeContactUid:'',fields:{},updatedAt:1};
  await env.withSecurityRulesDisabled(async context => {
    const firestore=context.firestore();
    await setDoc(doc(firestore,`safetyPlans/${ownerUid}`),valid);
    await setDoc(doc(firestore,'safetyPlans/path-mismatch'),{...valid,ownerUid:'another-owner'});
    await setDoc(doc(firestore,'safetyPlans/bad-contact-type'),{...valid,ownerUid:'bad-contact-type',safeContactUids:[7]});
    await setDoc(doc(firestore,'safetyPlans/too-many-contacts'),{...valid,ownerUid:'too-many-contacts',
      safeContactUids:Array.from({length:11},(_,index)=>`contact-${index}`)});
  });

  await assertSucceeds(getDoc(doc(owner,`safetyPlans/${ownerUid}`)));
  await assertSucceeds(getDoc(doc(contact,`safetyPlans/${ownerUid}`)));
  // Staff and administrators must use the callable that records each opening, even when the plan is assigned to them.
  await assertFails(getDoc(doc(staff,`safetyPlans/${ownerUid}`)));
  await assertFails(getDoc(doc(admin,`safetyPlans/${ownerUid}`)));
  await assertFails(getDoc(doc(stranger,`safetyPlans/${ownerUid}`)));
  await assertFails(getDoc(doc(owner,'safetyPlans/path-mismatch')));
  for (const id of ['bad-contact-type','too-many-contacts']) {
    await assertFails(getDoc(doc(env.authenticatedContext(id,{role:'USER'}).firestore(),`safetyPlans/${id}`)));
  }
});



test('owner can create/read a profile; another user and anonymous visitors cannot', async () => {

  const alice=env.authenticatedContext('alice-uid',{email:'alice_user@users.olive.invalid'}).firestore();

  const bob=env.authenticatedContext('bob-uid',{email:'bob@users.olive.invalid'}).firestore();

  await assertSucceeds(setDoc(doc(alice,'users/alice-uid'),profile));

  await assertSucceeds(getDoc(doc(alice,'users/alice-uid')));

  await assertFails(getDoc(doc(bob,'users/alice-uid')));

  await assertFails(setDoc(doc(bob,'users/alice-uid'),profile));

  await assertFails(getDoc(doc(env.unauthenticatedContext().firestore(),'users/alice-uid')));

  await assertFails(getDocs(collection(alice,'users')));

});

test('credentials and malformed contact data cannot be stored in profiles', async () => {

  const alice=env.authenticatedContext('alice-uid',{email:'alice_user@users.olive.invalid'}).firestore();

  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,password:'forbidden'}));

  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,username:'someone_else'}));

  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend'}]}));

  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:Array(26).fill({id:'c',name:'Friend',details:'test'})}));

  await assertSucceeds(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'friend@example.invalid'}]}));
  await assertSucceeds(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'friend@example.invalid',safeToStay:true}]}));
  await assertSucceeds(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'friend@example.invalid',linkedUid:'friend-uid'}]}));
  await assertSucceeds(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'Call after work',relationship:'Sibling'}]}));
  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'Call after work',relationship:5}]}));
  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'Call after work',relationship:'x'.repeat(121)}]}));
  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'friend@example.invalid',linkedUid:5}]}));
  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'friend@example.invalid',linkedUid:'x'.repeat(129)}]}));
  await assertFails(setDoc(doc(alice,'users/alice-uid'),{...profile,contacts:[{id:'c1',name:'Friend',details:'friend@example.invalid',safeToStay:'yes'}]}));

});


test('required profile fields and address whitelist are enforced', async () => {
  const owner=env.authenticatedContext('profile-test',{email:'alice_user@users.olive.invalid'}).firestore();
  const target=doc(owner,'users/profile-test');
  await assertFails(setDoc(target,{...profile,fullName:''}));
  await assertFails(setDoc(target,{...profile,dob:''}));
  const address={line1:'123 Test Street',line2:'',city:'Edmonton',province:'Alberta',postalCode:'T5J 0N3',country:'Canada'};
  await assertSucceeds(setDoc(target,{...profile,address}));
  const triggerVerifier = `600000:${"A".repeat(22)}==:${"A".repeat(43)}=`;
  // The secret word stays on the phone, so no form of its check value is accepted for any role.
  for (const triggerHash of [triggerVerifier,'a'.repeat(64),'word',null]) {
    await assertFails(setDoc(target,{...profile,address,triggerHash}));
    await assertFails(setDoc(target,{...profile,role:'SAFE_CONTACT',triggerHash}));
  }
  await assertFails(setDoc(target,{...profile,address:{...address,cardNumber:'4242424242424242'}}));
  await assertFails(setDoc(target,{...profile,cardNumber:'4242424242424242'}));
  await assertSucceeds(setDoc(target,{...profile,role:'SAFE_CONTACT',triggerHash:''}));
  await assertFails(setDoc(target,{...profile,role:'OWNER'}));
});

test('new usernames enforce bounds while existing usernames remain usable', async () => {
  const owner=env.authenticatedContext('legacy',{email:'old@users.olive.invalid'}).firestore();
  const ref=doc(owner,'users/legacy');
  await assertFails(setDoc(ref,{...profile,username:'old'}));
  await env.withSecurityRulesDisabled(async context => {await setDoc(doc(context.firestore(),'users/legacy'),{...profile,username:'old'});});
  await assertSucceeds(setDoc(ref,{...profile,username:'old',situation:'Updated'}));
});

test('file metadata is owned, shareable for reads, and cannot be reshaped', async () => {
  const alice=env.authenticatedContext('file-alice').firestore();
  const bob=env.authenticatedContext('file-bob').firestore();
  const charlie=env.authenticatedContext('file-charlie').firestore();
  const target=doc(alice,'files/file-metadata-1');
  const metadata={owner_id:'file-alice',storage_path:'users/file-alice/media/file-metadata-1',
    file_name:'Evidence file',file_type:'image/jpeg',allowed_users:['file-alice','file-bob'],
    created_at:serverTimestamp()};
  // New readable file records are refused, even from their owner. Older ones keep working.
  await assertFails(setDoc(target,metadata));
  await env.withSecurityRulesDisabled(async context=>{
    await setDoc(doc(context.firestore(),'files/file-metadata-1'),metadata);
  });
  await assertSucceeds(getDoc(doc(bob,'files/file-metadata-1')));
  await assertFails(getDoc(doc(charlie,'files/file-metadata-1')));
  await assertFails(setDoc(doc(bob,'files/file-2'),{...metadata,storage_path:'users/file-alice/media/file-2'}));
  await assertFails(setDoc(doc(alice,'files/wrong-path'),metadata));
  await assertFails(updateDoc(doc(bob,'files/file-metadata-1'),{allowed_users:['file-alice','file-bob','file-charlie']}));
  await assertFails(updateDoc(target,{unexpected:'not allowed'}));
  await assertFails(updateDoc(target,{ocr_text:'Recognized document text',ocr_confidence:0.82,ocr_successful:true}));
  await assertFails(updateDoc(target,{ocr_confidence:1.2}));
  await assertFails(updateDoc(target,{ocr_text:'x'.repeat(50001)}));
  await assertFails(setDoc(doc(alice,'files/file-metadata-plaintext-ocr'),{...metadata,
    storage_path:'users/file-alice/media/file-metadata-plaintext-ocr',
    ocr_text:'Server-readable OCR must never be accepted',ocr_confidence:0.82,ocr_successful:true}));
  await assertFails(setDoc(doc(alice,'files/client-injected-encrypted-metadata'),{
    owner_id:'file-alice',object_key:'users/file-alice/media/client-injected-encrypted-metadata',
    encrypted_metadata:'untrusted-client-ciphertext',wrapped_keys:{'file-alice':'wrapped-key'},
    allowed_users:['file-alice'],ciphertext_size:1024,ciphertext_sha256:'a'.repeat(64),
    encryption_version:1,created_at:serverTimestamp()}));
  await assertFails(setDoc(doc(alice,'files/file-metadata-2'),{...metadata,
    storage_path:'users/file-alice/media/file-metadata-2',ocr_text:'Incomplete OCR metadata'}));
  await assertSucceeds(updateDoc(target,{allowed_users:['file-alice','file-charlie']}));
  await assertSucceeds(getDoc(doc(charlie,'files/file-metadata-1')));
  await assertFails(deleteDoc(doc(bob,'files/file-metadata-1')));
  await assertSucceeds(deleteDoc(target));
});

test('authorized users can query encrypted media without exposing other file records', async () => {
  const alice=env.authenticatedContext('media-alice').firestore();
  const bob=env.authenticatedContext('media-bob').firestore();
  const charlie=env.authenticatedContext('media-charlie').firestore();
  const anonymous=env.unauthenticatedContext().firestore();
  const mediaId='encrypted-media-1';
  const encrypted={owner_id:'media-alice',object_key:`users/media-alice/media/${mediaId}`,
    encrypted_metadata:'encrypted-display-metadata',wrapped_keys:{'media-alice':'wrapped-owner-key','media-bob':'wrapped-recipient-key'},
    account_wrapped_keys:{'media-alice':{wrappedKey:'opaque-owner'},'media-bob':{wrappedKey:'opaque-recipient'}},
    allowed_users:['media-alice','media-bob'],ciphertext_size:4096,
    ciphertext_sha256:'a'.repeat(64),encryption_version:1,account_recovery_ready:true,created_at:serverTimestamp()};

  // Cloud Functions writes encrypted records with the Admin SDK, which bypasses client rules.
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(),`files/${mediaId}`),encrypted);
    await setDoc(doc(context.firestore(),'files/malformed-encrypted-media'),{
      ...encrypted,object_key:'users/media-alice/media/malformed-encrypted-media',unexpected:'forbidden'});
    await setDoc(doc(context.firestore(),'files/partial-account-wrappers'),{
      ...encrypted,object_key:'users/media-alice/media/partial-account-wrappers',
      account_wrapped_keys:{'media-alice':{wrappedKey:'opaque-owner'}},
    });
    await setDoc(doc(context.firestore(),'files/unauthorized-account-wrapper'),{
      ...encrypted,object_key:'users/media-alice/media/unauthorized-account-wrapper',
      account_wrapped_keys:{...encrypted.account_wrapped_keys,'media-charlie':{wrappedKey:'opaque-outsider'}},
    });
  });

  const visibleToAlice=query(collection(alice,'files'),where('allowed_users','array-contains','media-alice'));
  const visibleToBob=query(collection(bob,'files'),where('allowed_users','array-contains','media-bob'));
  await assertSucceeds(getDocs(visibleToAlice));
  await assertSucceeds(getDocs(visibleToBob));
  // A caller cannot satisfy the rule by querying another user's membership value.
  await assertFails(getDocs(query(collection(charlie,'files'),where('allowed_users','array-contains','media-alice'))));
  await assertFails(getDocs(collection(alice,'files')));
  await assertFails(getDocs(query(collection(anonymous,'files'),where('allowed_users','array-contains','media-alice'))));
  // Direct reads retain full schema validation even for a UID present in allowed_users.
  await assertSucceeds(getDoc(doc(alice,`files/${mediaId}`)));
  await assertSucceeds(getDoc(doc(bob,`files/${mediaId}`)));
  await assertFails(getDoc(doc(charlie,`files/${mediaId}`)));
  await assertFails(getDoc(doc(alice,'files/malformed-encrypted-media')));
  await assertSucceeds(getDoc(doc(bob,'files/partial-account-wrappers')));
  await assertFails(getDoc(doc(alice,'files/unauthorized-account-wrapper')));
});

test('users and safe contacts get encrypted private DMs and only the sender can unsend', async () => {
  const alice=env.authenticatedContext('social-a',{email:'social_alice@users.olive.invalid'}).firestore();
  const bob=env.authenticatedContext('social-b',{email:'social_bob@safe.olive.invalid'}).firestore();
  const charlie=env.authenticatedContext('social-c',{email:'social_charlie@users.olive.invalid'}).firestore();
  await assertSucceeds(setDoc(doc(alice,'messageDirectory/social_alice'),{uid:'social-a',username:'social_alice',publicKey:'alice-key',updatedAt:serverTimestamp()}));
  await assertSucceeds(setDoc(doc(bob,'messageDirectory/social_bob'),{uid:'social-b',username:'social_bob',publicKey:'bob-key',updatedAt:serverTimestamp()}));
  await assertSucceeds(setDoc(doc(charlie,'messageDirectory/social_charlie'),{uid:'social-c',username:'social_charlie',publicKey:'charlie-key',updatedAt:serverTimestamp()}));
  const duplicateAlice=env.authenticatedContext('social-duplicate',{email:'social_alice@safe.olive.invalid'}).firestore();
  await assertFails(setDoc(doc(duplicateAlice,'messageDirectory/social_alice'),
    {uid:'social-duplicate',username:'social_alice',publicKey:'duplicate-key',updatedAt:serverTimestamp()}));

  const safeRequest = doc(bob, 'friendRequests/social-b--social-c');
  await assertFails(setDoc(safeRequest, {
    senderUid: 'social-b', senderUsername: 'social_bob',
    recipientUid: 'social-c', recipientUsername: 'social_charlie',
    friendshipId: 'social-b--social-c', createdAt: serverTimestamp(),
  }));
  // Existing requests remain actionable after username discovery is retired.
  await env.withSecurityRulesDisabled(async context => setDoc(doc(context.firestore(), 'friendRequests/social-b--social-c'), {
    senderUid: 'social-b', senderUsername: 'social_bob', recipientUid: 'social-c', recipientUsername: 'social_charlie',
    friendshipId: 'social-b--social-c', createdAt: serverTimestamp(),
  }));
  const received = await getDocs(query(collection(charlie, 'friendRequests'),
    where('recipientUid', '==', 'social-c')));
  assert.deepEqual(received.docs.map(row => row.id), ['social-b--social-c']);
  const unrelated = await getDocs(query(collection(alice, 'friendRequests'),
    where('recipientUid', '==', 'social-a')));
  assert.equal(unrelated.size, 0);
  await assertFails(deleteDoc(doc(alice, 'friendRequests/social-b--social-c')));
  await assertSucceeds(deleteDoc(doc(charlie, 'friendRequests/social-b--social-c')));

  await assertFails(getDoc(doc(alice,'messageDirectory/social_bob')));
  await assertFails(getDocs(query(collection(alice,'messageDirectory'),where('username','>=','social_b'))));
  const aliceDevice={uid:'social-a',deviceId:'alice-web-device-1',publicKey:'alice-web-key',
    platform:'WEB',mgf1Digest:'SHA-256',updatedAt:serverTimestamp()};
  await assertSucceeds(setDoc(doc(alice,'messageDirectory/social_alice/devices/alice-web-device-1'),aliceDevice));
  await assertFails(getDoc(doc(bob,'messageDirectory/social_alice/devices/alice-web-device-1')));
  await assertFails(setDoc(doc(bob,'messageDirectory/social_alice/devices/stolen-web-device'),
    {...aliceDevice,deviceId:'stolen-web-device'}));
  const requestId='social-a--social-b';
  const friendshipId='social-a--social-b';
  const request={senderUid:'social-a',senderUsername:'social_alice',recipientUid:'social-b',
    recipientUsername:'social_bob',friendshipId,createdAt:serverTimestamp()};
  await assertFails(setDoc(doc(alice,'friendRequests/'+requestId),request));
  await env.withSecurityRulesDisabled(async context => setDoc(doc(context.firestore(),'friendRequests/'+requestId),request));
  await assertSucceeds(getDocs(query(collection(bob,'friendRequests'),where('recipientUid','==','social-b'))));
  await assertSucceeds(getDocs(query(collection(alice,'friendRequests'),where('senderUid','==','social-a'))));
  await assertFails(deleteDoc(doc(charlie,'friendRequests/'+requestId)));
  await assertSucceeds(deleteDoc(doc(alice,'friendRequests/'+requestId)));
  await env.withSecurityRulesDisabled(async context => setDoc(doc(context.firestore(),'friendRequests/'+requestId),request));
  await assertFails(setDoc(doc(alice,'friendRequests/'+requestId),request));

  await assertFails(setDoc(doc(alice,'friendRequests/social-a--social-a'),{...request,recipientUid:'social-a',
    recipientUsername:'social_alice',friendshipId:'social-a--social-a'}));
  await assertFails(setDoc(doc(bob,'friendRequests/social-b--social-a'),{senderUid:'social-b',
    senderUsername:'social_bob',recipientUid:'social-a',recipientUsername:'social_alice',
    friendshipId,createdAt:serverTimestamp()}));
  await assertFails(setDoc(doc(charlie,'friendships/'+friendshipId),{participantIds:['social-a','social-b'],
    participantUsernames:{'social-a':'social_alice','social-b':'social_bob'},
    acceptedRequestId:requestId,createdAt:serverTimestamp()}));

  const friendship={participantIds:['social-a','social-b'],
    participantUsernames:{'social-a':'social_alice','social-b':'social_bob'},
    acceptedRequestId:requestId,createdAt:serverTimestamp()};
  const aliceFriend={friendshipId,friendUid:'social-b',friendUsername:'social_bob',createdAt:serverTimestamp()};
  const bobFriend={friendshipId,friendUid:'social-a',friendUsername:'social_alice',createdAt:serverTimestamp()};
  const conversation={friendshipId,participantIds:['social-a','social-b'],
    participantUsernames:{'social-a':'social_alice','social-b':'social_bob'},
    createdAt:serverTimestamp(),updatedAt:serverTimestamp(),lastMessage:'',lastMessageId:'',lastSenderUid:''};
  const invalidAccept=writeBatch(bob);
  invalidAccept.set(doc(bob,'friendships/'+friendshipId),friendship);
  invalidAccept.set(doc(bob,'friendLists/social-a/friends/'+friendshipId),aliceFriend);
  invalidAccept.set(doc(bob,'friendLists/social-b/friends/'+friendshipId),bobFriend);
  invalidAccept.set(doc(bob,'conversations/'+friendshipId),{
    ...conversation,
    accountRoomKeys:{'social-a':{keyId:'unvalidated',epoch:0,algorithm:'raw',wrappedKey:'plaintext'}},
  });
  invalidAccept.delete(doc(bob,'friendRequests/'+requestId));
  await assertFails(invalidAccept.commit());

  const accept=writeBatch(bob);
  accept.set(doc(bob,'friendships/'+friendshipId),friendship);
  accept.set(doc(bob,'friendLists/social-a/friends/'+friendshipId),aliceFriend);
  accept.set(doc(bob,'friendLists/social-b/friends/'+friendshipId),bobFriend);
  accept.set(doc(bob,'conversations/'+friendshipId),conversation);
  accept.delete(doc(bob,'friendRequests/'+requestId));
  await assertSucceeds(accept.commit());
  await assertSucceeds(getDoc(doc(alice,'messageDirectory/social_bob')));
  await assertSucceeds(getDoc(doc(bob,'messageDirectory/social_alice/devices/alice-web-device-1')));
  await assertSucceeds(getDocs(collection(alice,'friendLists/social-a/friends')));
  await assertSucceeds(getDocs(collection(bob,'friendLists/social-b/friends')));
  await assertFails(getDocs(collection(charlie,'friendLists/social-a/friends')));
  await assertFails(setDoc(doc(alice,'friendRequests/'+requestId),request));

  const sharedLocation=doc(alice,'sharedLocations/social-a/recipients/social-b');
  await assertSucceeds(setDoc(sharedLocation,{ownerUid:'social-a',recipientUid:'social-b',friendshipId,
    ciphertext:'encrypted-static-location',wrappedKey:'wrapped-static-key',updatedAt:serverTimestamp()}));
  await assertSucceeds(getDoc(doc(bob,'sharedLocations/social-a/recipients/social-b')));
  await assertFails(getDoc(doc(charlie,'sharedLocations/social-a/recipients/social-b')));
  await assertFails(setDoc(doc(bob,'sharedLocations/social-a/recipients/social-b'),{
    ownerUid:'social-a',recipientUid:'social-b',friendshipId,ciphertext:'changed',wrappedKey:'changed',updatedAt:serverTimestamp()}));
  await assertFails(setDoc(doc(alice,'sharedLocations/social-a/recipients/social-b'),{
    ownerUid:'social-a',recipientUid:'social-b',friendshipId,latitude:53.5461,longitude:-113.4937,updatedAt:serverTimestamp()}));

  const liveShare=doc(alice,'liveLocationShares/social-a/recipients/social-b');
  await assertSucceeds(setDoc(liveShare,{ownerUid:'social-a',recipientUid:'social-b',friendshipId,
    wrappedKey:'wrapped-live-key',createdAt:serverTimestamp()}));
  await assertSucceeds(getDoc(doc(bob,'liveLocationShares/social-a/recipients/social-b')));
  await assertFails(getDoc(doc(charlie,'liveLocationShares/social-a/recipients/social-b')));
  await assertFails(setDoc(doc(bob,'liveLocationShares/social-a/recipients/social-b'),{
    ownerUid:'social-a',recipientUid:'social-b',friendshipId,wrappedKey:'changed',createdAt:serverTimestamp()}));

  await assertSucceeds(getDoc(doc(alice,'conversations/'+friendshipId)));
  await assertSucceeds(getDocs(query(collection(alice,'conversations'),where('participantIds','array-contains','social-a'))));
  await assertFails(getDocs(collection(alice,'conversations')));
  await assertFails(getDocs(query(collection(alice,'conversations'),where('participantIds','array-contains','social-b'))));
  await assertFails(getDoc(doc(charlie,'conversations/'+friendshipId)));
  const deviceRoomKey={uid:'social-a',deviceId:'alice-web-device-1',publicKey:'alice-web-key',
    wrappedKey:'wrapped-for-alice-browser',updatedAt:serverTimestamp()};
  const notePointer = 'noteShareOwners/social-a/messages/test~message';
  await assertSucceeds(setDoc(doc(alice, notePointer), {entryId:'note'}));
  await assertFails(getDoc(doc(bob, notePointer)));
  await assertFails(setDoc(doc(bob, notePointer), {entryId:'other'}));
  // The server's warning mark cannot be set or cleared by any app, and never blocks a key copy.
  const devicePath = 'messageDirectory/social_alice/devices/alice-web-device-1';
  await assertFails(updateDoc(doc(alice, devicePath), {unconfirmed:false}));
  await env.withSecurityRulesDisabled(ctx => updateDoc(doc(ctx.firestore(),devicePath), {unconfirmed:true}));
  await assertFails(updateDoc(doc(alice, devicePath), {unconfirmed:false}));
  await assertSucceeds(updateDoc(doc(alice, devicePath), {updatedAt:serverTimestamp()}));
  await assertSucceeds(setDoc(doc(bob,`conversations/${friendshipId}/deviceKeys/social-a--alice-web-device-1`),deviceRoomKey));
  await assertSucceeds(getDoc(doc(alice,`conversations/${friendshipId}/deviceKeys/social-a--alice-web-device-1`)));
  await assertFails(getDoc(doc(charlie,`conversations/${friendshipId}/deviceKeys/social-a--alice-web-device-1`)));
  await assertFails(setDoc(doc(charlie,`conversations/${friendshipId}/deviceKeys/social-c--alice-web-device-1`),
    {...deviceRoomKey,uid:'social-c'}));

  const plaintextRef=doc(alice,'conversations/'+friendshipId+'/messages/plaintext-message');
  await assertFails(setDoc(plaintextRef,{senderUid:'social-a',senderUsername:'social_alice',body:'Private hello',
    deleted:false,sentAt:serverTimestamp(),clientSentAt:Date.now()}));

  const roomKeys={'social-a':'wrapped-a','social-b':'wrapped-b'};
  const participantPublicKeys={'social-a':'alice-key','social-b':'bob-key'};
  await assertSucceeds(updateDoc(doc(alice,'conversations/'+friendshipId),{updatedAt:serverTimestamp()}));
  // Server-seeded direct chats may carry an explicit type. They keep the same membership checks.
  await env.withSecurityRulesDisabled(async context =>
    updateDoc(doc(context.firestore(),'conversations/'+friendshipId),{type:'DIRECT'}));
  // The server marks a finished plan consultation on the chat; later updates must still work.
  await env.withSecurityRulesDisabled(context =>
    updateDoc(doc(context.firestore(),'conversations/'+friendshipId),{plansCompleted:true}));
  await assertSucceeds(updateDoc(doc(alice,'conversations/'+friendshipId),{updatedAt:serverTimestamp()}));
  await assertFails(updateDoc(doc(alice,'conversations/'+friendshipId),{plansCompleted:false}));
  await assertFails(updateDoc(doc(charlie,'conversations/'+friendshipId),
    {roomKeys,participantPublicKeys,updatedAt:serverTimestamp()}));
  await assertSucceeds(updateDoc(doc(alice,'conversations/'+friendshipId),
    {roomKeys,participantPublicKeys,updatedAt:serverTimestamp()}));
  const accountKeyId='123e4567-e89b-42d3-a456-426614174000';
  await env.withSecurityRulesDisabled(async context => {
    for (const uid of ['social-a','social-b']) await setDoc(
      doc(context.firestore(),'accountKeyDirectories',uid),
      {ownerUid:uid,keyId:accountKeyId,epoch:1,algorithm:'RSA-OAEP-256',publicKey:'A'.repeat(400),updatedAt:new Date()},
    );
  });
  const accountRoomKeys=Object.fromEntries(['social-a','social-b'].map(uid=>[uid,{
    keyId:accountKeyId,epoch:1,algorithm:'RSA-OAEP-256',wrappedKey:'A'.repeat(512),
  }]));
  await assertSucceeds(updateDoc(doc(alice,'conversations/'+friendshipId),
    {accountRoomKeys,updatedAt:serverTimestamp()}));
  await assertFails(updateDoc(doc(alice,'conversations/'+friendshipId),{
    accountRoomKeys:{...accountRoomKeys,'social-c':accountRoomKeys['social-a']},updatedAt:serverTimestamp()}));
  await assertFails(updateDoc(doc(alice,'conversations/'+friendshipId),{
    accountRoomKeys:{...accountRoomKeys,'social-a':{...accountRoomKeys['social-a'],keyId:'223e4567-e89b-42d3-a456-426614174000'}},
    updatedAt:serverTimestamp()}));
  // An empty conversation may repair stale wrapped keys because no message history can be lost.
  await assertSucceeds(updateDoc(doc(bob,'conversations/'+friendshipId),
    {roomKeys:{'social-a':'replacement','social-b':'replacement'},
      participantPublicKeys,updatedAt:serverTimestamp()}));
  await assertSucceeds(updateDoc(doc(alice,'messageDirectory/social_alice'),
    {publicKey:'alice-key-rotated',updatedAt:serverTimestamp()}));
  await assertSucceeds(updateDoc(doc(alice,'conversations/'+friendshipId),{
    roomKeys:{'social-a':'wrapped-a-rotated','social-b':'wrapped-b-rotated'},
    participantPublicKeys:{'social-a':'alice-key-rotated','social-b':'bob-key'},updatedAt:serverTimestamp()}));
  // A second participant can also repair this still-empty conversation with the current public keys.
  await assertSucceeds(updateDoc(doc(bob,'conversations/'+friendshipId),{
    roomKeys:{'social-a':'unauthorized-replacement','social-b':'unauthorized-replacement'},
    participantPublicKeys:{'social-a':'alice-key-rotated','social-b':'bob-key'},updatedAt:serverTimestamp()}));
  const encryptedRef=doc(alice,'conversations/'+friendshipId+'/messages/message-2');
  await assertSucceeds(setDoc(encryptedRef,{senderUid:'social-a',senderUsername:'social_alice',
    ciphertext:'encrypted-payload',deleted:false,sentAt:serverTimestamp(),clientSentAt:Date.now()}));
  await assertSucceeds(updateDoc(doc(alice,'conversations/'+friendshipId),{
    lastMessage:'Secure message',lastMessageId:'message-2',lastSenderUid:'social-a',updatedAt:serverTimestamp()}));
  // Once encrypted history exists, nobody may replace the room key and make that history unreadable.
  await assertFails(updateDoc(doc(bob,'conversations/'+friendshipId),{
    roomKeys:{'social-a':'late-replacement','social-b':'late-replacement'},
    participantPublicKeys:{'social-a':'alice-key-rotated','social-b':'bob-key'},updatedAt:serverTimestamp()}));
  await assertSucceeds(getDoc(doc(bob,'conversations/'+friendshipId+'/messages/message-2')));
  await assertFails(setDoc(doc(bob,'conversations/'+friendshipId+'/messages/safe-contact-plaintext'),
    {senderUid:'social-b',senderUsername:'social_bob',body:'Unencrypted reply',deleted:false,
      sentAt:serverTimestamp(),clientSentAt:Date.now()}));
  await assertSucceeds(setDoc(doc(bob,'conversations/'+friendshipId+'/messages/safe-contact-encrypted'),
    {senderUid:'social-b',senderUsername:'social_bob',ciphertext:'encrypted-safe-contact-reply',deleted:false,
      sentAt:serverTimestamp(),clientSentAt:Date.now()}));
  await assertFails(updateDoc(doc(bob,'conversations/'+friendshipId+'/messages/message-2'),
    {ciphertext:'Message unsent',deleted:true,deletedAt:serverTimestamp()}));
  await assertSucceeds(updateDoc(encryptedRef,{ciphertext:'Message unsent',deleted:true,deletedAt:serverTimestamp()}));
  const visible=await getDoc(doc(bob,'conversations/'+friendshipId+'/messages/message-2'));
  if(visible.data()?.ciphertext!=='Message unsent' || visible.data()?.deleted!==true)
    throw new Error('Encrypted unsent tombstone was not visible to both friends.');
  await assertFails(setDoc(doc(charlie,'conversations/'+friendshipId+'/messages/message-3'),
    {senderUid:'social-c',senderUsername:'social_charlie',ciphertext:'stolen',deleted:false,
      sentAt:serverTimestamp(),clientSentAt:Date.now()}));
});

for (const requestSource of ['SUPPORT_BUTTON', 'GROUP_CHAT']) {
test(`support conversations from ${requestSource} keep encrypted access when more than four people participate`, async () => {
  const owner=env.authenticatedContext('support-owner',{email:'support_owner@users.olive.invalid'}).firestore();
  const staff=env.authenticatedContext('support-staff',{email:'staff@example.ca',role:'STAFF'}).firestore();
  const contact=env.authenticatedContext('support-contact',{email:'support_contact@safe.olive.invalid'}).firestore();
  const guest=env.authenticatedContext('support-guest',{email:'support_guest@users.olive.invalid'}).firestore();
  const admin=env.authenticatedContext('support-admin',{email:'admin@example.ca',role:'ADMIN'}).firestore();
  const stranger=env.authenticatedContext('support-stranger',{email:'support_stranger@users.olive.invalid'}).firestore();
  const directory=[
    [owner,'support_owner','support-owner','owner-key'],
    [staff,'support_staff','support-staff','staff-key'],
    [contact,'support_contact','support-contact','contact-key'],
    [guest,'support_guest','support-guest','guest-key'],
    [admin,'support_admin','support-admin','admin-key'],
  ];
  // Organization sign-ins prove their username through the server-written account directory.
  await env.withSecurityRulesDisabled(async context => {
    for (const [uid,username,role] of [['support-staff','support_staff','STAFF'],['support-admin','support_admin','ADMIN']])
      await setDoc(doc(context.firestore(),`accountDirectory/${username}`),{uid,username,role});
  });
  for (const [client,username,uid,publicKey] of directory) {
    await assertSucceeds(setDoc(doc(client,`messageDirectory/${username}`),
      {uid,username,publicKey,updatedAt:serverTimestamp()}));
  }
  await assertFails(setDoc(doc(staff,'friendRequests/support-staff--support-owner'),{
    senderUid:'support-staff',senderUsername:'support_staff',recipientUid:'support-owner',
    recipientUsername:'support_owner',friendshipId:'support-staff--support-owner',createdAt:serverTimestamp(),
  }));
  const conversationId=`support-support-owner-ticket-${requestSource}`;
  const conversation={type:'SUPPORT',ownerUid:'support-owner',staffUid:'support-staff',adminUid:'support-admin',
    supportOrigin:'SUPPORT',supportTag:'NEEDS_ADMIN',
    requestSource,sourceConversationId:conversationId,
    friendshipId:conversationId,participantIds:['support-owner','support-staff','support-contact','support-guest','support-admin'],
    participantUsernames:{'support-owner':'support_owner','support-staff':'support_staff','support-contact':'support_contact',
      'support-guest':'support_guest','support-admin':'support_admin'},
    createdAt:serverTimestamp(),updatedAt:serverTimestamp(),lastMessage:'',lastMessageId:'',lastSenderUid:''};
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(),`conversations/${conversationId}`),conversation);
  });
  await assertSucceeds(getDoc(doc(owner,`conversations/${conversationId}`)));
  await assertSucceeds(getDoc(doc(staff,`conversations/${conversationId}`)));
  await assertSucceeds(getDoc(doc(contact,`conversations/${conversationId}`)));
  await assertSucceeds(getDoc(doc(guest,`conversations/${conversationId}`)));
  await assertSucceeds(getDoc(doc(admin,`conversations/${conversationId}`)));
  await assertFails(getDoc(doc(stranger,`conversations/${conversationId}`)));
  await assertFails(updateDoc(doc(owner,`conversations/${conversationId}`),
    {participantIds:['support-owner','support-staff'],updatedAt:serverTimestamp()}));
  const keys={roomKeys:{'support-owner':'owner-wrap','support-staff':'staff-wrap','support-contact':'contact-wrap',
    'support-guest':'guest-wrap','support-admin':'admin-wrap'},
    participantPublicKeys:{'support-owner':'owner-key','support-staff':'staff-key','support-contact':'contact-key',
      'support-guest':'guest-key','support-admin':'admin-key'},
    updatedAt:serverTimestamp()};
  await assertSucceeds(updateDoc(doc(owner,`conversations/${conversationId}`),keys));
  await assertFails(updateDoc(doc(staff,`conversations/${conversationId}`),{
    roomKeys:{'support-owner':'owner-wrap','support-staff':'staff-wrap'},
    participantPublicKeys:{'support-owner':'owner-key','support-staff':'staff-key'},updatedAt:serverTimestamp()}));
  await assertSucceeds(setDoc(doc(staff,`conversations/${conversationId}/messages/staff-message`),
    {senderUid:'support-staff',senderUsername:'support_staff',ciphertext:'encrypted-support-message',
      deleted:false,sentAt:serverTimestamp(),clientSentAt:Date.now()}));
  for (const [client,uid,username] of [[staff,'support-staff','support_staff'],
    [owner,'support-owner','support_owner'],[admin,'support-admin','support_admin']]) {
    const batch=writeBatch(client);
    const messageId=`batch-${uid}`;
    batch.set(doc(client,`conversations/${conversationId}/messages/${messageId}`),
      {senderUid:uid,senderUsername:username,ciphertext:'encrypted-support-message',
        deleted:false,sentAt:serverTimestamp(),clientSentAt:Date.now()});
    batch.update(doc(client,`conversations/${conversationId}`),
      {lastMessage:'Secure message',lastMessageId:messageId,lastSenderUid:uid,
        updatedAt:serverTimestamp()});
    await assertSucceeds(batch.commit());
  }
  await assertSucceeds(getDoc(doc(contact,`conversations/${conversationId}/messages/staff-message`)));
});
}

test('clocked-out tickets keep working while members cannot change the staff notice', async () => {
  const conversationId='support-shift-owner-ticket';
  const path=`conversations/${conversationId}`;
  const members=[['shift-owner','shift_owner'],['shift-staff','shift_staff']];
  const clients=members.map(([uid])=>env.authenticatedContext(uid,
    {email:`${uid.replaceAll('-','_')}@users.olive.invalid`}).firestore());
  const base={type:'SUPPORT',ownerUid:'shift-owner',staffUid:'shift-staff',adminUid:'',supportOrigin:'SUPPORT',
    supportTag:'SUPPORT',ticketNumber:1,friendshipId:conversationId,participantIds:members.map(([uid])=>uid),
    participantUsernames:Object.fromEntries(members),createdAt:serverTimestamp(),updatedAt:serverTimestamp(),
    lastMessage:'',lastMessageId:'',lastSenderUid:''};
  const seed=value=>env.withSecurityRulesDisabled(context=>setDoc(doc(context.firestore(),path),value));
  const send=(index,messageId)=>{
    const [uid,username]=members[index];
    const batch=writeBatch(clients[index]);
    batch.set(doc(clients[index],`${path}/messages/${messageId}`),{senderUid:uid,senderUsername:username,
      ciphertext:'encrypted-message',deleted:false,sentAt:serverTimestamp(),clientSentAt:Date.now()});
    batch.update(doc(clients[index],path),{lastMessage:'Secure message',lastMessageId:messageId,
      lastSenderUid:uid,updatedAt:serverTimestamp()});
    return batch.commit();
  };
  for (const [index,[uid,username]] of members.entries()) {
    await assertSucceeds(setDoc(doc(clients[index],`messageDirectory/${username}`),
      {uid,username,publicKey:`${uid}-key`,updatedAt:serverTimestamp()}));
  }
  const keys={roomKeys:Object.fromEntries(members.map(([uid])=>[uid,`${uid}-wrap`])),
    participantPublicKeys:Object.fromEntries(members.map(([uid])=>[uid,`${uid}-key`]))};
  for (const choice of ['','WAIT']) {
    await seed({...base,staffClockedOutAt:Date.now(),staffHandoverChoice:choice});
    for (const client of clients) {
      for (const change of [{staffClockedOutAt:0},{staffClockedOutAt:deleteField()},
        {staffHandoverChoice:choice?'':'WAIT'},{staffHandoverChoice:deleteField()}]) {
        await assertFails(updateDoc(doc(client,path),{...change,updatedAt:serverTimestamp()}));
        await assertFails(updateDoc(doc(client,path),{...change,lastMessage:'Secure message',
          lastMessageId:'hidden',lastSenderUid:'shift-owner',updatedAt:serverTimestamp()}));
        await assertFails(updateDoc(doc(client,path),{...change,...keys,updatedAt:serverTimestamp()}));
        await assertFails(updateDoc(doc(client,path),{...change,accountRoomKeys:{},updatedAt:serverTimestamp()}));
      }
    }
    await assertSucceeds(updateDoc(doc(clients[0],path),{...keys,updatedAt:serverTimestamp()}));
    for (const index of [0,1]) await assertSucceeds(send(index,`message-${choice||'none'}-${index}`));
  }
  // A member of a ticket with staff on duty cannot invent a notice.
  await seed(base);
  await assertFails(updateDoc(doc(clients[0],path),{staffClockedOutAt:Date.now(),updatedAt:serverTimestamp()}));
  await assertFails(updateDoc(doc(clients[0],path),{staffHandoverChoice:'WAIT',updatedAt:serverTimestamp()}));
  // Unexpected stored values are rejected on the next client write.
  for (const invalid of [{staffClockedOutAt:'now'},{staffClockedOutAt:-1},{staffHandoverChoice:'LEAVE'}]) {
    await seed({...base,...invalid});
    await assertFails(send(0,'invalid-notice'));
  }
  // Events are readable by members and written only by the server.
  await assertFails(setDoc(doc(clients[0],`${path}/membershipEvents/forged`),{action:'STAFF_REPLACED'}));
});

test('direct chats cannot be created with a staff notice', async () => {
  const friendshipId='notice-a--notice-b';
  const participantIds=['notice-a','notice-b'];
  const participantUsernames={'notice-a':'notice_a','notice-b':'notice_b'};
  await env.withSecurityRulesDisabled(context=>setDoc(doc(context.firestore(),`friendships/${friendshipId}`),
    {participantIds,participantUsernames,acceptedRequestId:'request',createdAt:serverTimestamp()}));
  const client=env.authenticatedContext('notice-a',{email:'notice_a@users.olive.invalid'}).firestore();
  const chat={friendshipId,participantIds,participantUsernames,createdAt:serverTimestamp(),
    updatedAt:serverTimestamp(),lastMessage:'',lastMessageId:'',lastSenderUid:''};
  for (const notice of [{staffClockedOutAt:1},{staffHandoverChoice:''}]) {
    await assertFails(setDoc(doc(client,`conversations/${friendshipId}`),{...chat,...notice}));
  }
  await assertSucceeds(setDoc(doc(client,`conversations/${friendshipId}`),chat));
});

test('personal group members can initialize keys and exchange encrypted messages while outsiders remain blocked', async () => {
  const ids=['group-owner','group-friend','group-contact'];
  const clients=ids.map(uid=>env.authenticatedContext(uid,{email:`${uid.replaceAll('-','_')}@users.olive.invalid`}).firestore());
  const outsider=env.authenticatedContext('group-outsider').firestore();
  const conversationId='personal-group-regression';
  const participantUsernames=Object.fromEntries(ids.map(uid=>[uid,uid.replaceAll('-','_')]));
  const participantPublicKeys=Object.fromEntries(ids.map(uid=>[uid,`${uid}-key`]));
  for (const [index,uid] of ids.entries()) {
    const username=participantUsernames[uid];
    await assertSucceeds(setDoc(doc(clients[index],`messageDirectory/${username}`),
      {uid,username,publicKey:participantPublicKeys[uid],updatedAt:serverTimestamp()}));
  }
  await env.withSecurityRulesDisabled(async context=>{
    await setDoc(doc(context.firestore(),`conversations/${conversationId}`),{
      type:'GROUP',ownerUid:ids[0],friendshipId:conversationId,participantIds:ids,participantUsernames,
      createdAt:serverTimestamp(),updatedAt:serverTimestamp(),lastMessage:'',lastMessageId:'',lastSenderUid:'',
    });
  });
  await assertSucceeds(updateDoc(doc(clients[0],`conversations/${conversationId}`),{
    roomKeys:Object.fromEntries(ids.map(uid=>[uid,`${uid}-wrapped-key`])),participantPublicKeys,
    updatedAt:serverTimestamp(),
  }));
  for (const [index,uid] of ids.entries()) {
    const messageId=`message-${index}`;
    const batch=writeBatch(clients[index]);
    batch.set(doc(clients[index],`conversations/${conversationId}/messages/${messageId}`),{
      senderUid:uid,senderUsername:participantUsernames[uid],ciphertext:'encrypted-group-message',
      deleted:false,sentAt:serverTimestamp(),clientSentAt:Date.now(),
    });
    batch.update(doc(clients[index],`conversations/${conversationId}`),{
      lastMessage:'Secure message',lastMessageId:messageId,lastSenderUid:uid,updatedAt:serverTimestamp(),
    });
    await assertSucceeds(batch.commit());
    for (const client of clients) await assertSucceeds(getDoc(doc(client,`conversations/${conversationId}/messages/${messageId}`)));
  }
  await assertFails(getDoc(doc(outsider,`conversations/${conversationId}`)));
  await assertFails(getDoc(doc(outsider,`conversations/${conversationId}/messages/message-0`)));
});

test('encrypted live coordinates are overwritten by their owner and readable only by authorized contacts', async () => {
  const owner=env.authenticatedContext('live-owner').database();
  const contact=env.authenticatedContext('live-contact').database();
  const stranger=env.authenticatedContext('live-stranger').database();
  const path='liveLocations/live-owner';
  const location={ciphertext:'encrypted-current-location',updatedAt:Date.now(),active:true,
    authorized:{'live-contact':true}};
  const trailPath='liveLocationTrails/live-owner';
  const trail={'1770000000000':{ciphertext:'encrypted-trail-one',updatedAt:1770000000000},
    '1770000002000':{ciphertext:'encrypted-trail-two',updatedAt:1770000002000}};
  await assertSucceeds(set(ref(owner,path),location));
  await assertSucceeds(set(ref(owner,trailPath),trail));
  await assertSucceeds(get(ref(contact,path)));
  await assertSucceeds(get(ref(contact,trailPath)));
  await assertFails(get(ref(stranger,path)));
  await assertFails(get(ref(stranger,trailPath)));
  await assertFails(set(ref(contact,path),{...location,ciphertext:'changed'}));
  await assertFails(set(ref(owner,trailPath+'/bad'),{latitude:53.55,longitude:-113.49,updatedAt:Date.now()}));
  await assertFails(set(ref(owner,path),{...location,latitude:53.55,longitude:-113.49}));
  await assertSucceeds(set(ref(owner,path),{...location,ciphertext:'encrypted-new-location',updatedAt:Date.now()}));
  await assertSucceeds(remove(ref(owner,path)));
  await assertSucceeds(remove(ref(owner,trailPath)));
  await assertFails(get(ref(contact,path)));
  await assertFails(get(ref(contact,trailPath)));
});

test('after a share ends a contact can read only the last place, and no new one is accepted', async () => {
  const owner=env.authenticatedContext('expiry-owner').database();
  const contact=env.authenticatedContext('expiry-contact').database();
  const stranger=env.authenticatedContext('expiry-stranger').database();
  const path='liveLocations/expiry-owner', trailPath='liveLocationTrails/expiry-owner';
  const minute=60_000, hour=60*minute;
  const share=(extra={})=>({ciphertext:'encrypted-current-location',updatedAt:Date.now(),active:true,
    authorized:{'expiry-contact':true},...extra});
  const timed=(expiresAt,extra={})=>share({expiresAt,trailExpiresAt:expiresAt,...extra});
  const trailPoint={ciphertext:'encrypted-trail',updatedAt:1};
  const visible=async (point,trail)=>{
    await (point?assertSucceeds:assertFails)(get(ref(contact,path)));
    await (trail?assertSucceeds:assertFails)(get(ref(contact,trailPath)));
    for(const target of [path,trailPath]) {
      await assertFails(get(ref(stranger,target)));
      await assertSucceeds(get(ref(owner,target)));
    }
  };
  await assertSucceeds(set(ref(owner,trailPath),{'1':trailPoint}));
  // Running shares, also while the phone is briefly offline and its last place is old.
  await assertSucceeds(set(ref(owner,path),timed(Date.now()+hour)));
  await visible(true,true);
  await assertSucceeds(set(ref(owner,path),timed(Date.now()+hour,{active:false,updatedAt:Date.now()-20*minute})));
  await visible(true,true);

  // The time runs out while the phone is off.
  const end=Date.now()+1_500, last=timed(end);
  await assertSucceeds(set(ref(owner,path),last));
  await new Promise(resolve=>setTimeout(resolve,2_000));
  await visible(true,false);
  await assertFails(set(ref(owner,path),{...last,ciphertext:'late'}));
  await assertFails(set(ref(owner,path),{...last,active:false,ciphertext:'late'}));
  await assertFails(set(ref(owner,path),{...last,active:false,updatedAt:last.updatedAt+1}));
  await assertFails(update(ref(owner),{[path]:{...last,ciphertext:'late'},[trailPath+'/2']:trailPoint}));
  await assertFails(set(ref(owner,trailPath+'/2'),trailPoint));
  await assertFails(update(ref(owner,path),{expiresAt:end-1,trailExpiresAt:end-1,active:false}));
  await assertSucceeds(update(ref(owner,path),{active:false}));
  await assertFails(update(ref(owner,path),{active:true}));
  await visible(true,false);
  // The next share replaces the last place, and opens a trail again.
  await assertSucceeds(update(ref(owner),{[path]:timed(Date.now()+hour),[trailPath]:null}));
  await assertSucceeds(set(ref(owner,trailPath),{'1':trailPoint}));
  await visible(true,true);
  // Every share with an end must carry the marker, or its trail would never be deleted.
  await assertFails(set(ref(owner,path),share({expiresAt:Date.now()+hour})));
  await assertFails(set(ref(owner,path),timed(Date.now()+hour,{trailExpiresAt:Date.now()+2*hour})));

  // Older app versions send no end time. Their Stop only sets active to false, so nothing stays readable.
  await assertSucceeds(set(ref(owner,path),share()));
  await visible(true,true);
  await assertSucceeds(set(ref(owner,path),share({updatedAt:Date.now()-6*minute})));
  await visible(false,false);
  await assertSucceeds(set(ref(owner,path),share({active:false})));
  await visible(false,false);

  // The longest share is 72 hours, with one hour of room for the clock.
  await assertSucceeds(set(ref(owner,path),timed(Date.now()+72*hour)));
  await assertFails(set(ref(owner,path),timed(Date.now()+74*hour)));
  await assertFails(set(ref(owner,path),timed('tomorrow')));
  await assertFails(set(ref(contact,path+'/expiresAt'),Date.now()+hour));

  // A stop removes everything, also after the end.
  await assertSucceeds(update(ref(owner),{[path]:null,[trailPath]:null}));
  // A disconnect notice that fires after the removal must not bring part of the share back.
  await assertFails(update(ref(owner,path),{active:false}));
  await assertFails(set(ref(owner,path),{...last,active:false}));
  await visible(false,false);
});

test('sharing without an end gives each contact an own place that only they can read and only one share can write', async () => {
  const owner=env.authenticatedContext('always-owner').database();
  const first=env.authenticatedContext('always-first').database();
  const second=env.authenticatedContext('always-second').database();
  const root='liveLocationAlways/always-owner', path=root+'/always-first', other=root+'/always-second';
  const share={shareId:'share-one',wrappedKey:'key-one',ciphertext:'pending',updatedAt:Date.now(),active:false};
  const place=(extra={})=>({shareId:'share-one',ciphertext:'place',updatedAt:Date.now(),active:true,...extra});
  // A position alone never creates a share, so a late upload cannot bring one back.
  await assertFails(update(ref(owner,path),place()));
  await assertSucceeds(set(ref(owner,path),share));
  await assertSucceeds(set(ref(owner,other),{...share,shareId:'share-two',wrappedKey:'key-two'}));
  await assertSucceeds(update(ref(owner,path),place()));
  await assertSucceeds(get(ref(first,path)));
  await assertSucceeds(get(ref(owner,root)));
  for(const target of [other,root,'liveLocationAlways']) await assertFails(get(ref(first,target)));
  await assertFails(get(ref(second,path)));
  await assertFails(update(ref(first,path),place()));
  await assertFails(remove(ref(first,path)));
  // A phone with a wrong clock cannot make its last place look live later.
  await assertFails(update(ref(owner,path),place({updatedAt:Date.now()+10*60_000})));
  // The same person can never be both sides, and nothing readable or extra is accepted.
  await assertFails(set(ref(owner,root+'/always-owner'),share));
  await assertFails(update(ref(owner,path),{latitude:53.5}));
  // After another phone started a new share, the old phone can no longer write.
  await assertSucceeds(set(ref(owner,path),{...share,shareId:'share-new',wrappedKey:'key-new'}));
  await assertFails(update(ref(owner,path),place()));
  await assertFails(update(ref(owner,path),{wrappedKey:'other-key'}));
  // Turned off for one contact: nothing is left for them, and the other contact keeps receiving.
  await assertSucceeds(remove(ref(owner,path)));
  assert.equal((await get(ref(first,path))).exists(),false);
  await assertFails(update(ref(owner,path),place({shareId:'share-new'})));
  await assertFails(update(ref(owner,path),{active:false}));
  await assertSucceeds(update(ref(owner,other),place({shareId:'share-two'})));
  await assertSucceeds(get(ref(second,other)));
});

test('a share with one contact can have an end, and then only the last place stays', async () => {
  const owner=env.authenticatedContext('end-owner').database();
  const contact=env.authenticatedContext('end-contact').database();
  const path='liveLocationAlways/end-owner/end-contact';
  const share=(id,expiresAt)=>({shareId:'share-'+id,wrappedKey:'key-'+id,ciphertext:'pending',updatedAt:Date.now(),active:false,
    ...(expiresAt===undefined?{}:{expiresAt})});
  const place=(id,extra={})=>({shareId:'share-'+id,ciphertext:'place-'+id,updatedAt:Date.now(),active:true,...extra});
  for(const end of [Date.now()-1_000,Date.now()+74*3_600_000,'soon']) await assertFails(set(ref(owner,path),share('bad',end)));
  // A running share can be neither shortened nor extended nor lose its end. That needs a new share.
  await assertSucceeds(set(ref(owner,path),share('long',Date.now()+3_600_000)));
  for(const end of [Date.now()+7_200_000,Date.now()+60_000,null]) await assertFails(update(ref(owner,path),{expiresAt:end}));
  await assertSucceeds(set(ref(owner,path),share('open')));
  await assertFails(update(ref(owner,path),{expiresAt:Date.now()+60_000}));
  await assertSucceeds(set(ref(owner,path),share('short',Date.now()+1_500)));
  await assertSucceeds(update(ref(owner,path),place('short')));
  await new Promise(resolve=>setTimeout(resolve,2_000));
  // No newer place after the end, also not together with a longer time.
  await assertFails(update(ref(owner,path),place('short')));
  await assertFails(update(ref(owner,path),{updatedAt:Date.now()}));
  await assertFails(update(ref(owner,path),{ciphertext:'later',active:false}));
  await assertFails(update(ref(owner,path),place('short',{expiresAt:Date.now()+60_000})));
  await assertSucceeds(update(ref(owner,path),{active:false}));
  await assertFails(update(ref(owner,path),{active:true}));
  assert.equal((await get(ref(contact,path+'/ciphertext'))).val(),'place-short');
  await assertFails(remove(ref(contact,path)));
  await assertSucceeds(remove(ref(owner,path)));
  assert.equal((await get(ref(contact,path))).exists(),false);
  await assertSucceeds(set(ref(owner,path),share('again',Date.now()+60_000)));
});

test('one contact can be taken out of a timed share, also after it ended', async () => {
  const owner=env.authenticatedContext('leave-owner').database();
  const gone=env.authenticatedContext('leave-gone').database();
  const stays=env.authenticatedContext('leave-stays').database();
  const path='liveLocations/leave-owner';
  const start=async expiresAt=>assertSucceeds(set(ref(owner,path),{ciphertext:'place',updatedAt:Date.now(),active:true,
    expiresAt,trailExpiresAt:expiresAt,authorized:{'leave-gone':true,'leave-stays':true}}));
  await start(Date.now()+3_600_000);
  await assertSucceeds(update(ref(owner),{[path+'/authorized/leave-gone']:null}));
  await assertFails(get(ref(gone,path)));
  await assertSucceeds(get(ref(stays,path)));
  await start(Date.now()+1_000);
  await new Promise(resolve=>setTimeout(resolve,1_500));
  await assertSucceeds(update(ref(owner),{[path+'/authorized/leave-gone']:null,[path+'/active']:false}));
  await assertFails(get(ref(gone,path)));
  await assertSucceeds(get(ref(stays,path)));
});

test('organization locations are written by users and readable only by admins', async () => {
  const user=env.authenticatedContext('map-user',{role:'USER'}).database();
  const admin=env.authenticatedContext('map-admin',{role:'ADMIN'}).database();
  const staff=env.authenticatedContext('map-staff',{role:'STAFF'}).database();
  const safeContact=env.authenticatedContext('map-safe',{role:'SAFE_CONTACT'}).database();
  const path='adminLiveLocations/map-user';
  const point={name:'Map User',latitude:53.5461,longitude:-113.4938,accuracy:8,
    updatedAt:Date.now(),active:true};
  const consent={version:1,agreedAt:databaseTime()};
  await assertSucceeds(set(ref(user,'staffLocationConsent/map-user'),consent));
  await assertSucceeds(set(ref(user,path),point));
  await assertSucceeds(get(ref(admin,'adminLiveLocations')));
  await assertSucceeds(get(ref(staff,'adminLiveLocations')));
  await assertFails(get(ref(safeContact,'adminLiveLocations')));
  await assertFails(set(ref(admin,path),point));
  await assertFails(set(ref(user,path),{...point,latitude:91}));
  await assertFails(set(ref(user,path),{...point,extra:'not allowed'}));
  const legacyUser=env.authenticatedContext('legacy-map-user',{email:'legacy_user@users.olive.invalid'}).database();
  const legacySafe=env.authenticatedContext('legacy-map-safe',{email:'legacy_safe@safe.olive.invalid'}).database();
  await assertSucceeds(set(ref(legacyUser,'staffLocationConsent/legacy-map-user'),consent));
  await assertSucceeds(set(ref(legacyUser,'adminLiveLocations/legacy-map-user'),point));
  await assertFails(set(ref(legacySafe,'staffLocationConsent/legacy-map-safe'),consent));
  await assertFails(set(ref(legacySafe,'adminLiveLocations/legacy-map-safe'),point));
});

const staffPoint=(extra={})=>({name:'Consent User',latitude:53.5461,longitude:-113.4938,accuracy:8,
  updatedAt:Date.now(),active:true,...extra});
const asServer=action=>env.withSecurityRulesDisabled(context=>action(context.database()));

test('a location for staff needs consent, and turning it off removes the consent and the point together', async () => {
  const uid='consent-user', path=`adminLiveLocations/${uid}`, consentPath=`staffLocationConsent/${uid}`;
  const user=env.authenticatedContext(uid,{role:'USER'}).database();
  const staff=env.authenticatedContext('consent-staff',{role:'STAFF'}).database();
  // Older app versions write like this, without asking.
  await assertFails(set(ref(user,path),staffPoint()));
  await assertFails(set(ref(user,consentPath),true));
  await assertFails(set(ref(user,consentPath),{version:1}));
  await assertFails(set(ref(user,consentPath),{version:1,agreedAt:Date.now()-60_000}));
  await assertFails(set(ref(user,consentPath),{version:1,agreedAt:databaseTime(),extra:true}));
  await assertSucceeds(set(ref(user,consentPath),{version:1,agreedAt:databaseTime()}));
  await assertSucceeds(set(ref(user,path),staffPoint()));
  await assertSucceeds(update(ref(user,path),{active:false,updatedAt:Date.now()}));
  await assertSucceeds(set(ref(user,path),staffPoint({latitude:54})));
  assert.equal((await assertSucceeds(get(ref(staff,path)))).val().latitude,54);
  // A point cannot be slipped in while the consent leaves.
  await assertFails(update(ref(user),{[consentPath]:null,[path]:staffPoint({latitude:55})}));
  await assertSucceeds(update(ref(user),{[consentPath]:null,[path]:null}));
  assert.equal((await assertSucceeds(get(ref(staff,path)))).exists(),false);
  await assertFails(set(ref(user,path),staffPoint()));
});

test('an open emergency lets a location through without consent, and only the server can mark one', async () => {
  const uid='sos-user', path=`adminLiveLocations/${uid}`, mark=`openEmergencies/${uid}`;
  const user=env.authenticatedContext(uid,{role:'USER'}).database();
  const other=env.authenticatedContext('sos-other',{role:'USER'}).database();
  await assertFails(set(ref(user,mark),true));
  await assertFails(set(ref(user,path),staffPoint()));
  await asServer(database=>set(ref(database,mark),true));
  await assertSucceeds(set(ref(user,path),staffPoint()));
  await assertFails(set(ref(other,path),staffPoint()));
  await assertSucceeds(get(ref(user,mark)));
  await assertFails(get(ref(other,mark)));
  await assertFails(get(ref(user,'openEmergencies')));
  await assertFails(remove(ref(user,mark)));
  await asServer(database=>remove(ref(database,mark)));
  await assertFails(set(ref(user,path),staffPoint({latitude:54})));
  // The phone may still take the point off the live map or delete it, but not move it.
  await assertFails(update(ref(user,path),{active:false,latitude:54}));
  await assertFails(update(ref(user,path),{updatedAt:Date.now()}));
  await assertSucceeds(update(ref(user,path),{active:false,updatedAt:Date.now()}));
  await assertFails(update(ref(user,path),{active:true}));
  await assertSucceeds(remove(ref(user,path)));
});

test('nobody but the owner can read, give or take away consent', async () => {
  const uid='owner-user', path=`staffLocationConsent/${uid}`;
  const owner=env.authenticatedContext(uid,{role:'USER'}).database();
  await assertSucceeds(set(ref(owner,path),{version:1,agreedAt:databaseTime()}));
  await assertSucceeds(get(ref(owner,path)));
  for (const [id,role] of [['other-user','USER'],['other-safe','SAFE_CONTACT'],['other-staff','STAFF'],['other-admin','ADMIN']]) {
    const other=env.authenticatedContext(id,{role}).database();
    await assertFails(get(ref(other,path)));
    await assertFails(get(ref(other,'staffLocationConsent')));
    await assertFails(set(ref(other,path),{version:1,agreedAt:databaseTime()}));
    await assertFails(remove(ref(other,path)));
    if (role!=='USER') await assertFails(set(ref(other,`staffLocationConsent/${id}`),{version:1,agreedAt:databaseTime()}));
  }
  await assertFails(get(ref(env.unauthenticatedContext().database(),path)));
});

test('encrypted private entries are restricted to wrapped-key recipients', async () => {
  const owner=env.authenticatedContext('entry-owner').firestore();
  const recipient=env.authenticatedContext('entry-recipient').firestore();
  const stranger=env.authenticatedContext('entry-stranger').firestore();
  const target=doc(owner,'privateEntries/secure-entry-1');
  const entry={id:'secure-entry-1',ownerUid:'entry-owner',ciphertext:'encrypted-json',
    wrappedKeys:{'entry-owner':'owner-key','entry-recipient':'recipient-key'},
    allowedUsers:['entry-owner','entry-recipient'],createdAt:serverTimestamp(),updatedAt:serverTimestamp()};
  await assertSucceeds(setDoc(target,entry));
  await assertSucceeds(getDoc(doc(recipient,'privateEntries/secure-entry-1')));
  await assertFails(getDoc(doc(stranger,'privateEntries/secure-entry-1')));
  await assertFails(updateDoc(doc(recipient,'privateEntries/secure-entry-1'),{ciphertext:'changed'}));
  await assertFails(setDoc(doc(owner,'privateEntries/bad-id'),entry));
  await assertFails(setDoc(doc(owner,'privateEntries/missing-key'),{...entry,id:'missing-key',
    wrappedKeys:{'entry-owner':'owner-key'}}));
  await assertSucceeds(updateDoc(target,{wrappedKeys:{'entry-owner':'owner-key'},
    allowedUsers:['entry-owner'],updatedAt:serverTimestamp()}));
  await assertFails(getDoc(doc(recipient,'privateEntries/secure-entry-1')));
});

test('web entry hashes are owner-only, cannot be listed, and never accept raw tokens', async () => {
  const alice=env.authenticatedContext('entry-alice').firestore();
  const bob=env.authenticatedContext('entry-bob').firestore();
  const anonymous=env.unauthenticatedContext().firestore();
  const value={tokenHash:'a'.repeat(64),updatedAt:serverTimestamp()};
  await assertSucceeds(setDoc(doc(alice,'webEntryLinks/entry-alice'),value));
  await assertSucceeds(getDoc(doc(alice,'webEntryLinks/entry-alice')));
  await assertFails(getDoc(doc(bob,'webEntryLinks/entry-alice')));
  await assertFails(getDoc(doc(anonymous,'webEntryLinks/entry-alice')));
  await assertFails(setDoc(doc(bob,'webEntryLinks/entry-alice'),value));
  await assertFails(getDocs(collection(alice,'webEntryLinks')));
  await assertFails(setDoc(doc(alice,'webEntryLinks/entry-alice'),{...value,token:'raw-secret'}));
  await assertFails(setDoc(doc(alice,'webEntryLinks/entry-alice'),{...value,tokenHash:'invalid'}));
  await assertSucceeds(setDoc(doc(alice,'webEntryLinks/entry-alice'),{...value,tokenHash:'b'.repeat(64)}));
  await assertSucceeds(deleteDoc(doc(alice,'webEntryLinks/entry-alice')));
});

test('profile field types lengths and coordinate boundaries are enforced', async () => {
  const owner=env.authenticatedContext('profile-boundary',{email:'profile_bound@users.olive.invalid'}).firestore();
  const target=doc(owner,'users/profile-boundary');
  const base={...profile,username:'profile_bound',address:{line1:'',line2:'',city:'Edmonton',province:'AB',postalCode:'',country:'Canada'}};
  await assertSucceeds(setDoc(target,{...base,address:{...base.address,latitude:90,longitude:180}}));
  await assertFails(setDoc(target,{...base,address:{...base.address,latitude:90.0001,longitude:0}}));
  await assertFails(setDoc(target,{...base,address:{...base.address,latitude:0,longitude:-180.0001}}));
  await assertFails(setDoc(target,{...base,fullName:'x'.repeat(121)}));
  await assertFails(setDoc(target,{...base,language:7}));
  await assertFails(setDoc(target,{...base,situation:'x'.repeat(2001)}));
});

test('directory owners cannot rename or transfer an existing identity', async () => {
  const alice=env.authenticatedContext('directory-a',{email:'directory_a@users.olive.invalid'}).firestore();
  const bob=env.authenticatedContext('directory-b',{email:'directory_b@users.olive.invalid'}).firestore();
  const target=doc(alice,'messageDirectory/directory_a');
  const row={uid:'directory-a',username:'directory_a',publicKey:'public-key',updatedAt:serverTimestamp()};
  await assertSucceeds(setDoc(target,row));
  await assertFails(updateDoc(target,{uid:'directory-b'}));
  await assertFails(updateDoc(target,{username:'directory_b'}));
  await assertFails(updateDoc(target,{publicKey:''}));
  await assertFails(updateDoc(doc(bob,'messageDirectory/directory_a'),{publicKey:'stolen'}));
  await assertSucceeds(updateDoc(target,{publicKey:'rotated-key',updatedAt:serverTimestamp()}));
});

test('entry link hashes rotate only with exact lowercase sha256 data', async () => {
  const owner=env.authenticatedContext('entry-owner').firestore();
  const other=env.authenticatedContext('entry-other').firestore();
  const target=doc(owner,'webEntryLinks/entry-owner');
  await assertSucceeds(setDoc(target,{tokenHash:'a'.repeat(64),updatedAt:serverTimestamp()}));
  await assertSucceeds(updateDoc(target,{tokenHash:'b'.repeat(64),updatedAt:serverTimestamp()}));
  await assertFails(updateDoc(target,{tokenHash:'B'.repeat(64),updatedAt:serverTimestamp()}));
  await assertFails(updateDoc(target,{tokenHash:'b'.repeat(63),updatedAt:serverTimestamp()}));
  await assertFails(updateDoc(target,{tokenHash:'b'.repeat(64),rawToken:'secret',updatedAt:serverTimestamp()}));
  await assertFails(setDoc(doc(other,'webEntryLinks/entry-owner'),{tokenHash:'c'.repeat(64),updatedAt:serverTimestamp()}));
});

test('private entry recipients and wrapped keys must match exactly', async () => {
  const owner=env.authenticatedContext('private-owner').firestore();
  const target=doc(owner,'privateEntries/private-entry-boundary');
  const base={id:'private-entry-boundary',ownerUid:'private-owner',ciphertext:'encrypted',
    wrappedKeys:{'private-owner':'owner-key'},allowedUsers:['private-owner'],createdAt:1,updatedAt:1};
  await assertSucceeds(setDoc(target,base));
  await assertFails(setDoc(doc(owner,'privateEntries/missing-owner'),{...base,id:'missing-owner',allowedUsers:['other'],wrappedKeys:{other:'key'}}));
  await assertFails(setDoc(doc(owner,'privateEntries/missing-key'),{...base,id:'missing-key',allowedUsers:['private-owner','other']}));
  await assertFails(setDoc(doc(owner,'privateEntries/extra-key'),{...base,id:'extra-key',wrappedKeys:{'private-owner':'key',other:'extra'}}));
  const recipients=Array.from({length:26},(_,index)=>`recipient-${index}`);
  await assertFails(setDoc(doc(owner,'privateEntries/too-many'),{...base,id:'too-many',allowedUsers:['private-owner',...recipients],
    wrappedKeys:Object.fromEntries(['private-owner',...recipients].map(uid=>[uid,'key']))}));
});


test('fitness records are sealed, profile-owned, bounded, and retain deletion tombstones', async () => {
  const alice = env.authenticatedContext('fitness-alice').firestore();
  const bob = env.authenticatedContext('fitness-bob').firestore();
  const anon = env.unauthenticatedContext().firestore();
  const path = 'users/fitness-alice/fitness/meal_2026-11-15_test-entry';
  const record = {schemaVersion: 1, payload: 'sealed1:c3ludGhldGljIG1lYWw=', updatedAt:serverTimestamp()};
  await assertSucceeds(setDoc(doc(alice,path),record));
  await assertSucceeds(getDoc(doc(alice,path)));
  await assertSucceeds(getDocs(collection(alice,'users/fitness-alice/fitness')));
  await assertFails(getDoc(doc(bob,path)));
  await assertFails(getDocs(collection(bob,'users/fitness-alice/fitness')));
  await assertFails(getDoc(doc(anon,path)));
  await assertFails(setDoc(doc(bob,path),record));
  await assertFails(setDoc(doc(alice,path),{...record,admin:true}));
  await assertFails(setDoc(doc(alice,path),{...record,payload:'sealed1:'+'x'.repeat(524289)}));
  await assertFails(setDoc(doc(alice,path),{...record,schemaVersion:2}));
  await assertFails(deleteDoc(doc(alice,path)));
  await assertFails(setDoc(doc(alice,path),{...record,payload:JSON.stringify({type:'string',value:'readable meal'})}));
  await assertFails(setDoc(doc(alice,path),{...record,payload:'sealed1:'}));
  const tombstone={...record,payload:'sealed1:dG9tYnN0b25l'};
  await assertSucceeds(setDoc(doc(alice,path),tombstone));
  assert.equal((await getDoc(doc(alice,path))).data().payload,tombstone.payload);
  await assertSucceeds(setDoc(doc(alice,path),record));
});

test('invite records are private and group key grants stop working when a member is removed', async () => {
  const owner = env.authenticatedContext('invite-owner', {email:'invite_owner@users.olive.invalid'}).firestore();
  const peer = env.authenticatedContext('invite-peer', {email:'invite_peer@safe.olive.invalid'}).firestore();
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db,'friendInviteOwners/invite-owner'), {code:'sampleCode', expiresAt:Date.now()+10000, claimedBy:''});
    await setDoc(doc(db,'friendInvites/hidden-token-hash'), {ownerUid:'invite-owner'});
    await setDoc(doc(db,'messageDirectory/invite_peer'), {uid:'invite-peer',username:'invite_peer',publicKey:'peer-key'});
    await setDoc(doc(db,'conversations/invite-group'), {participantIds:['invite-owner','invite-peer']});
    await setDoc(doc(db,'messagingPeerAccess/invite-owner/peers/invite-peer'), {conversationId:'invite-group'});
  });
  await assertSucceeds(getDoc(doc(owner,'friendInviteOwners/invite-owner')));
  await assertFails(getDoc(doc(peer,'friendInviteOwners/invite-owner')));
  await assertFails(getDocs(collection(owner,'friendInviteOwners')));
  await assertFails(getDoc(doc(owner,'friendInvites/hidden-token-hash')));
  await assertFails(setDoc(doc(owner,'friendInvites/forged'), {ownerUid:'invite-owner'}));
  await assertFails(setDoc(doc(owner,'friendInviteOwners/invite-owner'), {code:'forged'}));
  await assertFails(setDoc(doc(owner,'messagingPeerAccess/invite-owner/peers/stranger'), {conversationId:'invite-group'}));
  await assertSucceeds(getDoc(doc(owner,'messageDirectory/invite_peer')));
  await env.withSecurityRulesDisabled(context => updateDoc(doc(context.firestore(),'conversations/invite-group'), {participantIds:['invite-peer','third']}));
  await assertFails(getDoc(doc(owner,'messageDirectory/invite_peer')));
});

test('a person a note was shared with can add chat members but never touch existing access', async () => {
  const id='shared-entry-tamper';
  const staff=env.authenticatedContext('tamper-staff').firestore();
  const owner=env.authenticatedContext('tamper-owner').firestore();
  const wrapper=key=>({keyId:'k',epoch:1,algorithm:'RSA-OAEP-256',wrappedKey:key});
  const entry={id,ownerUid:'tamper-owner',ciphertext:'encrypted',
    wrappedKeys:{'tamper-owner':'owner-key','tamper-staff':'staff-key'},
    deviceWrappedKeys:{'tamper-owner--phone':'owner-phone'},
    accountWrappedKeys:{'tamper-owner':wrapper('owner-recovery')},
    allowedUsers:['tamper-owner','tamper-staff'],createdAt:1,updatedAt:1};
  await assertSucceeds(setDoc(doc(owner,`privateEntries/${id}`),entry));
  const target=doc(staff,`privateEntries/${id}`);
  await assertFails(updateDoc(target,{wrappedKeys:{...entry.wrappedKeys,'tamper-owner':'garbage'}}));
  await assertFails(updateDoc(target,{accountWrappedKeys:{'tamper-owner':wrapper('garbage')}}));
  await assertFails(updateDoc(target,{accountWrappedKeys:deleteField()}));
  await assertFails(updateDoc(target,{deviceWrappedKeys:{'tamper-owner--phone':'garbage'}}));
  await assertFails(updateDoc(target,{deviceWrappedKeys:{}}));
  // Only the owner decides who can read the entry. This is what older apps try when an admin joins a ticket.
  const withAdmin={
    wrappedKeys:{...entry.wrappedKeys,'tamper-admin':'admin-key'},
    allowedUsers:['tamper-owner','tamper-staff','tamper-admin'],
    updatedAt:serverTimestamp()};
  await assertFails(updateDoc(target,withAdmin));
  await assertFails(updateDoc(target,{allowedUsers:['tamper-owner','tamper-staff','tamper-admin']}));
  await assertFails(updateDoc(target,{accountWrappedKeys:{...entry.accountWrappedKeys,'tamper-admin':wrapper('admin-recovery')}}));
  await assertFails(updateDoc(target,{wrappedKeys:{...entry.wrappedKeys,'tamper-staff':'changed-own-key'}}));
  await assertFails(updateDoc(target,{ownerUid:'tamper-staff'}));
  await assertFails(updateDoc(target,{accountWrappedKeys:{'tamper-owner':wrapper('owner-recovery'),'tamper-staff':wrapper('x')},ciphertext:'x'}));
  // SecureDocumentRepository.ensureRecipientsHaveAccess: a reader saves their own recovery copy.
  await assertSucceeds(updateDoc(target,{wrappedKeys:entry.wrappedKeys,allowedUsers:['tamper-staff','tamper-owner'],
    accountWrappedKeys:{...entry.accountWrappedKeys,'tamper-staff':wrapper('staff-recovery')},updatedAt:serverTimestamp()}));
  // SecureDocumentRepository.unwrapEntryKey: a recovered reader saves a copy for their new phone.
  await assertSucceeds(updateDoc(target,{
    deviceWrappedKeys:{...entry.deviceWrappedKeys,'tamper-staff--new-phone':'staff-phone'},updatedAt:serverTimestamp()}));
  // A reader cannot add keys under other IDs, or more than a few, and so use up the room for the owner's devices.
  const kept={...entry.deviceWrappedKeys,'tamper-staff--new-phone':'staff-phone'};
  for(const id of ['tamper-owner--fake','filler','tamper-staff','tamper-staffx--a','tamper-staff--a,b','tamper-staff--a\nb','tamper-staff--'])
    await assertFails(updateDoc(target,{deviceWrappedKeys:{...kept,[id]:'filler'}}));
  await assertFails(updateDoc(target,{deviceWrappedKeys:{...kept,'tamper-staff--ok':'x','tamper-owner--fake':'x'}}));
  const devices=count=>Object.fromEntries(Array.from({length:count},(_,i)=>[`tamper-staff--d${i}`,'x']));
  await assertFails(updateDoc(target,{deviceWrappedKeys:{...kept,...devices(10)}}));
  await assertSucceeds(updateDoc(target,{deviceWrappedKeys:{...kept,...devices(9)}}));
  // A line break in a key that is already stored must not switch the count off.
  await updateDoc(doc(owner,`privateEntries/${id}`),{deviceWrappedKeys:{...kept,...devices(9),'tamper-owner--a\nb':'x'}});
  await assertFails(updateDoc(target,{deviceWrappedKeys:{...kept,...devices(10),'tamper-owner--a\nb':'x'}}));
  await updateDoc(doc(owner,`privateEntries/${id}`),{deviceWrappedKeys:kept});
  // The owner brings an escalated admin in.
  await assertSucceeds(updateDoc(doc(owner,`privateEntries/${id}`),{...withAdmin,
    accountWrappedKeys:{...entry.accountWrappedKeys,'tamper-staff':wrapper('staff-recovery'),'tamper-admin':wrapper('admin-recovery')}}));
  // SecureDocumentRepository.revokeAccessToEntry: a reader who has a recovery copy leaves with all their keys. Older
  // apps leave the recovery copy behind, which is refused.
  const ownerTarget=doc(owner,`privateEntries/${id}`);
  await updateDoc(ownerTarget,{deviceWrappedKeys:{...entry.deviceWrappedKeys,'tamper-staff--phone':'staff-phone'}});
  const withoutStaff={wrappedKeys:{'tamper-owner':'owner-key','tamper-admin':'admin-key'},
    deviceWrappedKeys:entry.deviceWrappedKeys,allowedUsers:['tamper-owner','tamper-admin'],updatedAt:serverTimestamp()};
  await assertFails(updateDoc(ownerTarget,withoutStaff));
  await assertSucceeds(updateDoc(ownerTarget,{...withoutStaff,
    accountWrappedKeys:{'tamper-owner':wrapper('owner-recovery'),'tamper-admin':wrapper('admin-recovery')}}));
  await assertFails(getDoc(target));
  // The owner may still replace every key and remove people.
  await assertSucceeds(setDoc(doc(owner,`privateEntries/${id}`),{...entry,ciphertext:'edited',
    wrappedKeys:{'tamper-owner':'new-owner-key'},deviceWrappedKeys:{},accountWrappedKeys:{},allowedUsers:['tamper-owner']}));
});

test('group members cannot replace working chat keys or remove recovery copies of others', async () => {
  const ids=Array.from({length:12},(_,index)=>`keyed-${index}`);
  const usernames=Object.fromEntries(ids.map((uid,index)=>[uid,`keyed_person_${index}`]));
  const publicKeys=Object.fromEntries(ids.map(uid=>[uid,`${uid}-key`]));
  const wrapped=Object.fromEntries(ids.map(uid=>[uid,`${uid}-wrap`]));
  const path='conversations/keyed-group';
  const member=env.authenticatedContext(ids[1],{email:'keyed_person_1@users.olive.invalid'}).firestore();
  const recovery=uid=>({keyId:'123e4567-e89b-42d3-a456-426614174000',epoch:1,algorithm:'RSA-OAEP-256',wrappedKey:`${uid}-recovery`});
  const seed=run=>env.withSecurityRulesDisabled(context=>run(context.firestore()));
  await seed(async db=>{
    for (const uid of ids) await setDoc(doc(db,`messageDirectory/${usernames[uid]}`),{uid,username:usernames[uid],publicKey:publicKeys[uid]});
    for (const uid of ids.slice(0,2)) await setDoc(doc(db,`accountKeyDirectories/${uid}`),{ownerUid:uid,keyId:recovery(uid).keyId,epoch:1});
    await setDoc(doc(db,path),{type:'GROUP',ownerUid:ids[0],friendshipId:'keyed-group',participantIds:ids,participantUsernames:usernames,
      createdAt:1,updatedAt:1,lastMessage:'',lastMessageId:'',lastSenderUid:''});
  });
  const write=value=>updateDoc(doc(member,path),{...value,updatedAt:serverTimestamp()});
  // First setup of a large group stays possible, but only with the key each person published.
  await assertFails(write({roomKeys:wrapped,participantPublicKeys:{...publicKeys,[ids[2]]:'forged'}}));
  await assertFails(write({roomKeys:wrapped,participantPublicKeys:{...publicKeys,[ids[5]]:'forged'}}));
  await assertSucceeds(write({roomKeys:wrapped,participantPublicKeys:publicKeys}));
  await assertSucceeds(write({lastMessage:'Secure message',lastMessageId:'m1',lastSenderUid:ids[1]}));

  await assertFails(write({roomKeys:{...wrapped,[ids[0]]:'garbage'},participantPublicKeys:{...publicKeys,[ids[2]]:'forged'}}));
  // Forging a later member's published key still cannot move anybody else's copy.
  await assertFails(write({roomKeys:{...wrapped,[ids[0]]:'garbage'},participantPublicKeys:{...publicKeys,[ids[11]]:'forged'}}));
  // Clearing the last message id would make the chat look empty and reopen the key reset path.
  await assertFails(write({lastMessageId:''}));

  // A member whose published key really changed is given a new copy; nobody else's copy moves.
  await seed(db=>updateDoc(doc(db,`messageDirectory/${usernames[ids[2]]}`),{publicKey:'rotated'}));
  const rotated={...publicKeys,[ids[2]]:'rotated'};
  await assertFails(write({roomKeys:{...wrapped,[ids[2]]:'new-wrap',[ids[0]]:'garbage'},participantPublicKeys:rotated}));
  await assertSucceeds(write({roomKeys:{...wrapped,[ids[2]]:'new-wrap'},participantPublicKeys:rotated}));

  // Someone added later receives a copy through the same write.
  await seed(async db=>{
    await setDoc(doc(db,'messageDirectory/keyed_late'),{uid:'keyed-late',username:'keyed_late',publicKey:'late-key'});
    await updateDoc(doc(db,path),{participantIds:[...ids,'keyed-late'],participantUsernames:{...usernames,'keyed-late':'keyed_late'}});
  });
  await assertSucceeds(write({roomKeys:{...wrapped,[ids[2]]:'new-wrap','keyed-late':'late-wrap'},
    participantPublicKeys:{...rotated,'keyed-late':'late-key'}}));

  const copies=Object.fromEntries(ids.slice(0,3).map(uid=>[uid,recovery(uid)]));
  await assertSucceeds(write({accountRoomKeys:copies}));
  await assertFails(write({accountRoomKeys:{}}));
  await assertFails(write({accountRoomKeys:{[ids[1]]:recovery(ids[1])}}));
  // A member refreshes their own copy, and cannot overwrite somebody else's.
  await assertFails(write({accountRoomKeys:{...copies,[ids[0]]:{...recovery(ids[0]),wrappedKey:'fresh'}}}));
  await assertSucceeds(write({accountRoomKeys:{...copies,[ids[1]]:{...recovery(ids[1]),wrappedKey:'fresh'}}}));
  // A leftover copy for somebody who is no longer in the chat may still be dropped.
  await seed(db=>updateDoc(doc(db,path),{'accountRoomKeys.gone':recovery('gone')}));
  await assertSucceeds(write({accountRoomKeys:copies}));
});

test('a profile cannot claim an organization role its sign-in does not have', async () => {
  const user=env.authenticatedContext('role-user',{email:'alice_user@users.olive.invalid',role:'USER'}).firestore();
  const target=doc(user,'users/role-user');
  await assertSucceeds(setDoc(target,{...profile,role:'USER'}));
  for (const role of ['STAFF','ADMIN']) {
    await assertFails(setDoc(target,{...profile,role}));
    await assertFails(setDoc(target,{...profile,role,triggerHash:''}));
  }
  const noClaim=env.authenticatedContext('role-none',{email:'alice_user@users.olive.invalid'}).firestore();
  await assertFails(setDoc(doc(noClaim,'users/role-none'),{...profile,role:'ADMIN'}));
  const staff=env.authenticatedContext('role-staff',{email:'staff@example.ca',role:'STAFF'}).firestore();
  await assertSucceeds(setDoc(doc(staff,'users/role-staff'),{...profile,role:'STAFF',triggerHash:''}));
  await assertFails(setDoc(doc(staff,'users/role-staff'),{...profile,role:'ADMIN',triggerHash:''}));
  await assertSucceeds(setDoc(target,{...profile,abuserName:'Name',coverType:'notes',cover_app:'NOTES',phone:'555-0100'}));
  for (const field of ['abuserName','coverType','cover_app','phone']) {
    await assertFails(setDoc(target,{...profile,[field]:'x'.repeat(501)}));
    await assertFails(setDoc(target,{...profile,[field]:5}));
  }
});

test('staff and admins publish a messaging key only under their own username', async () => {
  await env.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(),'accountDirectory/real_staff'),{uid:'real-staff',username:'real_staff',role:'STAFF'});
    await setDoc(doc(context.firestore(),'accountDirectory/new_victim'),{uid:'new-victim',username:'new_victim',role:'USER'});
  });
  const row=(uid,username)=>({uid,username,publicKey:'key',updatedAt:serverTimestamp()});
  const staff=env.authenticatedContext('real-staff',{email:'staff@example.ca',role:'STAFF'}).firestore();
  for (const role of ['STAFF','ADMIN']) {
    const other=env.authenticatedContext('other-org',{email:'other@example.ca',role}).firestore();
    for (const name of ['real_staff','new_victim','unclaimed_name'])
      await assertFails(setDoc(doc(other,`messageDirectory/${name}`),row('other-org',name)));
  }
  await assertFails(setDoc(doc(staff,'messageDirectory/new_victim'),row('real-staff','new_victim')));
  await assertSucceeds(getDoc(doc(staff,'messageDirectory/real_staff')));
  await assertSucceeds(setDoc(doc(staff,'messageDirectory/real_staff'),row('real-staff','real_staff'),{merge:true}));
  await assertSucceeds(setDoc(doc(staff,'messageDirectory/real_staff'),{...row('real-staff','real_staff'),publicKey:'next'},{merge:true}));
  // Accounts signed in with the older internal address do not need a directory entry.
  const legacy=env.authenticatedContext('legacy-staff',{email:'legacy_staff@staff.olive.invalid',role:'STAFF'}).firestore();
  await assertSucceeds(setDoc(doc(legacy,'messageDirectory/legacy_staff'),row('legacy-staff','legacy_staff')));
});

test('a large ticket with every optional field can still refresh its keys', async () => {
  const ids=Array.from({length:14},(_,index)=>`large-${index}`);
  const usernames=Object.fromEntries(ids.map((uid,index)=>[uid,`large_person_${index}`]));
  const keys=suffix=>Object.fromEntries(ids.map(uid=>[uid,`${uid}-${suffix}`]));
  const id='support-large-0-ticket';
  const recovery=suffix=>Object.fromEntries(ids.map(uid=>[uid,
    {keyId:'123e4567-e89b-42d3-a456-426614174000',epoch:1,algorithm:'RSA-OAEP-256',wrappedKey:`${uid}-${suffix}`}]));
  await env.withSecurityRulesDisabled(async context => {
    const db=context.firestore();
    for (const uid of ids) {
      await setDoc(doc(db,`messageDirectory/${usernames[uid]}`),{uid,username:usernames[uid],publicKey:`${uid}-new`});
      await setDoc(doc(db,`accountKeyDirectories/${uid}`),{ownerUid:uid,keyId:'123e4567-e89b-42d3-a456-426614174000',epoch:1});
    }
    await setDoc(doc(db,`conversations/${id}`),{type:'SUPPORT',ownerUid:ids[0],staffUid:ids[1],adminUid:ids[2],
      supportOrigin:'SUPPORT',supportTag:'NEEDS_ADMIN',ticketNumber:4,requestSource:'GROUP_CHAT',sourceConversationId:'source',
      supportConversationId:'other',staffClockedOutAt:5,staffHandoverChoice:'WAIT',friendshipId:id,participantIds:ids,
      participantUsernames:usernames,createdAt:1,updatedAt:1,lastMessage:'Secure message',lastMessageId:'m1',lastSenderUid:ids[0],
      roomKeys:keys('old-wrap'),participantPublicKeys:keys('old'),accountRoomKeys:recovery('old')});
  });
  const member=env.authenticatedContext(ids[13],{email:'large_person_13@users.olive.invalid'}).firestore();
  const write=value=>updateDoc(doc(member,`conversations/${id}`),{...value,updatedAt:serverTimestamp()});
  await assertSucceeds(write({roomKeys:keys('new-wrap'),participantPublicKeys:keys('new')}));
  await assertSucceeds(write({accountRoomKeys:{...recovery('old'),[ids[13]]:recovery('fresh')[ids[13]]}}));
  await assertSucceeds(write({lastMessage:'Secure message',lastMessageId:'m2',lastSenderUid:ids[13]}));
});
