# Item 25 — neutral email domain plan

Status: plan only. No DNS, mailbox, environment, secret, SMTP default, Firebase Auth template or live project has been changed. The neutral domain and mailbox have not been supplied. Do not use the existing Olive Branch domain as the report destination for the new domain's DMARC reports.

## Verified current behavior

`functions/src/emailService.js` defaults SMTP to Hostinger (`smtp.hostinger.com`, port 465), with `SMTP_USER=donotreply@yourolivebranch.ca` and `EMAIL_FROM=Olive Branch <donotreply@yourolivebranch.ca>`. `functions/.env.example` contains those defaults. User email templates choose one of the five cover names and neutral content without private-workspace links. Their actual sender address still identifies Olive Branch. Safe Contact emails currently retain their detailed Olive Branch wording. Changing only the display name cannot conceal the sender address or headers. Existing delivered messages cannot be recalled.

## Owner preparation

1. Choose and register a dull, unrelated domain with private registration. Supply the domain and mailbox address, not its password in chat.
2. Create the new mailbox and a unique password. Configure MX, exactly one SPF record, DKIM and DMARC. Start DMARC at `p=none`, inspect delivery reports, then progress to quarantine and reject. Send reports to a neutral destination, not the Olive Branch domain.
3. Serve a harmless site under its own valid certificate. It must not redirect to, name, or link Olive Branch. Set a neutral reply-handling rule.
4. Decide whether Safe Contact notices move to neutral wording too. Recommended: move them as well, while preserving explicit consent and security notices. This remains an owner decision.
5. Check Firebase Authentication email templates separately; changing the Functions sender does not change those templates.

## Code change after preparation

Update `SMTP_USER`, `EMAIL_FROM`, their defaults in `emailService.js`, and `.env.example` to the supplied neutral mailbox. The owner sets `SMTP_PASS` through the existing secret mechanism; never place it in source, a test log or chat. Keep consent, essential security alerts, idempotency and recipient checks unchanged. Use only a stub SMTP transport in automated tests, checking the actual sender address, subject, HTML/text content, cover names and absence of revealing links for every applicable role.

## Validation and rollout

Prepare changes in the isolated clone. Test all five User cover templates and whichever Safe Contact policy the owner selects, using synthetic recipients. The owner verifies raw headers, reply behavior, SPF/DKIM/DMARC alignment and Firebase Auth templates in a separate test setup, then authorizes manual rollout of the affected email Functions. No automatic or live test email is authorized by this plan. Record the sender's remaining exposure: messages already delivered, mailbox notifications and any identifying DNS/history/website traces. Older clients do not choose the SMTP sender; their server-generated emails adopt the new address after deployment.

Pending inputs: neutral domain, mailbox address, completion of DNS/site/reply preparation, Safe Contact wording decision, and the owner's Auth-template check. The mailbox password stays out of chat.
