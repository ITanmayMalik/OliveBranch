# Item 27 — encrypt notes and incidents

Status: implemented in code, not deployed. CI compiled the first Android version; later CI compiled the first Android version; later Android changes have not been compiled or run. Stages 1 to 5 exist; stage 6 (final cutoff) is not implemented or enabled.

## Owner decisions

Recovery uses the account password and is set up at sign-in; there is no printed code. A readable copy is removed 30 days after its encrypted copy is verified.

## As built

- Encrypted entries: `accounts/{uid}/encrypted_entries/{id}.json`. Format in `PrivateEntryStore.ts` and `PrivateEntryEnvelope.kt`.
- If recovery cannot be set up or unlocked, a new note is saved in the old readable form and converted later. An entry that already has an encrypted copy cannot be changed until it is unlocked.
- Web: after a reload the keys are locked. If the account password has opened the current account key in this browser before, a new note is encrypted to that key; the tab keeps showing it until it is locked or reloaded, then it counts as locked until unlocked.
- Android: signing in with the password restores the phone's copy of the recovery key, which sign-out removes.
- Receipts: `accounts/{uid}/entry_receipts/{id}.{readable object generation}.json`. The server's upload time starts the 30 days.
- Cleanup: `privateEntryCleanup` runs daily and does nothing until the Firestore document `system/privateEntryCleanup` has `enabled: true`. Set it only after the Android release with encrypted readers is out, because older apps cannot see notes whose readable copy is gone.
- Deploy order: Storage rules, then Functions, then web and Android.
- Bucket soft delete and object versioning keep removed files for their retention period. Check the bucket settings.
- Stage 6, later and only with owner approval: deny writes, then reads, on `history/private_entries` in `storage.rules`, and remove the readable fallback.

## Verified boundary

The main account-history object is `accounts/{uid}/history/private_entries/{id}.json`. Android history synchronization serializes the note/incident JSON; web history storage uses the corresponding account-history path. Local vault data, shared entry copies, attachments and emergency PDFs already have separate encryption. No existing function needs note body text for its work. Current OPAQUE/account-keyset recovery for encrypted files and chats is useful infrastructure, but it must be checked end to end before notes depend on it. Firebase Authentication still receives the sign-in password; do not call the whole system zero knowledge.

## Decisions reserved for the owner

- Offer a printed recovery code? Decide generation, one-time display, verification and storage instructions before implementing it.
- Automatically enroll note recovery at sign-in, or require an explicit setup step? What should happen if enrollment fails?
- Confirm the update/cutover policy for this item. The latest direction says there are no legacy app users, but a stale installed build must still be refused at the final write cutoff.
- How long do deleted objects and versions remain readable under the bucket's actual retention, soft-delete and versioning policies? Choose when readable versions must be removed. Do not assume deletion immediately erases them.
- Keep this rollout limited to notes/incidents, or later include profile, other history and safety-plan data? Those later categories are outside this implementation plan unless separately approved.

## Implementation order

1. **Recovery first.** Verify account-keyset enrollment, sign-in unlock, password change, new-device restore and sign-out behavior for each applicable role. Sign-out removes device keys; it must not strand the only copy. Test forgotten-password and missing-enrollment paths. A warning cannot substitute for verified recovery. Without an available password/recovery path, encrypted notes can be lost permanently.
2. **Readers before writers.** Teach Android and web to read the existing clear JSON and a versioned encrypted envelope. Reject malformed/unknown versions without overwriting the old object. Preserve all entry fields, edits, attachment references, incident coordinates, trash and deletion markers.
3. **Encrypted writes.** Generate a fresh AES-GCM content key for every write, using established platform cryptographic APIs. Encrypt the complete entry and authenticate its account ID, entry ID and schema version. Wrap the content key to the account keyset; do not store plaintext keys or use the current device key as the only recoverable copy. Proposed separate versioned storage must retain owner-only access and must never broaden rules. Keep local/offline queues encrypted and idempotent.
4. **Verified conversion.** For each old entry: upload the new encrypted object, re-download it, authenticate/decrypt it, compare every field and attachment reference, and durably record successful verification. Interrupted/retried conversion must not create duplicates or lose a later edit. An authenticated client verifies content; the server must not receive note text or content keys as proof.
5. **Delayed removal.** Only after verification, recovery readiness and confirmed adoption does a server-owned cleanup remove the readable object. A missing object, a timed-out upload, a client assertion alone, or a partial migration is not enough. Account for readable object versions and the chosen bucket retention policy. Keep an audit record without note content.
6. **Final cutoff.** Once the owner approves the verified rollout, block writes to the old readable path, then block its remaining reads as appropriate. Refuse stale clients and require an update. Re-run the migration completion checks before making the old path unavailable. A rollback must retain encrypted readers and recovery support; do not restore clear writes.

## Required tests and phone checks

Use a fake project and disposable synthetic notes only. Cover primary/backup plans remaining unchanged, note/incident edits, trash/restore, attachments, PDF inclusion, account deletion, sign-out and sign-in, a second phone/browser, password change, no recovery enrollment, wrong/forgotten password, lost device, interrupted conversion at every boundary, offline concurrent edits, corrupted ciphertext, mismatched account/entry IDs, missing wrapped keys, storage-version cleanup and stale-client refusal. Inspect stored test objects to confirm body/title/location text is absent. Related emulator rules tests must prove other accounts gain no access and the old path is blocked only at the approved stage.

Deployment proposal: recovery/read-capable clients first; encrypted writers and conversion second; verified cleanup third; restrictive old-path rules last. The exact cutover and retention choices remain pending. None of those stages has been executed.
