# Google Play: SMS permissions declaration and Data safety (draft, 29 Dec 2026)

Play only lets an app read SMS if it is the user's **default SMS handler** and SMS is its core function. Getting this
wrong blocks the launch, so these are the steps and the answers to check before submitting. Not legal advice; check
the current Play policy text on the day of submission.

## Permissions declaration form (Play Console > App content > Sensitive permissions)

- [ ] Core use: **Default SMS handler** (the only exception the app needs). Not "SMS-based money management": Finance
      and reminders are features of an SMS app, not the reason it reads texts.
- [ ] The app asks to be the default SMS app at first launch (RoleManager) and does not read SMS without the role
      (onboarding already does this).
- [ ] Permissions declared: READ_SMS, RECEIVE_SMS, SEND_SMS, RECEIVE_MMS, RECEIVE_WAP_PUSH (all used by a default
      SMS app). No READ_CALL_LOG, no PROCESS_OUTGOING_CALLS. No notification-listener access (dropped on 19 Dec).
- [ ] Demo video (under 90 s): install, accept the default SMS role, receive and send a text, filters, OTP copy,
      change a category, and Settings > Contribute to community > What I've shared.
- [ ] Description: say that it replaces the phone's messaging app.
- [ ] Prominent disclosure (in-app, before collection): the community onboarding screens and the switch. Play wants
      disclosure before data that leaves the device; the masked format leaves the device, so keep those screens.

## Exact alarms and restart (scheduled send, 30 Dec 2026)

Scheduled send needs the alarm to fire at the minute the user picked, so the app declares
`SCHEDULE_EXACT_ALARM` and `RECEIVE_BOOT_COMPLETED`.

- [ ] `SCHEDULE_EXACT_ALARM`, not `USE_EXACT_ALARM`. Play allows `USE_EXACT_ALARM` only for apps whose core function is
      an alarm clock, a timer or a calendar, and asks for a declaration; an SMS app is none of these. On Android 14+
      `SCHEDULE_EXACT_ALARM` starts off for new installs: the app asks once, the first time the user schedules a text,
      with a dialog that explains why and opens "Alarms and reminders" for the app (owner decision, 30 Dec 2026).
      Refusing changes nothing else: texts still go, with an inexact alarm, and the app says they can be a few minutes
      late. Check the Play exact-alarm policy text on the day of submission; it has changed before.
- [ ] Not asked: battery-optimisation exemption (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`), which Play restricts. The
      optional onboarding rows (unrestricted battery, Xiaomi Autostart) open the settings pages instead.
- [ ] `RECEIVE_BOOT_COMPLETED`: Android clears alarms at restart; the app sets the next one again (also after a clock
      or time-zone change, an app update, and when "Alarms and reminders" is turned on or off). Nothing else runs.
- [ ] Demo video: add scheduling a text, the "Alarms and reminders" dialog and the Scheduled messages screen.
- [ ] Data safety: no change. Scheduled texts stay on the phone (encrypted file, never backed up, never sent anywhere)
      until they go as ordinary texts. The three new analytics events carry only how the time was picked, one or several
      people, on time or late, and why a text did not go; never the time, text or numbers.

## Data safety form (draft answers)

| Question | Answer | Why |
|---|---|---|
| Collects or shares user data? | Yes | Community contributions, crash reports, usage events |
| Encrypted in transit? | Yes | HTTPS only, no redirects followed |
| Users can request deletion? | Yes | "Delete my shared data" in Settings; support for anything else |
| SMS or MMS: collected? | **Yes, optional**: "other in-app messages" is not it; declare **SMS or MMS** collected, optional, for app functionality, not shared with third parties beyond the processor (Cloudflare) | A masked format is derived from message content. Ask the lawyer whether a masked template still counts; declaring it is the safe answer |
| Financial info: purchase history | Yes, optional | Shop name + category of a payment the user tags |
| App activity: app interactions | Yes, optional | PostHog usage events (consent as already built) |
| App info and performance: crash logs, diagnostics | Yes, optional | Sentry |
| Device or other IDs | Yes, optional | The hash of the random contributor code |
| Location, contacts, personal info, photos | No | Region comes from the SIM country on the phone and is sent only as a country code: declare **Approximate location: No** but confirm with the lawyer that a country code does not count |
| Shared with third parties? | No (processors don't count as sharing) | Cloudflare, Sentry, PostHog are service providers |
| Data sold? | No | |

## Before release

- [ ] Privacy policy URL in the store listing points to the lawyer-approved page that includes the community section
      (worker's `/privacy` and `mecres.com/privacy-sms-organizer`).
- [ ] Generate the community signing key (`backend/category-worker/scripts/make-signing-key.js`), set the worker
      secret and the app's `mecresSmsCommunityPublicKey`; without it the app ignores all community updates.
- [ ] Play Integrity project number (still unset) if the server should accept only real installs.
