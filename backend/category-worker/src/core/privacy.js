// The privacy policy, served at /privacy so the app and the store listing have one public address for it.
export const PRIVACY_HTML = `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Mecres SMS Organizer - Privacy Policy</title>
<style>body{font:16px/1.6 system-ui,sans-serif;max-width:720px;margin:0 auto;padding:24px}h2{margin-top:28px}</style></head><body>
<h1>Mecres SMS Organizer: Privacy Policy</h1><p>Last updated 27 December 2026.</p>
<h2>Your messages stay on your phone</h2>
<p>The app reads your text and picture messages to show, sort and search them and to build reminders and spending summaries. This happens on your phone. Message text, contacts, phone numbers, account numbers and amounts are not sent to us. Sending a message goes through your mobile carrier.</p>
<h2>Shared spending categories</h2>
<p>If "Auto-sort your spends, with community help" is on, then when you choose a category for a payment the app sends only: the shop or payee name, the seller's payment ID if the text has one, the payment type (UPI, IMPS, NEFT, card or other) and the category. It never sends the amount, bank or account details, your phone number, message text or an identifier of you or your phone. Names and IDs containing five or more digits are not sent, and transfers are not shared. A payee can be a person, so their name can be sent if you categorize a payment to them as spending. The switch is off by default in the European Union, the European Economic Area and the United Kingdom, and on by default elsewhere. You can change it at any time in Settings, under Finance.</p>
<p>Our server, hosted by Cloudflare, keeps the contribution with a salted hash of your network (part of its address), used to count how many different networks agree. The address itself is not stored by us. A name is given to other users only when at least three networks agree. While the switch is on, the app also downloads the whole shared list.</p>
<h2>Crash reports and usage statistics</h2>
<p>With your consent where the law requires it, crash reports (Sentry) and usage events (PostHog) help us fix problems. Message content, names and numbers are removed. You can turn this off in Settings.</p>
<h2>Support and feedback</h2>
<p>What you type into Contact support or Feedback is sent to us so we can answer.</p>
<h2>Backups</h2>
<p>A backup is an encrypted file you save where you choose. We cannot read it and do not receive it.</p>
<h2>Sale of data and advertising</h2>
<p>We do not sell your data and the app shows no advertising.</p>
<h2>Your choices and contact</h2>
<p>Deleting the app removes what it stored on your phone, apart from messages in your phone's own message store. Shared categories carry nothing that identifies you, so they cannot be traced back for removal. To ask a question, use Help &amp; support in the app.</p>
</body></html>`;
