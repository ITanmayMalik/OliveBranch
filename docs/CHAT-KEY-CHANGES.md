# Item 26 follow-up — history-preserving chat key changes

Status: implemented in source; test/environment results are recorded in the completion report. No production data or deployment was changed. The owner approved blocking old senders in upgraded chats and stated there are no legacy app users.

## Behavior

On the first current-client open, an App Check-protected callable enrolls an existing open chat by requiring generation 1. This also addresses keys held by people removed before this release. A brand-new chat creates its first key at that generation. Each later membership removal advances the required generation in the same server transaction that removes access. Covered paths include consultation changes, normal removal/leave, connection removal from tickets, account/staff removal, staff replacement and ticket repair. Additions and harmless retries do not advance it. Closed histories stay read-only.

The old envelopes remain available to current members until a device with a surviving key completes the change. That device generates a fresh AES-GCM key, encrypts the earlier keys into `keyHistory` under the fresh key, and wraps the fresh key for current participants. The transaction publishes `roomKeyGeneration`, the encrypted history, participant envelopes and fresh account-recovery envelopes together. `accountRoomKeyGeneration` binds recovery copies to the activated key, so a stale recovery copy is not mistaken for the current one. The existing asymmetric and AES-GCM platform APIs are used; no new cryptographic algorithm is introduced. Registered-device envelopes then receive the current key. If an existing enrolled recovery directory cannot be read/wrapped, activation fails rather than silently dropping that recovery path.

The server owns `keyGeneration`; clients cannot advance or roll it back. Messages carry their actual `keyGeneration`. Rules and server-mediated attachment publishing require both the required and activated generations to match it. While a change is pending, sending is blocked. Old clients without a generation cannot send in an upgraded chat. New avatar, reaction and call-key writes are also generation-bound. A recovering current member may publish the old active device envelope during a pending change to retain history access, but cannot overwrite an activated newer device envelope with it.

Android and web select the appropriate historical key when displaying an older message. Android caches the encrypted history bundle beside the device-wrapped current key, within the existing protected cache. Reactions to older messages use the current key, rather than exposing new reaction text under a departed member's key. Older avatars/call-key records can still be opened with their historical generation where access remains authorized.

For queued Android text or attachment messages, the worker first enrolls the chat. If a change is pending it waits. Once the current key is available, it confirms on the server that the previous message ID was never accepted, re-encrypts the pending ciphertext through the retained history key, and persists the replacement ciphertext before delivery. IDs, timestamps and queue sequence remain unchanged. A previously accepted message is not rewritten, preserving retry idempotency. No plaintext is written into the outbox.

## Limits

A new key cannot recover an original key that no device/account envelope still holds. Earlier mixed-key history already damaged by the old bug cannot be recreated. A departed person may retain earlier plaintext, keys or downloads; these cannot be recalled. Protection of new ciphertext begins once the fresh key is activated; rules block new sends before that. An already-connected call has a separate media key and is not forcibly disconnected by this change; active call removal remains a separate planned fix.

History grows with key changes and is bounded by the rules/document-size limits. If a bundle cannot be stored, the change fails and sending stays blocked; history is not silently truncated. An authorized malicious current participant can still copy keys or plaintext to someone else; this is not prevention of deliberate disclosure by a reader.

## Members cannot overwrite each other's copies

A member can create a device or account-recovery copy that is missing, and renew a device copy from before a key change. Only its owner can replace or remove a current copy. A device that cannot open its own copy removes it so another member can send a working one. A modified app can still be first to create a bad copy for a brand-new device; the owner can remove it, but it could be written again.

A chat with no messages can still be given a new key at the same generation, so until the first message all of its copies can be replaced, and current apps send every copy again when they open it. A modified app used by a member could leave a bad copy there just before the first message; its owner's app removes it once another copy opens the chat's messages and it does not.

A replaced public key must be the one its owner published. A write that changes the key of the seventh or a later member can check two keys, apart from members one and two, in chats of up to 34. A larger write may add keys for later members but not replace any, unless the keys of all of the first six changed too. If a later member and two or more others from the third onwards change their keys before anyone opens the chat, its shared key map cannot be refreshed until a server repair; current device copies still work, but a pending key change stays blocked. Account-recovery copies of others cannot be replaced at any position, but the server rules cannot check that a newly added one is usable: its owner can replace it.

## Replaced keys are kept and restored

Rules cannot check that a new room key or history bundle is real, so a modified app used by a current member could publish junk. When a key change is activated, the `chatKeyArchive` trigger saves the replaced `roomKeys`, `accountRoomKeys` and `keyHistory` of current members in `conversations/{id}/keyArchive/{generation}`, and `chatDeviceKeyArchive` saves each device copy that the change renews. Members can read the archive and only the server writes it.

Web and Android compare the chat with the archive when they open it. If an earlier key that the member can still open is missing from the history, or the copy made for the member's first device no longer opens, the app calls `conversationRestoreChatKey`. The server starts a new key change, and the app completes it with every key it can open from the chat and the archive. A change that is already pending is completed the same way. Older apps see an ordinary pending change.

Any member can also write a well formed junk device copy. Apps check a device copy against the history bundle, or against the newest messages before the first change, and use the chat's own envelope instead when it fails.

Limits:

- A chat is repaired only when a current member opens it in an updated app that can still open an archived key: the member's first registered device, a browser with account recovery unlocked, or a device whose own earlier copy was archived. Android does not use account recovery for this.
- Nothing is restored if the junk was written before the archive trigger was deployed.
- A modified app can damage the chat again until that member is removed. Messages that it sent with a junk key stay unreadable.
- A new chat with no messages and no key change has nothing to check a device copy against.
- The archive only records key changes and device copy renewals. Other overwrites are left to the rules.

## Deployment

Within the existing coordinated release: Firestore rules first, then Functions including `conversationPrepareKeyChange`, `conversationRestoreChatKey`, both key archive triggers and the membership/media handlers, then Android and web together. Existing call-server changes from earlier phases retain their original deployment slot. No new index or secret is required for key changes. App Check must be configured for the new callable. An Android build from before the overwrite rules tries to rewrite every copy when it opens a chat. The rules refuse those batches, and the app then opens the chat with the key it already has. It cannot send copies to a new device in the same batch as an existing one, or refresh account-recovery copies; a current app does both. Do not loosen the rules for old builds. Do not roll an upgraded chat back to an old sender: it cannot send its missing/stale generation. No live enrollment script or migration was run; enrollment happens when a current client or its message worker opens/prepares a chat.

## Manual checks

Use synthetic accounts in a non-production environment. Start with older messages, enroll from one phone, reopen on another authorized phone/browser, remove/switch a Safe Contact while keeping a Chat Info friend, and repeat a consultation request. Check all earlier and later messages after two removals and a process restart. Try an offline queued text, voice recording and attachment across removal; it must wait for a fresh key and then retry once without duplicate messages. Recover an account on a new device while the change is pending. Check reactions, avatars and new calls after activation, simultaneous opens, permission changes, removed-device denial and an old sender. Confirm a device holding only the departed key cannot decrypt captured synthetic post-change ciphertext. Do not substitute this check for an active-call kick test, which remains pending.
