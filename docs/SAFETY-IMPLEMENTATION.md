# Safety behavior and limits

This is a source-code record, not a claim that a production deployment or real phone has been verified. The repository and its deployment may differ. Checked against the safety-fix commits through Item 26 and its history-preserving key-change follow-up.

## Entry, roles and platforms

Android has five User covers: Olive Fitness (default), Daily Digest, Zen, Park Out and Morning Puzzles. Their aliases are in `app/src/main/AndroidManifest.xml`. Staff and Admins share the Olive Tree name and icon; it is a workspace, not a cover. Safe Contacts have their own protected workspace. All four roles remain distinct.

A trigger word is checked and kept only on the phone. A new phone asks for it again. Double-tapping the olive opens the PIN screen; inside Park Out and Morning Puzzles, double-tapping a level/game title also opens it. Holding a game title does nothing. A User can hold the olive for two seconds to send an SOS. See `security/TriggerShortcut.kt`, `security/DeviceStore.kt`, `ui/covers/DiscreetCoverEntrySettings.kt`, `ui/session/SessionInfrastructure.kt` and `functions/src/accountStorage.js`.

Quick Exit returns to the cover and clears private session state; it does not erase browsing history or every device trace. Android screen-capture protection is enabled by default (`app/src/main/res/values/booleans.xml`). Safe Contact, Staff and Admin accounts have an app lock. PIN lockout uses elapsed time rather than the phone's date; web PIN protection also uses a non-exportable browser key.

Android UI text is available in English, French, Spanish, Arabic and Simplified Chinese. Web, watch, emails and emergency PDF text are English only. The Wear OS app is fitness only and cannot send an SOS (`wear/src/main/AndroidManifest.xml`, `WatchFitnessRepository.kt`). The home screen widget is planned, not implemented. Android backup is disabled (`android:allowBackup="false"`); there is no general account-data export. These are deliberate privacy choices, separate from saving an individual file or an emergency PDF.

## Contacts, plans and support

Contacts and Safe Contacts share one page. Saving a person's details does not connect or alert them. An accepted friend invitation establishes a connection. Plan access requires the owner's approval; a connection alone does not grant it. Two safety plans cover nine sections. See `SessionSafetyPlans.kt`, `SafetyPlanRepository.kt`, `safetyPlanAccess.js` and the corresponding server rules.

Only Users open regular support tickets. Users and Safe Contacts can request staff from a chat. Staff can escalate an assigned ticket to an Admin. Waiting requests are assigned to available staff and the inbox prioritizes the longest wait. After two minutes, waiting owners see hotline options. A sent message or notification is never evidence that someone has seen it. Staff see ticket numbers rather than the owner's name in tickets; the live organization map may still show names when access to location is allowed. See `supportTickets.js`, `supportGroups.js`, `supportQueue.js`, `staffShifts.js` and `ticketAlias.js`.

Assigned staff and authorized admins can open plans, and each server-mediated opening is logged for the owner. Emergency administrator access needs a reason. Removed/disabled staff lose assignment access; re-enabling them does not restore old tickets automatically. Changes in staff assignment preserve ticket history.

## SOS and check-ins

An SOS alerts admins only. It never contacts emergency services. Sending, server acceptance, an admin being notified, and an admin responding are separate states. None means that help is on the way. Only admins resolve emergencies. See `emergencyReports.js`, `emergencyResponse.js` and Android `emergency_status.xml`.

The encrypted emergency PDF includes the profile, available current coordinates and all saved, non-deleted incident records, not only records marked as evidence. Trashed/purged incidents are excluded. Its report text is English only. See `EmergencyReportPdf.kt`, especially `emergencyIncidents`, and `SafetyDocumentController.kt`.

The User must consent before routine location is visible to staff/admins, apart from the open-SOS access path. Android's permission and background limits can prevent live SOS location even when the alert itself succeeds. Approximate-only permission does not send a live SOS position. SOS tracking does not restart automatically after a reboot; the app must be opened. Do not tighten the SOS write as a shortcut to solve staff-name exposure.

A missed check-in reports results per person. Notification sent is different from seen. Account deletion cancels an active check-in under the current policy. Fake calls refuse emergency numbers; they do not call emergency services. Hotlines are organized by Canadian province and territory. See `data/checkin/`, `data/fakecall/`, `HotlineDirectory.kt` and `functions/src/checkIn*.js`.

## Location

Android supports requests for a location inside chat and always-on sharing with one contact at a time. Live updates can expire or be stopped; the last known location remains until removed, without a time limit. Always-on sharing has no reminder. The web Safe Contact workspace does not display a User's shared location. Location is access-controlled and is not end-to-end encrypted. See `AlwaysLocationSharing.kt`, `LocationSharingRepository.kt`, `StaffLocationSharing.kt`, `functions/src/liveLocationExpiry.js` and `functions/src/staffLocation.js` and Realtime Database rules.

## Encryption and recovery

Messages, shared note copies, file attachments, document metadata and emergency PDFs are encrypted on the client. Document text is processed on the phone and then stored encrypted with the file; it is incorrect to say it never leaves the phone. See `MediaUploadWorker.kt`, `SecureDocumentRepository.kt`, `ppocr-sdk/` and the media ticket functions.

Current apps store private notes and incident reports as ciphertext at `accounts/{uid}/encrypted_entries/{id}.json`, once password recovery (set up with the account password at sign-in) is available. Readable copies can still exist at `accounts/{uid}/history/private_entries/{id}.json`: from older app versions, from accounts whose recovery could not be set up or unlocked, and from before conversion. The server can read those. A converted readable copy is removed 30 days after the owner's device verified the encrypted one, only after the owner enables the cleanup. Do not say every note is encrypted until the cleanup has run and old-path writes are blocked. Safety-plan cloud fields and account profiles are still server-readable. Do not describe the whole service as zero knowledge. See `docs/NOTES-ENCRYPTION-PLAN.md`.

OPAQUE protects the recovery exchange and wrapped recovery key, while Firebase Authentication still receives the sign-in password. Recovery requires prior enrollment and the correct account password; forgetting it can permanently lose encrypted data. See `docs/ACCOUNT-PASSWORD-RECOVERY.md`, `AccountKeysetEnvelope.kt`, `OpaqueRecoveryFlow.ts` and `passwordRecovery.js`.

Live calls are Android only; web supports encrypted voice notes. Android calls are encrypted end to end using a key distributed through the encrypted chat. Servers still see who called, when and for how long. The call server verifies chat membership and supplies caller names; it blocks clients without call encryption. The server needs Firestore read access. Active removal from an already-running call and the one-hour token lifetime remain a separate unresolved gap. See `CallEncryption.kt`, `website/voip-library/src/server.js` and `src/livekit.js`.

Owners alone can add readers to shared notes/files. Revoking removes each current reader's envelopes, but cannot erase plaintext or keys already copied to a device. Web unsend currently leaves the underlying note/file grant, and Android unsend can miss recipients who already left; do not promise that unsend recalls every copy. Item 26 preserves the established chat key during consultation changes and removes the leaver's server envelopes. Recovery requires a surviving original key. The follow-up changes the send key after membership removal, keeps earlier keys in an encrypted history bundle, and blocks stale sends until activation. Opening an existing chat in a current client enrolls it once so keys known by members removed before this release are replaced too. This cannot erase old plaintext/keys or disconnect an existing call. See `docs/CHAT-KEY-CHANGES.md`.

## Changes checked in commits and code

| Item | Commit | Behavior and implementation evidence |
| --- | --- | --- |
| Location requests / always-on | `46ef5b79`, `e08855a3`, `75809a5d` | Chat requests, one-contact always-on sharing, last-known retention; location repositories and services. |
| 7 | `99351289` | Consent before staff/admin location sharing; `StaffLocationSharing.kt`, `OliveActivity.kt`, location rules. |
| 8 | `d93fcf72` | Staff/admin plan opening log; `PlanAccessLog.kt`, `safetyPlanAccess.js`. |
| 9 | `ca57876f` | App locks for Safe Contacts, Staff and Admins; session app-lock flow and `DeviceStore.kt`. |
| 10–11 | `9ba5ed13`, `52700d1a` | SOS assignment/repeated admin notices and reader disclosure; `emergencyResponse.js`. |
| 12b | `ca6a1513` | New-device notices, confirmation/removal, revoked sessions; account-device functions and dialogs. |
| 12c | `5c7dfdcf` | Call encryption, with metadata visible; Android call encryption and token checks. |
| 13 | `fd29ec8e` | Call membership and server-selected caller names; VoIP server Firestore checks. |
| 14 | `298c90c4` | Remove/block on Android and web; blocked new groups/tickets refused or filtered; `connections.js`. |
| 15 | `0a9a4cdb` | Adding to a direct chat creates a separate group; existing direct history stays private; `supportGroups.js`. |
| 16 / 16b | `d5f4eb76`, `f42c17e9` | Owner-only grants and complete current-reader revocation; secure document repositories and rules. |
| 17 | `17aca7db` | Typed-username deletion, admin lock, open-emergency block, late-write sweep; `accountDeletion.js`. Other members' chat messages remain. |
| 18 | `4baf118a` | Check-in result per recipient and honest sent/seen language; check-in services and resources. |
| 19 | `72535195` | Waiting-ticket assignment, expired-shift clock-out, two-minute hotline prompt, web staff request; queue and shift functions. |
| 20 | `07d8b011` | Elapsed-time PIN lockout and non-exportable web PIN key; lockout utilities and local browser account storage. |
| 21 | `64b7d2b9` | Local trigger and cloud blanking; account sync sanitizers. Optional cleanup script is never run by an agent. |
| 22 | `dbf03b58` | Double-tap game title opens PIN; holding it does nothing; game cover entry handlers. |
| 23 | `8ed715b9` | Removed staff access ends, selected admin/plan/support/shift endpoints enforce App Check, private login lookup, numbered ticket aliases. App Check is not yet universal. |
| 24 | `0a873ac2` | Honest notices about Android SOS live-location limits; location permission/service state and localized resources. |
| 26 | `87979ee7` | Consultation membership preserves other keys and Chat Info friends; clients refuse history-key replacement. |

## Deployment and verification boundary

Deployment is manual and coordinated: prepare App Check, identity configuration and call-server Firestore permission; deploy Firestore rules/indexes, database and Storage rules; Functions; call server; then web and Android together. Account deletion needs the R2 secrets. The trigger-word cleanup script remains optional and user-run only. Older versions already have compatibility limits from the previous phases; rollback of upgraded web PINs is unsafe. No production deploy is implied by this record.

Use the isolated clone, fake Android config and emulators/stubs. Never test Android in the main project with its tracked live configuration. Related tests do not replace phone checks for encrypted calls/reconnects, removal/blocking during calls and location/check-ins, SOS permission/background/reboot cases, PIN lockout clock changes, every cover, account deletion and staff removal, anonymous tickets on a second phone, staff sign-in, Quick Exit, TalkBack, large text and Arabic. App Check, real push, native-language review and production REST interoperability still need a separate test-environment/device check.
