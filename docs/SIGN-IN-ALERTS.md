# Server-side sign-in alerts

The app reports its own sign-ins (`recordDeviceSignIn`), so a modified app could stay silent. With Identity Platform, Firebase tells the server about each password sign-in, and the server warns the User about one that no known device accounts for.

## How it works

1. `signInAlertBeforeSignIn` (a blocking function) queues a record in `signInChecks` and returns. It stores the account ID and time only. It never refuses or changes a sign-in.
2. The app has 5 minutes to report the sign-in from a device that is already on record. Current apps do this on every new sign-in, including when they only confirm the password.
3. `signInAlertSweep` runs every minute and sends the usual neutral sign-in notice for what is left, at most one per account per hour.

Staff, admin, Safe Contact, guest (anonymous), custom-token sign-ins and accounts under 10 minutes old are ignored.

## Turning it on (project `olive-21239`)

1. Release the updated web app and Android app first. Older apps do not report password confirmations, so they can cause a needless warning.
2. In the [Firebase console](https://console.firebase.google.com/project/olive-21239/authentication/settings), open **Authentication**, then **Settings**, and choose **Upgrade** to Firebase Authentication with Identity Platform. The project needs the Blaze plan. Check the current Identity Platform pricing before accepting.
3. Add this line to `functions/.env.olive-21239`:

       SIGN_IN_BLOCKING_FUNCTION=on

4. Deploy: `firebase deploy --only functions --project olive-21239`
5. Check **Authentication > Settings > Blocking functions**: "Before sign in" should list `signInAlertBeforeSignIn`. The deploy registers it. If it is not selected, choose it and save.
6. Test with a made-up account that is more than 10 minutes old and has a real test inbox. Sign in from a known app (no email), then sign in without the app reporting it, for example with the Identity Toolkit REST API (email arrives after 5 to 6 minutes).

Without the line in step 3 neither function is deployed, so a project without Identity Platform deploys as before.

## Risk and turning it off

Identity Platform refuses a sign-in when a blocking function fails to answer within 7 seconds. The code gives up after 2 seconds and catches every error, but it cannot cover an outage of Cloud Functions or a very slow cold start. If sign-ins fail, open **Authentication > Settings > Blocking functions**, set "Before sign in" to **None** and save. This takes effect without a deploy.

To remove it for good, also delete the line from the `.env` file and run `firebase functions:delete signInAlertBeforeSignIn signInAlertSweep --region northamerica-northeast1 --project olive-21239`.

## Limits

- A known device that cannot reach the server within 5 minutes of signing in causes a warning.
- The warning follows the existing email rules: no consent or no email address means no email.
