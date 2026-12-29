// The privacy policy, served at /privacy so the app and the store listing have one public address for it.
export const PRIVACY_HTML = `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Mecres SMS Organizer - Privacy Policy</title>
<style>body{font:16px/1.6 system-ui,sans-serif;max-width:720px;margin:0 auto;padding:24px}h2{margin-top:28px}pre{white-space:pre-wrap;background:#f4f2f8;padding:8px;border-radius:6px}</style></head><body>
<h1>Mecres SMS Organizer: Privacy Policy</h1><p>Last updated 29 December 2026. [Draft for legal review.]</p>
<h2>Your messages stay on your phone</h2>
<p>The app reads your text and picture messages to show, sort and search them and to build reminders and spending summaries. This happens on your phone. Message text, contacts, phone numbers, account numbers and amounts are not sent to us. Sending a message goes through your mobile carrier. The one exception is Contribute to community, below: it sends the <em>format</em> of a message, never the message.</p>
<h2>Contribute to community</h2>
<p>Contribute to community helps everyone sort messages and spends better. It has one switch, in Settings. While it is on, the app shares two kinds of correction and downloads what the community agreed on. Nothing is sent the moment you choose: your phone keeps a queue, and once every 24 hours, at a time of day it picked at random, it sends what is queued and downloads the community's updates. Until then you can take a choice back. While it is off, nothing is shared and nothing is downloaded: only people who contribute get the community's updates.</p>
<p>The switch is off until you turn it on in the European Union, the European Economic Area, the United Kingdom, Switzerland, South Korea, Turkey, Canada, the United Arab Emirates, Vietnam, Indonesia and China, and when the app cannot tell where you are. Elsewhere it is on, and the app tells you so when you first open it. You can change it at any time.</p>
<h3>1. Message categories</h3>
<p>When you move a message to another category (say from Promotions to Transactions), and the message came from a business sender (not a person, and not someone in your contacts), the app sends: the sender's business id, the message format, the old and new category, your country, your language and the app version. The message format is made on your phone: every value (amounts, dates, times, account and card digits, numbers, codes, links, UPI ids and email addresses) becomes a placeholder, and every word that is not a common message word (names, places, shop names, words in other scripts) becomes &lt;W&gt;.</p>
<p>Example. The message on your phone:</p>
<pre>Rs.1,250.00 debited from A/c XX4821 on 12-12-26 to VPA asha.rao@okaxis. Avl Bal Rs.5,000.50. Not you? Call 18001234567 - HDFC Bank</pre>
<p>What is sent:</p>
<pre>{"sender":"HDFCBK","template":"&lt;AMT&gt; debited from a/c &lt;ACCT&gt; on &lt;DATE&gt; to vpa &lt;UPI&gt;. avl bal &lt;AMT&gt;. not you? call &lt;NUM&gt; - hdfc bank","from":"promotions","to":"transactions","country":"IN","locale":"en","app":"2026.12.29"}</pre>
<p>Your name, the payee, the amount, the account digits, the UPI id and the phone number are not in it. (This example is made up.)</p>
<h3>2. Spending categories</h3>
<p>When you choose a category for a payment, the app sends the shop's name, the shop's payment id if it is a business id, the payment type (UPI, IMPS, NEFT, card or other) and the category. Payments to people are never shared: a UPI id that is not a business id is not sent, and neither is the payee's name. Names and ids with five or more digits are never sent, and transfers are never shared.</p>
<p>Example: <code>{"vendor":"blue tokai coffee","rail":"CARD","category":"food_dining"}</code> (made up).</p>
<h3>What goes with each upload, and what the server keeps</h3>
<p>Each upload also carries the version of this policy you agreed to and a random code made on your phone (sent as a one-way hash), so that you can see and delete what your phone shared. It carries nothing about you or your phone. Our server, hosted by Cloudflare, keeps each contribution with a salted hash of your network (part of its address), used only to count how many different networks agree, so that one network, or one phone, counts once. The address itself is not stored by us. Contributions are deleted after one year.</p>
<p>How the community decides. While fewer than 3 different networks have answered for a format or a shop, other contributors who get the same kind of message or pay the same shop may be asked "Which category is this?", without being shown anyone's answer. When 3 different networks agree, that category becomes everyone's starting category and nobody is asked again. If someone disagrees, contributors are shown how many chose each category and asked which is correct; when one category leads by 10, nobody is asked again. If several recent answers disagree with an agreed category, for example after a bank changes a message, it is asked about again. To know what to ask, the app downloads a list of the formats and shops that still need answers: in that list a shop appears only as a one-way hash of its name, never the name. The app asks at most 3 such questions a day, never about one-time codes or messages from people, and your own choice always stays as you set it on your phone.</p>
<h3>Seeing and deleting what you shared</h3>
<p>Settings, What I've shared lists every item exactly as it was sent (or is waiting to be sent), and can export it. Delete my shared data deletes everything your phone shared from our server and starts a new random code. Turning the switch off stops sharing at once and drops anything still waiting.</p>
<h2>Crash reports and usage statistics</h2>
<p>With your consent where the law requires it, crash reports (Sentry) and usage events (PostHog) help us fix problems. Message content, names and numbers are removed. You can turn this off in Settings.</p>
<h2>Support and feedback</h2>
<p>What you type into Contact support or Feedback is sent to us so we can answer.</p>
<h2>Backups</h2>
<p>A backup is an encrypted file you save where you choose. We cannot read it and do not receive it.</p>
<h2>Sale of data and advertising</h2>
<p>We do not sell your data and the app shows no advertising.</p>
<h2>Your choices and contact</h2>
<p>Deleting the app removes what it stored on your phone, apart from messages in your phone's own message store. Before deleting the app, use Delete my shared data if you want your contributions removed from our server too: after the app is gone the random code is gone with it, and we cannot tell which contributions were yours. Depending on where you live (for example under the GDPR, the UK GDPR, India\'s DPDP Act, Brazil\'s LGPD or California\'s CCPA) you may have rights to access, correct, delete or move your data and to withdraw consent; the app\'s settings do most of this, and for anything else use Help &amp; support in the app. [Controller details, grievance officer (India), EU/UK representative and complaint authorities to be added by counsel.]</p>
</body></html>`;
