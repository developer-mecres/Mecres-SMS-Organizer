# Privacy compliance: community sharing (29 Dec 2026)

Not legal advice. This maps what the app now does to each law Arif asked about, and lists what only a lawyer or
Mecres itself can do. Every row marked **Lawyer** must be signed off before release.

## What leaves the phone

| Data | When | Kept on server |
|---|---|---|
| Message format (masked on the phone), business sender id, old and new category, country, language, app version | User moves a message from a business sender (not a person, not a contact) and Contribute to community is on | 1 year, with salted network hash, consent version and device hash |
| Shop name, shop's business payment id, payment type, spending category | User tags a payment (never a transfer, never a person's UPI id) and the switch is on | 1 year, same |
| Random device secret | Only in "see what I shared" and "Delete my shared data" requests | Never stored; only its SHA-256 is |
| Download of community lists | Once every 24 hours with the queued uploads, at a time each phone picks at random, only while the switch is on | Nothing about the phone |

Masking is an allow list (`sms/parse/.../community/TemplateMasker.kt`): only common message words stay; every name,
place, shop, word in another script and every value becomes a placeholder. The server re-checks every template
(`backend/category-worker/src/core/rules.js`) and refuses digits, `@`, links, capitals outside placeholders.
Masked templates plus a device hash are still **pseudonymous personal data** under GDPR-style laws, so the rows below
treat them as personal data.

## Built in the app

- **Consent before sharing where required** (`CommunityJurisdiction`): ask first in EEA, UK, CH, KR, TR, CA, AE, VN, ID,
  CN and when the region is unknown. "Share" and "Not now" are the same size and style, nothing is pre-chosen.
  Elsewhere: on by default with a notice screen at first launch and an equally prominent "Turn off".
- **Notice at collection**: three onboarding screens for everyone (why, a made-up before/after example, transparency),
  the Settings switch text, the line in the Change category dialog, privacy policy section with worked examples.
- **Consent records** (`ConsentLog`): every yes/no with time, policy version, region, law and where it was given
  (onboarding or settings), on the phone; every upload carries the consent version.
- **Withdraw any time**: the switch. Off stops uploads at once, drops anything waiting, stops the downloads and
  stops using community lists.
- **Access and portability**: "What I've shared" lists every payload exactly as sent; Export writes the phone's record,
  the consent history and the server's own copy (`/v1/mine`) to a JSON file the user saves.
- **Erasure**: "Delete my shared data" deletes the phone's rows on the server (`/v1/forget`, proven by the secret),
  then the local record, and starts a new random code.
- **Minimisation**: person-to-person data never sent; contacts never sent; no phone numbers, amounts, account digits,
  names. Network address never stored (salted hash only). 1-year retention, enforced daily.
- **Integrity**: community lists are signed (ECDSA P-256); unsigned or older lists are ignored. One vote per phone,
  at most 2 per fixed network. A default needs 3+ counted votes and a majority (formats used to need 5 networks).
- **Community voting** (Arif, 29 Dec 2026): open questions (fewer than 3 votes) show no answer; confirmed at 3 who
  agree; disputes show counts; settled at a lead of 10; reopened when 3+ recent votes (90 days) disagree with the older
  ones. The question list names shops only by a SHA-256 of name and payment type. At most 3 questions a day, never
  about OTPs, personal messages or contacts, only to contributors. **Lawyer question:** publishing a format's hash as
  an open question after one vote means one network's choice is visible to other phones as "someone asked"; the
  hash reveals no text, but confirm this is fine as pseudonymous data.
- **Who counts** (Arif, 29 Dec 2026): each phone (contributor code) counts once; at most 2 phones per fixed network
  (IPv4 /24 or IPv6 /64) count for the same item, so a household or one person with many codes cannot decide alone. On
  a mobile carrier's shared IPv4 address (CGNAT: Jio, Airtel, Vi by network number, `MOBILE_ASNS`), there is no cap,
  and a code counts once it is 3 days old (7 until 1 Jan 2027). **Still open to abuse:** one person with many phones, or many reinstalls
  spread over 3 days on mobile data. Light extra checks if it happens: a Play Integrity verdict when a code is first
  used (proves a real, unmodified phone), or a code's vote weight growing with its age and answers. Not built.
- **Queued, sent every few hours** (Arif, 29 Dec 2026; every 4 hours from 30 Dec, set by the Worker within 1 to 24):
  uploads are queued and sent in one request with the download, at a random time per phone in each window; a choice
  can be undone until it goes. Per phone at most one request per window plus 2 retries a day (8 at 4 hours); per
  network address 1,000 a day. A subtle line on What I've shared and the
  Community row in Settings says so.
- **Only contributors get updates** (Arif's rule).

## Deletion ("Delete my shared data", 29 Dec 2026)

**Kept as plain counts** (Arif, 29 Dec 2026): before the rows go, a vote on a format or shop that at least 3 networks
reported (live votes plus earlier counts) becomes "this format/shop, this category, one more" in the `folded` table:
no device hash, network hash, time, country, language, app version or consent version. Anything rarer is deleted
outright, because a format only 1 or 2 networks ever saw (a small local bank) could point to one person. Plain counts
never make a question and never count while anyone still votes on the same item, so share, delete, share again with a
new code cannot stack votes; they only give a starting category once every live vote is gone (3+ and a majority).
The yearly purge leaves them, as they hold nothing personal. **Lawyer question:** confirm these counts are anonymous
(outside GDPR) and that the masked template kept with them is too.

**Deleted at once, for good** (no soft delete, nothing waits for a later purge; `/v1/forget`, `VoteStore.forget`):
- every message-format row and every shop vote carrying this phone's device hash, with what is on those rows: the
  salted network hash, category, old category, country, language, app version, consent version, time;
- the masked templates that no other phone sent and no plain count needs;
- the published lists' cached copies, so they are worked out again without this phone's votes (a format or shop that
  falls below 3 networks stops being given out).

**On the phone:** the "What I've shared" record and the queue (nothing waiting goes), the teal marks, the record of
which community questions were asked, the random code (a new one is made) and the analytics id (PostHog gets a new
random id, so later events cannot be linked to earlier ones). The phone's own categories stay: they are the user's.

**What stays, and why:**
- **Consent history**, on the phone only (never sent): it is the record that sharing was allowed when it happened.
  It leaves with the app's data when the app is removed. **Lawyer question:** keep, or clear it with the delete.
- **Other people's votes**, and templates other phones also sent: not this user's data.
- **Analytics and crash reports already sent** (PostHog, Sentry): they carry no name, number, message text or community
  data, and are linked only to random ids. They expire with each service's retention. A full GDPR request to Mecres
  support can also ask PostHog and Sentry to delete them in their dashboards; there is no way to do that from the
  phone without putting an admin key in the app.
- **Shop votes from the app version on main before PR 12:** they carry no device hash, so nothing can find them to
  delete; they go with the 1-year purge.
- **Joint-account sync** (`server/worker`) is a separate service with its own data (encrypted items kept 30 days at
  most, deleted when a household is removed). The delete screen says so.
- **Backups and exports:** an export file made with `scripts/export.js` holds everything; delete it after a move
  (`backend/category-worker/MIGRATION.md`). Cloudflare may also keep restore points of the database for a while; check
  its current Durable Objects backup window before telling users an exact time.

**The 1-year retention** is a scheduled purge: a daily Cloudflare cron (`wrangler.toml`), or a daily timer on the
Node host, deletes every contribution older than a year even when nobody writes (before 29 Dec 2026 it ran only on the
first write of a day).

## Security review notes (29 Dec 2026, after the first deploy)

- **Shop questions are keyed by a hash of name and rail.** Anyone can hash a list of shop names and see which are
  open or disputed and their counts. Assessed as low risk and not changed: confirmed shop names are already public
  in plain text in `/v1/categories`; the phone sends only business names and business UPI ids (payments to people
  send nothing; the Worker cannot tell a person from a shop, so this rests on the app); and a question carries no device, network, time or
  country. A keyed hash would not help, because every phone must be able to compute it. Lawyer question: whether a
  sole trader's own name as a shop name is personal data here (it is in plain text once confirmed in any case).
- **Lists may be cached by browsers for 4 hours** (Cloudflare's zone Browser Cache TTL overrides the 5 minutes the
  Worker sets). The app fetches every few hours (4 for now) with no HTTP cache, so this changes nothing for it; a list is still
  signed and an older one is ignored. Left as is; "Respect existing headers" in the zone's caching settings would
  restore 5 minutes if ever wanted.
- **Worker errors now reach Sentry** with the error's type, masked message, stack and route only; never an
  address, header, body or hash. Off until `SENTRY_DSN` is set.

## Per law

| Law | Region | What the app does | Open, for a lawyer or Mecres |
|---|---|---|---|
| GDPR | EEA | Opt-in, records, withdraw, access, export, erase, retention | **Lawyer**: confirm "updates only for contributors" is not a forced consent (Art. 7(4)); legal basis text; DPIA; Art. 27 EU representative; Cloudflare DPA + SCCs; record of processing |
| UK GDPR | GB | Same as GDPR | **Lawyer**: same; UK representative; UK IDTA/addendum |
| FADP | CH | Opt-in | **Lawyer**: notice wording; transfer basis |
| DPDP Act 2023 | IN | On by default with notice + equal "Turn off" (Arif's decision, 19 Dec) | **Lawyer, biggest open point**: DPDP is consent-based; a default-on switch may not be valid consent once the consent rules apply. Changing India to ask-first is one line in `CommunityJurisdiction`. Grievance officer, notice in English + scheduled languages, Consent Manager rules |
| LGPD | BR | On with notice | **Lawyer**: legitimate interest assessment or switch to ask-first; DPO (encarregado) contact |
| CCPA/CPRA + state laws | US | On with notice; no sale, no sharing for ads | **Lawyer**: notice at collection wording, privacy policy CCPA section |
| PIPEDA / Quebec Law 25 | CA | Ask first (Quebec wants privacy by default; provinces can't be told apart offline) | **Lawyer**: privacy officer, PIA for transfer outside Quebec |
| PIPA | KR | Ask first | **Lawyer**: PIPA wants separate consent items (collection, transfer abroad) with listed purposes, items, retention; may need two ticks, not one |
| APPI | JP | On with notice | **Lawyer**: whether masked templates are "pseudonymised information"; cross-border notice |
| Saudi PDPL | SA | On with notice | **Lawyer**: transfer outside KSA rules; registration with SDAIA if required |
| UAE PDPL | AE | Ask first | **Lawyer**: executive regulations status |
| KVKK | TR | Ask first | **Lawyer**: explicit consent for transfer abroad; VERBIS registration |
| POPIA | ZA | On with notice | **Lawyer**: Information Officer registration |
| PDP Law | ID | Ask first | **Lawyer**: notice wording |
| Decree 13/2023 | VN | Ask first | **Lawyer**: impact assessment dossier filing with A05 |
| PIPL | CN | Ask first | **Lawyer**: separate consent for transfer abroad; likely not targeting CN at all |

## Cannot be done in code

- Lawyer review and final privacy policy (the in-app Legal tab and the worker's `/privacy` page are drafts; the
  website page `mecres.com/privacy-sms-organizer` lives in another repo and is **not updated** here).
- DPO / grievance officer / representatives, registrations (VERBIS, SDAIA, POPIA, A05), DPIA/PIA documents,
  Cloudflare DPA and transfer mechanisms, record of processing.
- Region is guessed from SIM, then locale; a lawyer should confirm that is acceptable.

## Google Play

See [play-sms-declaration.md](play-sms-declaration.md).
