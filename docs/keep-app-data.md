# Keep app data when uninstalling (29 Dec 2026)

Arif asked that users can keep the app's data when they uninstall. Checklist: REQUESTS.md K-01 to K-09.

## What the app does

- `android:hasFragileUserData="true"` in the manifest. On Android 10 and later the system uninstall dialog then shows a
  **Keep app data** box (off by default). Some uninstall routes (a store, or a phone maker's own uninstall screen) may not
  show it, so Settings > Backup also tells users to keep a backup file.
- Kept data stays on the phone. Android's own (Google) backup is separate and carries only the user's choices, never
  the database or its key (docs/auto-backup.md). If Android also restores that backup at reinstall, it is merged and
  what is on the phone wins.
- What is kept: the encrypted app database (reminders, Finance accounts, transactions, budgets, categories, message
  index), the wrapped database key, settings and preferences. Text and picture messages live in Android's own message
  store and were never deleted by uninstalling.

## Does the database key survive? (checked in Android's source)

The database is SQLCipher. Its 32-byte key is wrapped by an AES-GCM Android Keystore key and stored in
`noBackupFilesDir/db.key`. Keystore keys belong to the app's user id, so the question is whether Android clears them.

Checked in `frameworks/base` (android10, 11, 12, 13, 14 release branches and main):

- A normal uninstall with **Keep app data** sets `DELETE_KEEP_DATA`. Android keeps the package's record and its app id,
  and the Keystore is cleared only when an app id is removed (`removePackageDataLIF`: `removedAppId` stays -1 with
  `DELETE_KEEP_DATA`). So the wrapping key, `db.key` and `sms.db` all come back and the reinstall opens the old data.
- **Exception, Android 11 to 14:** if the app is still installed for another user or a work profile, the uninstall goes
  through `clearPackageStateForUserLIF`, which keeps the files but clears that user's Keystore. The database then cannot
  be opened. Android 15 and later (main) skip the Keystore there too.
- Android refuses to install an **older** version over kept data (`INSTALL_FAILED_VERSION_DOWNGRADE`) unless the app is
  debuggable.

The key is never written in plain text and no new key is ever made over existing data (`DatabaseKey.plan`).

## Reinstall

- **Schema:** Room migrations run as on any update; destructive migration stays forbidden. If a migration is missing or
  the schema does not match, the app shows the recovery choices instead of a Try again that can never work.
- **Unreadable data** (Keystore cleared, damaged file, missing migration): the Reminders and Finance tabs say so and offer
  *Rebuild from messages* or *Start fresh and restore a backup* (wipes only the app database, rebuilds from messages,
  then opens Settings > Backup to pick the backup file). Messages are not touched.
- **Permissions:** Android takes back the default-SMS role and every permission at uninstall. A reinstall with kept data
  goes straight to the permissions step (no second welcome screen).
- **Community sharing (PR 12):** the contributor secret is in the app's preferences, so it is kept with the data. The
  reinstall stays linked to the user's earlier contributions, and *What I've shared* and deleting shared data keep
  working. Users who untick Keep app data get a new, unlinked secret.

## Checking on a real phone (CI cannot uninstall an app)

1. Install the build, finish onboarding, add a reminder, a budget and a category choice.
2. Settings > Apps > Mecres SMS Organizer > Uninstall: the dialog shows **Keep app data**. Tick it, uninstall.
   (`adb uninstall -k com.mecres.smsorganizer` does the same from a computer.)
3. Reinstall the same or a newer build. Expected: the permissions step, then the reminder, budget and category are back.
4. Repeat without ticking the box: the app starts at the welcome screen with nothing kept.
5. Optional: on Android 11 to 14 with a work profile that also has the app, uninstall from one profile with the box
   ticked and reinstall: expected the recovery choices, and restoring a backup file works.
