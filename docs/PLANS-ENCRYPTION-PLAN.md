# Encrypting safety plans and private profile fields

Goal (owner decision): the server cannot read safety plans or the private parts of profiles, including the abuser's name and the home address. Locations stay readable so SOS and staff maps keep working.

Status: safety-plan readers, web writers with verified conversion and cleanup, the plan copy sent with SOS, and profile encryption, all behind switches. **Safety plans are still stored readable by the server, and so are profiles until `encryptProfiles` is switched on.** The Android changes have not been compiled or run here. Nothing is deployed.

## Owner decisions

1. No standing admin reading. The phone shares a copy of the plan with admins only when SOS is pressed.
2. Assigned staff still read and edit.
3. Encrypt everything about the abuser and the situation, including names, addresses, affected people, trusted contacts, questionnaire answers and the old and new values of these in activity history. City stays readable.
4. Recovery is set up automatically with the account password, as for notes.

SOS must never wait for or fail because of encryption or sharing. Readable copies are removed only after verified decryption, after 30 days, with the cleanup switch off by default.

## Built

- Section format: `web/src/services/SafetyPlanSeal.ts` and `SafetyPlanSeal.kt`, with the shared fixture `app/src/test/resources/safety-plan-seal-v1.json`. A sealed field value is `{"oliveSealed":1,"payload":base64(IV and AES-GCM text),"keys":{uid: account-keyset wrapper}}`, bound to the owner and section.
- SOS copy: when `sosPlanCopy` is on, `emergencyStart` asks the phone or browser for a copy of the plan. It is queued apart from the alert, encrypted for the admins who can open the report (same envelope, bound to `emergency_<id>`), and stored by `emergencyPlanShare` in `emergencyPlanCopies/{id}`. `emergencyPlanCopy` gives it to an admin only while the emergency is open and lists the opening in the owner's plan log. Sections the device could not open are named, not shown empty. Account deletion removes copies of resolved emergencies.
- Server: sealed values may be up to 32000 characters and are never merged or parsed. Documents sections publish `attachmentIds` for file grants. Older sections publish `empty`. Readable text never replaces sealed text; it is returned as a conflict.
- Android and web readers: open a sealed section with the account keys and show it read only. One that cannot be opened is marked, never shown as empty and never written over. Android keeps opened text in its encrypted store.

Deploy order: Functions, then Android, then web.

## Server switches

Set by hand in the Firestore document `serverSettings/encryption`. All are off when missing. Signed-in apps read them through the `encryptionSwitches` function.

| Field | Effect | Turn on |
| --- | --- | --- |
| `sosPlanCopy` | Phones and browsers send the plan copy with SOS | After Functions, Android and web are deployed |
| `endAdminPlanRead` | An admin who is not assigned can no longer open a plan | After `sosPlanCopy` works and the new apps are widely installed. An older app sends no copy, so admins then see no plan for that person |
| `encryptProfiles` | Apps encrypt private profile fields and activity history values, and the admin form leaves out the abuser and situation inputs | After Functions, Storage rules, Android and web are deployed |
| `encryptPlans` | The owner's app encrypts plan sections and converts readable ones | After Functions, Android and web with the writers are deployed |
| `cleanupReadable` | 30 days after a device verified its encrypted copy, it removes the readable profile fields and seals older history values, and the kept readable text of plan sections. Does nothing unless `refuseReadable` is also on | After real phones and browsers have opened converted profiles, including a new phone and a reinstall |
| `refuseReadable` | A cleaned profile cannot be overwritten by an older app (Storage rules), and an encrypted plan takes no readable text into a new section (`safetyPlanSync`). Readable text never replaces an encrypted section, whatever the switch says. Required for cleanup, because a build from before encryption would erase the only copy left in the account | With `cleanupReadable`. Older apps then fail to save the profile of a cleaned account. Turning it off later reopens that risk |

An admin assigned to an escalated consultation still reads and edits, like assigned staff.

## Profile encryption

- `encryptedPrivate` is `{version: 1, sealed, verifiedAt?, cleaned?}`. `sealed` uses the safety plan section format with the section name `profile`, readable only by the owner. It holds the abuser's name, situation, affected names, street lines, postal code, coordinates, trusted contacts and questionnaire answers. City, province and country stay readable.
- Until `cleaned`, the readable fields are kept and are the authority, so an older app's edit is not lost.
- Only an account with unlocked recovery keys writes ciphertext. A copy is marked verified only after it was uploaded, downloaded and opened.
- Uploads carry the version they read, and Storage rules refuse a stale one. The client libraries have no generation precondition, so the rules compare `baseGeneration` metadata.
- Turning `encryptProfiles` off again writes readable fields back on the next save by a device that can open them.
- Both apps keep an opened copy for the emergency PDF: the phone in its encrypted store, the browser encrypted with the value its PIN protects. A report says when details could not be opened.
- A `cleaned` profile that cannot be opened is never saved over. The save fails with a message.

Open: history records from older apps are still uploaded readable, and old object versions or soft-deleted copies in the bucket are not touched.

## Plan conversion and cleanup

`safetyPlanReadableCopies/{ownerUid}` is `{fields: {sectionKey: {value, revision, verifiedAt?}}, updatedAt}`. No app can read or write it. The server writes it in the same transaction that first stores a section encrypted, whoever sends it, with the readable text that was there and the revision of the encrypted section. Conversion itself sends the revision that was read, so a later edit turns it into a conflict and is not overwritten.

The owner's app does the following with `safetyPlanSync`, only with unlocked recovery keys, and only for locked-free sections:

1. Encrypt. Open the new value on the same device and compare it with the text before uploading. A value that does not open is never sent.
2. Upload: `{ownerUid, changes: [{key, value, revision, mutationId, deviceMerges: true, empty, attachmentIds?}]}`. `attachmentIds` is required for `_documents` sections.
3. Download again with a second request: `{ownerUid, changes: [], readableCopies: true}`. The response holds `plan` and `readableCopies: {key: {value, revision, verifiedAt?}}`, every copy still kept.
4. Open each section of that `plan`. A section passes when it is encrypted, opens, and either its revision differs from `copy.revision` (edited or re-keyed since) or its text equals `copy.value`.
5. Record: `{ownerUid, verified: [{key, revision}]}` with the revision of the opened section.

Run steps 3 to 5 once per app session while the plan has encrypted sections, and again after a failure (mark the session as checked only after step 5 succeeded). This is safe to repeat.

The first accepted `verified` row sets `verifiedAt`. The server removes a copy only when a later `verified` row for the section's current revision arrives at least 30 days afterwards with `cleanupReadable` and `refuseReadable` on. A device that can no longer open a section therefore never removes its readable text. With either switch off nothing is removed.

A proposal waiting beside a section keeps its text until the owner chooses, readable if an older app wrote it. Its readable `baseValue` is removed once the section is encrypted.

Android (`SafetyPlanSealing.kt`): `keep` already sends `readableCopies` and `verified` with these field names, so the server change needs nothing new from it. It still has to: open each sealed value before uploading (step 1, also in `send`), download with a separate request after uploading (step 3), and add the owner to `checkedOwners` only after the `verified` call succeeded. In `send`, when a conflicted section's current text equals the edit's base (only encryption or keys changed), resend the edit with the new revision instead of asking the owner to choose.

## Choices made until the owner says otherwise

- Recipient public keys are taken from the server as they are. Pinning a known key and warning on a change is not built.
- Plan owner and safe contact display names and usernames stay readable.
- An account without password recovery stays on readable data.

## Not built

1. Android plan writers: finish, compile and test them, including the steps under Plan conversion and cleanup. Web writers are built. Until both are released `encryptPlans` stays off.
2. Old object versions, backups and soft-deleted copies of plans and profiles are not removed by the cleanup.
3. Public key pinning.

## Who reads safety plans today

`safetyPlans/{ownerUid}` holds 18 text sections (`fields`), pending conflict copies, `ownerName`, `safeContactNames` and assignment data.

| Reader | How | Needs the text? |
| --- | --- | --- |
| Owner (Android, web) | Direct Firestore read and listener, `safetyPlanSync` | Yes |
| Safe contacts in `safeContactUids` | Direct Firestore read (rules), `safetyPlansSharedWithMe` for the list and `ownerName` | Yes |
| Assigned staff or admin | `safetyPlanOpen` one section at a time, `safetyPlanSync` to edit. Each read is logged | Yes |
| Any admin, open emergency | `safetyPlanOpen` with a typed reason, 30 minute grant, returns `ownerName`, logged | Yes |
| `safetyPlanSync` (server) | Merges offline edits inside the text (`mergeChecklist`), 4000 character limit per section | Yes |
| `safetyPlanAccessLog` (server) | `olderSections` parses text to see whether old sections are empty | Yes |
| `mediaTickets`, `chatUnsend` (server) | Parse attachment IDs inside the two documents sections to decide who may open a file | Attachment IDs only |
| `syncInvalidations` (server) | Compares the documents sections for changes, then reconciles file grants | Change detection only |
| Consultations, queue, ticket repair, staff shifts, connections, deletion, email triggers | Assignment, contact and timestamp fields | No |

Direct reads by staff and admins are refused by the rules.

Name lookups: `ownerName` and `safeContactNames` are blanked for staff and admins, except `ownerName` in an emergency read. `accountDirectory` separately holds `fullName`, `contactEmail` and `phone` for the admin account list, and emergency reports hold the username. Encrypting the plan does not hide any of these.

The emergency PDF does not read the safety plan.

## Who reads profile fields today

`accounts/{uid}/profile.json` in Cloud Storage. Rules allow only the owner. The server can read it with Admin rights.

| Field | Server use |
| --- | --- |
| `abuserName`, `situation`, `affectedNames`, street lines, postal code, `contacts`, `safetyIntake` | None found. `adminCreateAccount` writes what the admin typed (`defaultProfile`). Public sign-up saves the profile from the device |
| `address.city` | `profileComplete` for users and safe contacts |
| `fullName`, `dob`, `email`, `phone`, consent, `language`, `coverType`, `username`, `role` | Email sending, staff eligibility and names, account summary, completeness |

The emergency PDF is built on the person's own device (Android `EmergencyReportPdf`, web `EmergencyResponseService`) from the profile. It includes the abuser's name, home address and situation, and is uploaded encrypted to the chosen admins. So server-unreadable profile fields do not break it, **as long as the device can open them while offline and without a prompt at the moment of the alert**. SOS location and staff maps do not use the profile address.

The same values are also stored readable elsewhere:

- `accounts/{uid}/history/settings/*.json`: Android records old and new values for abuser name, situation and each address line.
- `accounts/{uid}/profile.json` object versions or soft-deleted copies, if the bucket keeps them.

Both must be handled or encrypting the profile achieves little.

## Stages

Each stage ships and is checked on real phones and browsers before the next starts.

### 1. Recovery first

- Require a verified recovery path (OPAQUE password recovery envelope or passkey) before any account writes ciphertext. Accounts without one stay on readable data and are asked to set it up.
- Test new phone, reinstall, sign out and in, password change, password reset outside the app (this loses recovery; see `ACCOUNT-PASSWORD-RECOVERY.md`), and account restore.
- Reuse the account keyset. Do not create a second recovery system.

### 2. Readers

- **Done:** both apps keep an unknown `encryptedPrivate` profile field on save. Without this, an Android app erased it on its next load or save. This build must be widely installed before anything writes the field; older builds still erase it.
- Fix the envelope format with shared Android and web test vectors: fresh AES-GCM key per write, bound to account ID and version, wrapped to the account keyset.
- Teach both apps to open it, falling back to readable fields. A failed decrypt must block saving and say so. It must never show or save empty values.
- Keep the opened values in the existing encrypted local store so an alert works offline.
- Plans: the same, per section, after the questions below are answered.

### 3. Writers

- Profile: write `abuserName`, `situation`, `affectedNames`, street lines, postal code and coordinates into `encryptedPrivate`. Keep `address.city` readable unless the owner chooses otherwise. Write with a Storage generation precondition so a stale device cannot overwrite a newer envelope.
- History records: encrypt the values or stop recording them.
- Admin-created accounts: stop sending these fields to `adminCreateAccount`; the person's device saves them.
- Plans: move merging from `safetyPlanSync` to the devices, with the server only checking a revision number. Raise the section size limit for ciphertext. Publish a readable list of attachment IDs per documents section so file grants still work. Replace the `olderSections` text check with a flag written by the device.
- Re-wrap keys when a safe contact, staff member or admin is added. Removing one needs a new key for later writes; it cannot take back what they already saw.
- Refuse readable writes from old apps for converted accounts.

### 4. Verified conversion

For each account: encrypt on the owner's device, upload, download again, decrypt, compare every field, then record success. Keep the readable copy. Interrupted runs must be safe to repeat and must not lose a later edit. Accounts that never open the app are not converted.

### 5. Delayed removal

After a waiting period with confirmed recovery and reads on the new format, remove the readable fields, readable history values and old object versions. A server cannot check the content, so removal relies on the recorded verification. Then block readable writes in rules and functions. A rollback keeps the readers.

## Still open

- Must a substituted public key be detected, or is it enough that stored data is unreadable?
- Offer a printed recovery code?
- Bucket versioning and soft-delete settings.
