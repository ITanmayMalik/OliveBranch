# Encrypting safety plans and private profile fields

Goal (owner decision): the server cannot read safety plans or the private parts of profiles, including the abuser's name and the home address. Locations stay readable so SOS and staff maps keep working.

Status: map and plan. Only one preparatory step is in the code: Android and web now keep an `encryptedPrivate` profile field when they save. Nothing writes it yet. No data, rules or functions have changed. Plans and profiles are still readable by the server.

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
| `abuserName`, `situation`, `affectedNames`, street lines, postal code, `contacts`, `safetyIntake` | None found. Written once by `createPublicAccount` / `adminCreateAccount` from what was typed (`defaultProfile`) |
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
- Account creation: stop sending these fields to `createPublicAccount` and `adminCreateAccount`; the device saves them after sign-in.
- Plans: move merging from `safetyPlanSync` to the devices, with the server only checking a revision number. Raise the section size limit for ciphertext. Publish a readable list of attachment IDs per documents section so file grants still work. Replace the `olderSections` text check with a flag written by the device.
- Re-wrap keys when a safe contact, staff member or admin is added. Removing one needs a new key for later writes; it cannot take back what they already saw.
- Refuse readable writes from old apps for converted accounts.

### 4. Verified conversion

For each account: encrypt on the owner's device, upload, download again, decrypt, compare every field, then record success. Keep the readable copy. Interrupted runs must be safe to repeat and must not lose a later edit. Accounts that never open the app are not converted.

### 5. Delayed removal

After a waiting period with confirmed recovery and reads on the new format, remove the readable fields, readable history values and old object versions. A server cannot check the content, so removal relies on the recorded verification. Then block readable writes in rules and functions. A rollback keeps the readers.

## Questions for the owner

Work stops before envelope readers, writers and any plan change until these are answered.

1. **Who can read a plan in an emergency?** Today any admin can, after giving a reason, even if never assigned. With encryption someone must already hold a key.
   - a. Wrap every plan to every admin. Keeps today's behavior. Admins could technically decrypt at any time, and new admins need a phone to re-wrap for them.
   - b. Wrap to a separate emergency key held by trusted admins or split between two. Stronger, needs key custody and rotation.
   - c. The person's phone shares a copy when they raise SOS. Fails if the phone is taken, broken or cannot finish the upload.
   - d. No emergency reading of plans. Simplest and most private.
2. **Staff and admin editing.** Should an assigned staff member still read and edit the plan? If yes, the owner's device wraps the key to them on assignment, and they cannot open the plan until that device has been online.
3. **Server "cannot read" strength.** The server hands out the public keys that devices wrap to, and serves the web app. Is it enough that stored data is unreadable, or must key substitution also be detected?
4. **Which profile fields** beyond the abuser's name and address: situation, affected people, trusted contacts and their addresses, the safety plan questionnaire (abuse types, immigration status)? May city stay readable?
5. **Admin-created accounts.** The admin form collects the abuser's name and situation. Remove those inputs?
6. **No recovery path.** May an account skip encryption, or is setup required? Forgetting every secret would lose the data for good. Offer a printed recovery code?
7. **Plan names.** Should `ownerName` still be shown to an admin in an emergency?
8. **Removal timing.** How long to keep readable copies, and what are the bucket's versioning and soft-delete settings?
