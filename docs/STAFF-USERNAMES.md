# Staff and admin usernames

New staff and admin accounts must use a username that starts with `org_`. User and Safe Contact accounts can never
use it. The server enforces this, and public sign-up gives the same answer for every `org_` name, so it cannot be used
to find out which staff usernames exist. The prefix counts toward the 24-character limit.

Accounts created before this rule keep working. Public sign-up gives the same generic response for all unavailable
names outside the prefix, including retired names. Successful registration still shows that a name was available.

## Renaming existing accounts

Run this after the new functions are deployed. You need Google application default credentials for the project
(`gcloud auth application-default login`) with access to Authentication, Firestore and Storage.

In PowerShell, from the `functions` folder:

```powershell
$env:OLIVE_RENAME_PROJECT_ID = "your-project-id"
$env:OLIVE_RENAME_CONFIRM_PROJECT = "your-project-id"
npm run rename-staff-usernames                  # dry run, changes nothing
npm run rename-staff-usernames -- --apply       # makes the changes
```

In a Unix shell, set the same two variables with `export`.

The script has not been run yet. Try it on a test project with made-up accounts first.

Read the dry run first. Each line says which name the account gets and how that person signs in afterwards:

- **Accounts that sign in with a username only:** the new name works, and so does the old one. The password is the same.
- **Accounts that sign in with an email address:** the email and the new name work. The old name stops working, so
  tell these people their new name before you run it.

Demo and load-test accounts are skipped. A name that is too long or already taken is skipped with a message; choose
another with `old_name=org_new_name`:

```
npm run rename-staff-usernames -- --apply a_very_long_staff_name=org_short_name
```

Renamed people are signed out and sign in again. Do this at a quiet time, not while staff are answering emergencies.
If an account shows `FAILED`, fix the cause and run the same command again; it finishes where it stopped.

## Retiring the old names

Once everyone knows their new name, disable sign-in with the old name.

```
npm run rename-staff-usernames -- --retire-old-sign-in            # dry run
npm run rename-staff-usernames -- --retire-old-sign-in --apply
```

After this the old name **stops working** for sign-in. The new name and the same password work. The old name stays
reserved, so nobody else can register it.
