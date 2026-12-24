# Manual checks on real phones (per release)

What the automated tests cannot prove. Run on Pixel, Samsung, Xiaomi/Redmi or Poco on HyperOS, OnePlus
(and one Huawei if available). Write the phone, Android version and result next to each line.

## Default SMS app
- [ ] Onboarding "Default SMS app" opens Android's role dialog; picking another app shows "can't work yet" with Try again.
- [ ] Nothing is read before the role is held (fresh install, decline the role, check no scan runs).
- [ ] Switching default to another app later shows the "Make default" banner and stops writes.
- [ ] Incoming SMS arrives through `SMS_DELIVER`, lands in the provider, shows in the list.
- [ ] Other apps' `smsto:` links and the dialer's "Respond via message" open this app.
- [ ] Blocked sender: message dropped; number blocked system-wide (`BlockedNumberContract`).

## Dual SIM, sending, MMS
- [ ] Send on SIM 1 and SIM 2; "Ask every time" asks; fixed SIM is used; removed SIM falls back to asking.
- [ ] Failed send retries 3 times, then "Not sent, tap to retry".
- [ ] Image MMS send and receive; group text shows as a group thread; carrier MMS size limit respected.

## OTP
- [ ] OTP pop-up within 1 s of arrival when "Display over other apps" is on and the phone is unlocked.
- [ ] Locked phone: no pop-up; lock screen shows "Code from <sender>" (default setting).
- [ ] Copy: keyboard clipboard preview hides the code (Android 13+); clip cleared after 60 s.
- [ ] Read aloud: digit by digit, in the app language, offline.
- [ ] Auto-delete at the chosen time; starred OTPs kept.
- [ ] Foreground service start from the receiver allowed on API 31+ (else heads-up fallback). Record which FGS type was used.

## Background rows
- [ ] Android 12+: battery row opens App info; after "Unrestricted", row turns Done on return.
- [ ] Android 10/11: battery row opens the optimisation list.
- [ ] Xiaomi/Redmi/Poco: Autostart and Home screen shortcuts rows show only there; both open the right MIUI/HyperOS screens; "Yes, it's on" marks them.
- [ ] Samsung: check the separate "Never sleeping apps" list.
- [ ] 24 hours after a reboot with the rows done, background jobs still ran (reminders, OTP cleanup, sync).

## On-device AI
- [ ] Gemini Nano available on a supported Pixel/Samsung; capability stored once.
- [ ] Gemma 3 270M pack downloads on Wi-Fi only; RAM threshold respected; record file size and RAM.
- [ ] No network call carries message content (network test + proxy capture).

## Security and privacy
- [ ] App lock after more than 1 minute in the background and on cold start; Finance lock separate.
- [ ] Locked screen hidden in recents (`FLAG_SECURE` on the lock screen only).
- [ ] EU/UK SIM: consent card appears before any Sentry/PostHog traffic; elsewhere sharing starts on.
- [ ] Sentry and PostHog dashboards show no IP, no message text, no numbers.
- [ ] Drive backup off by default; round trip restores messages and finance on a fresh phone; wrong passphrase fails cleanly.

## Languages and layout
- [ ] Per-app language appears in Android 13+ settings; Arabic, Urdu, Persian and Hebrew flip to right to left.
- [ ] Hebrew (`iw`), Indonesian (`in`) and Filipino (`fil`, also a phone set to `tl`) resolve on API 29 to 36.
- [ ] Largest font size: no clipped text on the main screens.

## Added by the review (19 Dec 2026)
- [ ] First start shows Welcome, then Permissions; declining the SMS role shows "can't work yet"; Try again re-opens the role dialog.
- [ ] Rotate on every onboarding step: the step stays.
- [ ] A redelivered SMS (airplane mode on/off during delivery) shows once.
- [ ] Clear app storage but keep the Keystore (or restore a damaged `db.key`): the app reports the key problem instead of crashing on every start.
- [ ] Tablet and foldable in landscape: no text under the status bar, camera cutout or navigation bar.

## Offline (review 21 Dec 2026; run once the workers are built)
- [ ] Airplane mode on, receive and read messages, open every tab: no freeze, no crash, no "not responding".
- [ ] Joint account: add a joint transaction in airplane mode, kill the app, restart the phone, turn the network on: the partner sees it once, within about 15 minutes (Doze may stretch this).
- [ ] Joint account: partner phone offline for a day, then online: every transaction arrives once.
- [ ] Set the phone's clock 20 minutes wrong by hand, then sync: it still works.
- [ ] Hotel or airport Wi-Fi before signing in to it: sync and backup wait, nothing is shown as failed for good; after signing in to the Wi-Fi they finish.
- [ ] Drive backup: start a large backup, turn Wi-Fi off half-way, kill the app, turn Wi-Fi on: the backup finishes without starting from zero (check upload size in Drive's storage), and restoring it works.
- [ ] Gemma pack: start the download on Wi-Fi, turn Wi-Fi off half-way, back on later: it continues; sorting works the whole time.
- [ ] Crash the app (debug build) in airplane mode, reconnect: the crash appears in Sentry with no message text or numbers. Switch sharing off before reconnecting: it never appears.

## Picture and group messages (needs a real SIM; the emulator has no carrier server)

- Receive a photo, and a group message from an iPhone and from Google Messages; replies stay in one conversation.
- Send a photo, and a group message; check the other phones receive them.
- Turn mobile data off, send, then tap "Not sent" to retry.
- Dual SIM and roaming: the right SIM is used; no automatic download while roaming.
