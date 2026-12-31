# Release safety checklist

All device/live checks below remain pending unless separately recorded. Automated local tests are not a production audit. Use disposable accounts and a confirmed test project; the main Android config is live and must not be used for tests.

## Original phone checks retained

1. Android encrypted calls between two phones: microphone, reconnects and groups. Web currently supports encrypted voice notes, not live calls; verify voice-note interoperability rather than claiming a web call test passed.
2. Remove/block a contact during live location, an active call and a running check-in. Repeat offline and retry. Active call disconnection remains an unresolved gap.
3. Block someone, try an old invite code, unblock and reconnect.
4. SOS with While using location, app closure and phone restart; repeat approximate-only permission and removal of the only Safe Contact. Check alert, position and PDF as separate outcomes.
5. Miss a check-in with one reachable and one unreachable person. Sent must never imply seen.
6. Wrong PIN attempts, clock changes and restart; try an SOS during the wait. Keep existing lockout timing.
7. PIN entry from all five covers; lock-screen text must remain neutral. Game-title hold must do nothing. The watch remains fitness only.
8. Delete a signed-in staff account and a test User; disable and demote staff. Only admins may resolve emergencies.
9. Old/new ticket messages: staff see numbers; open old history on a second phone. Independently check the documented staff-map name correlation.
10. Staff sign-in by username, contact email and login email.
11. Quick Exit over every dialog, TalkBack, large text and Arabic.

## Item 26 follow-up additions

12. Existing-chat enrollment from one phone, then another authorized phone/browser; old and new messages after two key changes, reconnect and process restart.
13. Add a friend through Chat Info; switch/remove a plan Safe Contact and repeat consultation. The friend stays and earlier messages remain readable. Departing devices lose server access and cannot decrypt synthetic post-change ciphertext with their retained key.
14. Keep an encrypted text, voice recording and attachment queued across removal. Wait for key activation, retry once without duplicates, and confirm the persisted message remains readable. Try a removal between preparation and server acceptance.
15. Account-keyset recovery on a replacement device while a change is pending and after activation. Verify the fresh account envelope and encrypted old-key history, not just the current device cache.
16. New reactions to old messages, avatars, and new call-key publication after a change; stale-generation writes must be refused. Old clients must update for an enrolled chat. An already-connected call still needs the separate kick/re-key fix.
17. No surviving original key: preserve ciphertext, block replacement rather than silently losing history, and give no claim of successful recovery.

## Copy, audio and retired coach

18. Review French, Spanish, Arabic and Simplified Chinese with native speakers. Check that SOS goes only to admins and PDFs disclose all saved non-deleted incidents, with English report text.
19. Tour/source/published pages: correct five covers, local trigger, contacts behavior, server-readable private notes, access-controlled location and platform limits. The 13 changed recordings listed in `presentation/AUDIO-RERECORD.md` use speech fallback until replaced; no stale clip is mapped to new text.
20. Confirm no coach UI, coaching/model endpoints, Stripe runtime dependency or billing endpoints remain in the released source. The owner explicitly removes the two old deployed functions and retires their unused external credentials/configuration; this repository change did not cancel subscriptions or touch live billing.

## Manual deployment order

1. Prepare Android Play Integrity/release SHA-256 and web reCAPTCHA/App Check with debug credentials for test builds. Set ORG_SIGN_IN_API_KEY appropriately; check Firebase email-enumeration protection. Give the call-server service account its required Firestore read access and keep optional dependencies installed. R2 secrets remain required for account deletion.
2. Deploy Firestore rules/indexes, then database and Storage rules. The key-generation rules precede upgraded clients.
3. Deploy Functions, including `conversationPrepareKeyChange`, membership removal/replacement handlers and generation-bound media publishing. Remove the retired `fitnessAiCoach` and `fitnessAiBilling` deployments explicitly. Preserve server authentication, role/session and ownership checks.
4. Deploy the call server with the earlier-phase membership/encryption checks.
5. Release web and Android together. After first current-client enrollment, old senders cannot send to that chat. Do not roll back to clients that lack encrypted history/generation support. Earlier-phase PIN/call/account-deletion/profile compatibility limits still apply.
6. Execute the pending synthetic-device and dedicated test-environment checks. Production REST membership and real App Check/push have not been verified here.

Items 25 and 27 remain plans. Do not change SMTP defaults or delete/block the old notes path until the owner supplies the required domain setup and recovery/retention/cutover decisions. The optional stored-trigger cleanup script is user-run only and was not run.
