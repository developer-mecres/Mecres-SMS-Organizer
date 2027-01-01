# Translations: status

**30 Dec 2026: 120 languages, ready for Weblate.** The list and its order are the same as Mecres Resource Monitor's
(`scripts/i18n/languages.json`, `core/l10n/AppLanguages.kt`): the 35 languages of 19 Dec 2026 plus 85 more. All 752
translatable strings (751 strings and 1 plural) are in every language, in natural everyday regional wording, not
literal. Translated by Claude in the cloud; native-speaker review is still needed (see below). How volunteers and
reviewers take over: `WEBLATE.md`. Rules for translators: `docs/TRANSLATING.md`.

- Each `values-<language>/` folder has the same files as `values/` (one Weblate component per file). The strings that
  used to wait in English in `strings_pending_translation.xml` (now `strings_more.xml`), `strings_keep_data.xml`,
  `strings_amounts.xml` and `strings_txn_sort.xml` are translated into every language, the 34 older ones included.
  Older translations were moved into the matching files unchanged (the nine `fin_cat_*` names moved from
  `strings_categories.xml` to `strings_more.xml`, where their English is).
- The legal tab (`strings_legal.xml`) stays English until a lawyer approves the policy; then a professional legal
  translator translates it.
- New English strings: see "For developers" in `WEBLATE.md`.

**1 Jan 2027:** `cat_no_text` (shown when a chat has no received text to sort into a category) was reworded in
English and is now translated again in all 119 other languages, in the same files.

## Native review: where it matters most

Every language needs a native check before launch. Most urgent, because the first draft is least certain or the
written standard varies most: Quechua, Guarani, Wolof, Lingala, Malagasy, Chichewa, Shona, Kinyarwanda, Setswana,
Northern Sotho, Southern Sotho, Xhosa, Zulu, Igbo, Yoruba, Hausa, Oromo, Somali, Tigrinya, Māori, Cebuano,
Javanese, Sundanese, Konkani, Maithili, Sindhi, Pashto, Uyghur, Central Kurdish, Kurmanji, Tatar, Turkmen, Breton,
Scottish Gaelic, Frisian, Luxembourgish, Maltese. Then the 9 named in the Dec 19 notes (Kannada, Telugu, Tamil,
Marathi, Gujarati, Punjabi, Bengali, Swahili, Filipino).

Points that came up in many languages:
- **Phone setting names** (Battery > Unrestricted, Display over other apps, Alarms and reminders, Keep app data, Xiaomi
  Autostart and "Create desktop shortcuts") were written from memory. Where Android or MIUI has no such language
  (for example Irish, Gaelic, Maltese, Luxembourgish, Frisian, Tatar, Kinyarwanda, Shona, Setswana), the English,
  French, Spanish, Russian or Indonesian label the phone really shows was kept, sometimes with a gloss.
- **OTP**: kept as "OTP" where people say it; elsewhere the everyday "code" word (most of Europe, Central Asia,
  Caucasus). In Hungarian and Croatian "OTP" reads as a bank's name, so "kód"/"kod" is used.
- **Support "ticket"**, **passphrase** (often the plain word for password), **partner** (gendered or "spouse" in some
  languages), **account_credit / account_debit** (read as card types; reword if they mean money in/out).
- India-only terms (EMI, KYC, PNR, maintenance) were put in local terms where they mean nothing locally.
