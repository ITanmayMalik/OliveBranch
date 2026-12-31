# Remaining safety gaps — proposed fixes

Status: proposals only. These are not implemented or deployment claims. The user has authorized planning these gaps; decisions about location identity and the other reserved policies remain with the user.

## a. Staff map identities can correlate with numbered tickets

Current location sharing allows the staff map to show a name, which can identify a numbered ticket when location is available under consent or an open SOS. The current owner policy explicitly allows staff to see names, so do not silently change it. Proposed option: a separate staff-facing map projection with stable aliases and only the fields needed for that role, while admins retain the identity needed for their assigned emergency workflow. Enforce the selected read policy on the server; cosmetic hiding alone is insufficient if staff can fetch the name elsewhere. Test consent withdrawal, open/resolved SOS, staff removal and alias consistency. Never tighten the SOS write or delay the alert as a workaround. Owner decision: which staff may see real names, if any?

## b–c. Unsend and sharing grants

Files and voice notes sent in a chat are now recorded per message by the server (`functions/src/chatShareGrants.js`). Unsending takes back the access that message created, including from people who have left, for every app version (`functions/src/chatUnsend.js`). Access from a direct share, a safety plan or another message stays.

Still open:

- Notes and incident reports are shared by the phone writing their keys, not by the message, so the server cannot tell which message gave access. Unsending on the web does not remove it, and Android removes it only from people still in the chat.
- Files attached to a shared note keep their access when a message is unsent, because the note still needs them.
- Files sent before this record existed keep their access on the web, because its source is unknown.
- Android still removes a file that has no record from everyone in the chat when unsending, including people who also had it from a direct share. It keeps it for people another recorded message gives it to.
- Installed apps that do not say why they share: a share with one person within five minutes of sending them that file in chat counts as part of the message, as does a share with one person who is in a chat where the file was sent. An older app sharing a note cannot keep its attachment through an unsend.
- Older Android apps still remove the file for everyone in the chat when unsending, even if another message gives it. Early uploads without encrypted storage do the same in every Android version.

Already downloaded plaintext or keys cannot be recalled.

## d. Cut a removed member off from an active call

The new chat-key generations protect future chat ciphertext and new call-key publication, but do not erase an existing call's media key or force an already-connected participant out. `website/voip-library/src/livekit.js` currently defaults room tokens to one hour. Proposed fix: recheck authoritative chat membership for every token and refresh, issue short-lived tokens with a refresh flow, and use LiveKit's established server API to remove a departed identity promptly from the active room. Deliver membership-change events through an authenticated, retryable server path; include staff disable/deletion and blocks where policy removes membership. Deny new tokens immediately even if a kick must retry. Re-key the remaining call after confirmed membership changes; test reconnects and competing kicks. No new cryptographic algorithm is needed. Test with local LiveKit/service stubs first, then two test phones in a test environment. A shorter token alone does not disconnect an existing participant.

## e. Production-shaped Firestore REST interoperability

The call server's production REST membership reads were checked with a local stub, not a real test-project permission boundary. Prepare a dedicated staging project and synthetic accounts, grant only the necessary Firestore read permission to the call server service account, and check allowed-member, nonmember, removed/disabled account, expired token, missing permission and malformed response cases. Verify server-selected caller names without logging tokens or credentials. The owner must supply/confirm a non-production environment first; do not use the live project or substitute an actual user's conversation. No live REST check was run here.

## f. Remaining App Check coverage

Source currently lacks enforced App Check on `restoreOrganizationLoginAlias`, `conversationAddParticipant`, `conversationRemoveParticipant`, `conversationLeave`, `accountDevices`, `accountDeviceConfirm`, `accountDeviceRemove`, `createPublicAccount`, `syncAccountSummary`, and `recordDeviceSignIn`. Proposed change: enforce it using the same callable configuration already used by related protected functions, without weakening authentication, role, session, ownership or rate-limit checks. Check Android Play Integrity/release signing and web reCAPTCHA configuration first; tests use mocks/emulator debug credentials only. Test missing/invalid/valid attestations and each existing authorization path. This can refuse old or misconfigured clients; the owner has said there are no legacy app users. The new `conversationPrepareKeyChange` callable already enforces App Check; it does not fix these other endpoints.

## g. Username occupancy at account creation

`createPublicAccount` still distinguishes a taken username. Proposed change: remove any separate availability oracle, use a generic failure for invalid/unavailable account creation, apply bounded abuse controls (attestation, server-enforced throttling and sign-up limits), and avoid divergent error details or diagnostic logs exposed to callers. Coordinate the response with both client sign-up flows. Registration succeeding versus failing can itself reveal availability, so this reduces probing rather than promising that username enumeration is impossible. Test response shape and rate limits with synthetic names, including retries, Unicode/normalization, concurrent sign-ups and legitimate correction of a typo. The owner must choose the usability/rate-limit tradeoff; no account-creation policy was changed here.

## Decisions kept unchanged

Last known locations remain until removed, with no time limit. Always-on sharing has no reminder. Only admins resolve emergencies. SOS reboot tracking, check-in deletion behavior, replacement staff history access, ticket caps, map names, approximate SOS position, Home location suggestions, partial check-in reachability notices, evidence/removal warnings, neutral removal notices, staff re-enablement, reachability rate limits and the older reserved questions are not silently decided by these proposals.
