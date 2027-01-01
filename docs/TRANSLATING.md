# Translating Mecres SMS Organizer

## The app

Mecres SMS Organizer is a free, ad-free Android app that replaces the phone's default SMS (text message) app. It
sorts texts into Personal, Transactions, Promotions, OTP (one-time codes), Services, Government, Groups and Scam;
shows OTPs with a one-tap Copy and an optional pop-up over other apps; warns about scam texts and blocks their
links; builds Reminders (bills, train and flight bookings) and a Finance tab (bank balances, card limits, recent
transactions, budgets, spending categories) from bank texts; can link a joint account with a partner; schedules
texts; backs up to an encrypted file; and has an optional "community" feature that shares only message
*formats* (templates with the personal parts removed), never the messages. It has Help and support (support
ticket, feedback), Settings, onboarding screens and permission explanations. Audience: ordinary people of all
ages, not engineers. Many users are in India, but the app is used worldwide.

## The owner's rule (most important)

NO literal, word-for-word translation. Write what a native speaker in that region naturally says in day-to-day
conversation and expects to read in a good phone app today. Short, clear, friendly, everyday words. If people
there normally use the English loanword ("OTP", "SMS", "app", "Wi-Fi", "UPI", "backup", "SIM"), use it; do not
invent purist or bookish words nobody says. Follow regional conventions (Latin American vs Spain Spanish,
European vs Brazilian Portuguese, Canadian vs France French, British English spelling for en-GB).

## Register

Talk to the user the way good phone apps in that language do: German du, French vous (Canada: vous), Italian tu,
Dutch je, Spanish tú (Latin America: tú, not vos/usted), Portuguese você (Portugal: tu or neutral impersonal
forms as Portuguese apps do), Polish ty, Czech/Slovak ty, Russian/Ukrainian/Belarusian вы/ви/вы, Nordic du/du/
du/sinä. Asian, African and Indian languages: the usual polite everyday form (for example Hindi आप). Keep "you"
and first-person strings gender-neutral in languages that mark gender (reword if needed).

## Phone and platform words

Use the names Android and the phone makers show in that language for system things: Settings, App info,
notifications, Battery, Unrestricted (battery use), default SMS app, Display over other apps, Alarms and
reminders, screen lock, fingerprint, Autostart (Xiaomi/Redmi/Poco), home screen shortcuts, Google account,
Google Drive. If you are not sure what the phone shows, use the plain everyday words and note it in your report.

## Format rules (Weblate's checks and the tests in `core/l10n` enforce them)

- In Weblate you write plain text; it escapes apostrophes and quotes for Android. If you edit the XML files by hand,
  write `\'` and `\"`, and `&amp;` `&lt;` `&gt;`.
- Placeholders `%1$s`, `%2$d`, `%1$d` ... must all stay exactly as written (you may move them). Never translate
  or change them. A literal percent sign is written `%%` only if the English has `%%`.
- `\n` (backslash n, two characters) is a line break: keep the same number as the English.
- Plurals: give exactly the forms your language needs (the checker names them, for example one/few/many/other
  for Russian, only other for Japanese). Each form keeps `%1$d`; the "one", "two" and "zero" forms may write the
  number as a word instead.
- Keep brand and product names as they are: Mecres, Mecres SMS Organizer, Mecres Support, Android, Google,
  Google Drive, Gemini, Xiaomi, Redmi, Poco, Samsung, Sentry, PostHog, UPI, WhatsApp, Jio, Airtel. Keep message
  sender IDs and examples (HDFCBK, VM-HDFCBK, XX1234) as they are. Keep "OTP" and "SMS" where people locally say
  them (most countries do); otherwise use the everyday local word for one-time code / text message.
- Example words: where a note says to replace an example (like "Amma" in the search hint), use a natural local
  equivalent (a word for Mum/Mom people would search for).
- Items marked `"short": true` are buttons, tabs, chips, titles or menu items: keep them about as short as the
  English. Keys ending `_short` are the shorter fallback of another string: make them really short. Filter
  chips are one or two short words.
- Approved wording (notes say so) must keep its full meaning: do not drop any part.
- Privacy, consent and data-sharing text: translate faithfully and completely in plain language; do not soften
  or drop anything.
- Use one consistent term per concept across all strings (message, text, OTP, transaction, reminder, budget,
  category, backup, community, scam, sender).
- The comments in `app/sms/src/main/res/values/*.xml` (shown in Weblate as the source string's explanation) are
  hints from the developers. A comment can describe a group of strings or only the string right after it.
- The legal tab (`strings_legal.xml`) stays in English on purpose until a lawyer approves the text; it is not in
  Weblate.
