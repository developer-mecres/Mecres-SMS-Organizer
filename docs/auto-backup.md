# Google (Android) backup of the user's choices (29 Dec 2026)

Arif asked for Android's own backup, on by default, of what the user typed or chose, with the community contributor
code included ("Add it, with code"). Checklist: REQUESTS.md G-01 to G-12.

## Why not back up the database

The app database is SQLCipher. Its key is wrapped by an Android Keystore key that never leaves the phone, so a copy of
the database restored on another phone could never be opened. Instead the app writes a small record of the user's own
choices, and only that goes into the backup.

## What is in the record (`UserData`, JSON, version 1)

| In | Out (and why) |
|---|---|
| Settings: theme, density, default filter, voice speed, OTP auto-delete, lock screen previews, app lock, Finance lock, ask for a category, show balance | SIM choice (`sim`): a subscription id, different on another phone |
| Sort order of each transaction list | Sharing switch (`share_categories`): a consent, asked again on the new phone |
| Sender categories the user chose | Telemetry consent and onboarding: asked again |
| Shop category choices | Messages, transactions, balances read from texts: read again from the texts |
| Budgets and limits | Joint-account pairing and its keys: both phones pair again |
| Reminders, with Paid/Done | The database, its key, telemetry queues, support tickets (all in places the rules never include) |
| Stars and reactions, as one-way `MessageKey`s (128 bits of SHA-256 over sender, time and text; neither can be read back) | Stars on picture messages: no key that is the same on both phones |
| Community contributor code (`community_id.xml`, PR 12) | Manual balances, retirement entries, UPI tags: no screen to enter them yet, so nothing to back up |

Sizes measured in `UserDataCodecTest`: a typical user is a few KiB; a heavy user (2,000 senders, 5,000 shops, 10,000
reminders, 20,000 stars, 5,000 reactions) stays under 5 MB. Android allows 25 MB; the app refuses records over 8 MB.

## How it runs

- **Backup** (`UserDataBackupAgent`, `AutoBackup.runBackup`): when Android starts a backup, the agent builds the record,
  writes it to `files/auto_backup/user_data.json`, lets Android copy what the rules name, then deletes it. There is no
  lasting plain copy next to the encrypted database. If the record cannot be built (a passing database error, a
  timeout) or is too large, the backup fails and Android keeps the previous one rather than an empty one.
- **Rules**: Android 12+ `res/xml/data_extraction_rules.xml` (cloud backup only with `disableIfNoEncryptionCapabilities`,
  that is end-to-end encrypted with the screen lock; device-to-device transfer too). Android 10 and 11
  `res/xml/backup_rules.xml` with `requireFlags="clientSideEncryption"`. Both include only `auto_backup/` and
  `community_id.xml`. With no screen lock, nothing is backed up.
- **Switch**: Settings > Backup, "Back up my choices with Google", on by default. Off: the agent backs up nothing, so the
  next backup is empty. The choice itself is never restored onto another phone.
- **Restore** (`MecresSmsApplication`): Android puts the record back before the app first runs. Settings and sender
  choices are applied before Hilt builds the stores that read them; then shop choices, budgets and reminders are added
  to a new database, the texts are read again, and the record is deleted. A choice already on the phone wins; importing
  twice adds nothing; several starts at once restore once. Stars and reactions whose texts are not back yet (the phone's
  own message restore may still be running) wait in `no_backup/auto_backup_pending.json` and are retried at each start
  for up to 30 days. A damaged record, or one from a newer app version, is dropped.
- A record left by a backup that was cut short is this phone's own data, so reading it back is a harmless merge.

## Community contributor code

The code is kept in `community_id.xml` (PR 12) and restored as is. A restored phone stays linked to the user's past
contributions, so "What I've shared" and "Delete my shared data" keep working there. If the old phone is still in use,
both phones share one code and the server counts them as one contributor (one vote per contributor and network).
"Delete my shared data" still makes a new code. Consent is not restored: the new phone asks again, and nothing is sent
before that.

**For PR 12's `docs/COMPLIANCE.md`, add a row:** Random device secret: also in the user's own Android backup (Google
account), end-to-end encrypted with the screen lock (Android 9+); restored to a new phone; never readable by Mecres.

## Privacy texts that need a decision

- Welcome card `onb_card_phone_body`: "Your messages, name, phone number, financial data and OTPs never leave your
  phone." With this backup on, budgets, reminder amounts and shop choices go to the user's own Google backup. The card
  needs new wording (and its 35 translations) or those items need to leave the backup.
- Privacy policy (`strings_legal.xml`, section 4) does not mention Android's backup: lawyer to add it.

## Checking on a real phone

1. Use the app: settings, a sender category, a shop category, a budget, a reminder marked Paid, a star.
2. `adb shell bmgr backupnow com.mecres.smsorganizer` (needs a screen lock and backup on in Android settings).
3. Uninstall without keeping data, reinstall, or move to a new phone with Google's restore.
   `adb shell bmgr restore <token> com.mecres.smsorganizer` restores on the same phone.
4. Expected: the choices are back, the reminder shows Paid, the star is on the same text once the texts are back, the
   SIM choice is Ask every time, the sharing switch asks again.
5. With Settings > Backup switch off, repeat step 2: a restore brings nothing back.
