# Olive Branch

Olive Branch helps people experiencing domestic violence make a personal safety plan and stay in touch with people they trust. It works on Android 9 and newer, with a [web portal](https://yourolivebranch.ca/) and a Wear OS companion.

> **If you’re in immediate danger, call your local emergency number.** Olive Branch is a project for educational use. It cannot dispatch help and has not been independently audited for security.

## What you can do

- **Make a plan.** Write down a first choice and a backup for where to go, what to take and who to contact. Update your checklists as circumstances change.
- **Choose who can help.** Invite someone you trust as a Safe Contact. You decide which Safe Contacts can see your plan and can revoke access later. Staff and administrators assigned to your consultation can open it, an administrator can read it during an emergency by giving a reason, and the app lists each time they did.
- **Stay in touch.** Send a message or share your location with a trusted contact. Messages and live location updates depend on a network connection.

## Before you open the app

The Android app can look like Olive Fitness (the default), Daily Digest, Zen, Park Out or Morning Puzzles. A PIN or your device lock protects the private workspace. **Quick Exit** returns you to the cover screen. It does not erase your browsing history or hide every trace of activity.

If someone else monitors your device, consider using a device they cannot access before opening the [guided tour](https://yourolivebranch.ca/tour/).

## Privacy and platform limits

An SOS alerts administrators only. It never calls emergency services and does not mean help is coming. Emergency PDFs include all saved, non-deleted incidents.

Android is available in English, French, Spanish, Arabic and Simplified Chinese. Web, watch, emails and emergency PDF text are English only. The watch is fitness only and cannot send an SOS. A home screen widget is planned. Staff and Admins share the Olive Tree name and icon; it is not a cover.

The trigger word is checked and kept only on the phone; a new phone asks for it again. Contacts and Safe Contacts are one page, and saving a person does not connect or alert them. Only Users open regular support tickets; Users and Safe Contacts can request staff from a chat. Safe Contacts view shared User locations on Android, not web.

Document text is processed on the phone and stored encrypted. Messages, shared note copies, files and calls are encrypted end to end, but the main cloud copy of private notes and incidents remains readable by the server until Item 27 is built. Location and safety-plan cloud data are access-controlled, not end-to-end encrypted. Servers still see who called, when and for how long. Firebase Authentication receives the sign-in password. Android backup is off and there is no general data export; both are deliberate privacy choices.

See [verified safety behavior and deployment limits](docs/SAFETY-IMPLEMENTATION.md).
