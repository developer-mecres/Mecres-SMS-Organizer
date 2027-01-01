# Translating Mecres SMS Organizer with Weblate

The app's text is in 120 languages (list: `scripts/i18n/languages.json`, the same list and order as Mecres Resource
Monitor). English is the source. Every other language is a set of Android string resource files,
`app/sms/src/main/res/values-<language>/strings*.xml`, one file for each English file in `app/sms/src/main/res/values/`.
Weblate reads and writes these files directly ("Android String Resource" format).

All translations so far are **machine translations** written by Claude, in natural everyday wording but not yet
checked by native speakers. Android files have no "needs review" flag, so Weblate will import them as translated;
step 7 below marks them for review. None of them counts as final until a reviewer approves it.

Rules for translators (the owner's rule: natural wording as people in each region speak it, never literal; plus
placeholders, plurals, brand names and phone terms) are in `docs/TRANSLATING.md`.

## Steps for the owner (Claude can't do these)

1. **Sign up** at https://hosted.weblate.org with the developer-mecres GitHub account.
2. **Apply for free hosting** for open source ("Libre" plan) on Hosted Weblate. The repo is public and licensed
   GPL-3.0, which their terms ask for. Applying means accepting Weblate's terms.
3. **Create a project** "Mecres SMS Organizer" once hosting is approved (or add it next to Mecres Resource Monitor,
   so the translation memory is shared).
4. **Let Weblate open pull requests** on this repo: follow Weblate's GitHub instructions (Weblate's GitHub app or
   its SSH key, and a GitHub token for pull requests).
5. Create **one component** with the settings below, then add the **Component discovery** add-on with the pattern
   below. Discovery makes one component per English file (strings, strings_more, strings_categories ...), all
   sharing one repository.
6. Apply the review settings below and **invite the trusted reviewers** (one team per language if needed).
7. **Mark the machine translations for review**: in the project, open **Tools > Bulk edit**, search
   `state:translated`, and set the state to **Needs editing**. Reviewers then see every string as waiting.

## Component settings (the first component)

| Setting | Value |
|---|---|
| Component name | strings |
| Version control system | GitHub pull request |
| Source code repository | `https://github.com/developer-mecres/Mecres-SMS-Organizer.git` |
| Repository branch | `main` (once PR 12 and this work are merged there) |
| Push branch | `weblate` (Weblate pushes there and opens a pull request to `main`; nothing is merged without you) |
| File format | Android String Resource |
| File mask | `app/sms/src/main/res/values-*/strings.xml` |
| Monolingual base language file | `app/sms/src/main/res/values/strings.xml` |
| Template for new translations | `app/sms/src/main/res/values/strings.xml` |
| Source language | English |
| Language code style | Android style (keeps `pt-rBR`, `en-rGB`, `b+zh+Hans`, `b+sr+Latn`, `b+es+419`) |
| Translation flags | `java-printf-format` (Weblate then checks that every `%1$s`, `%2$d` is kept) |
| Translation license | GPL-3.0 |

Folder names Weblate must map to the right language (check them on the component's language list after the
first import): `values-iw` is Hebrew, `values-in` Indonesian, `values-sr` Serbian in Cyrillic, `values-b+sr+Latn`
Serbian in Latin script, `values-b+es+419` Latin American Spanish. If Weblate shows one as an unknown language, add
a language alias in the project settings rather than renaming the folder (the app and its tests use these names).

## Component discovery add-on

| Field | Value |
|---|---|
| Regular expression to match translation files | `app/sms/src/main/res/values-(?P<language>[^/]+)/(?P<component>strings[^/]*)\.xml` |
| Customize the component name | `{{ component }}` |
| Define the monolingual base filename | `app/sms/src/main/res/values/{{ component }}.xml` |
| Define the base file for new translations | `app/sms/src/main/res/values/{{ component }}.xml` |
| File format | Android String Resource |
| Language filter | `^[^.]+$` |

`strings_legal.xml` (legal tab) and `strings_brand.xml` (names that are never translated) have no language copies,
so discovery leaves them out. The legal text stays English until a lawyer approves it; then a professional legal
translator translates it. Strings marked `translatable="false"` are skipped by Weblate.

Recommended add-ons: **Squash Git commits** (one tidy commit per pull request) and **Cleanup translation files**
(removes strings that were deleted from English).

Keep the 120-language list as it is. Adding a language means a code change: `core/l10n/AppLanguages.kt`,
`res/xml/locales_config.xml`, `localeFilters` in `app/sms/build.gradle.kts` and `scripts/i18n/languages.json`
(the tests check that all four agree), then a full translation of every file.

## Review mode: nothing is final until a reviewer approves it

These settings are in the project's **Settings > Workflow**. The names are from Weblate's documentation; check them
on screen.

1. Turn on **Enable reviews**. Translations then go Needs editing > Translated ("Waiting for review") > **Approved**.
   Only users with review rights see the Approve buttons. Ordinary translators can't change approved strings, and
   can only add suggestions to them.
2. For volunteers you don't know yet, turn on **Restrict direct editing** (in the language's custom workflow), or
   set **Automatically accept suggestions** above 0. They can then only add suggestions, and a reviewer or the
   votes decide.
3. Leave the files as they are until reviewers have worked through a language: the app keeps showing today's
   machine translations, which are better than English for most users.

## What the tests check on every pull request (Weblate's included)

- `core/l10n` `TranslationFilesTest`: every language folder has every English file and exactly its translatable keys,
  plurals have every form the language needs (`scripts/i18n/languages.json`), nothing is empty, the legal text has no
  copies.
- `PlaceholderConsistencyTest`: every translation keeps exactly the English placeholders.
- `AppLanguagesTest`: the 120 languages agree across the app's list, `locales_config.xml` and the build.
- Android lint with `MissingTranslation` as an error.
- `RenderingMatrixTest` (app): the main screens in all 120 languages on a small phone, plus English, German, Tamil
  and Arabic on many sizes at normal and largest font: buttons stay on screen and no text has to be cut.

## For developers: adding or changing English text

- A Weblate pull request only changes translations. A developer pull request that adds English strings must
  either translate them into all 119 languages in the same pull request (natural wording, `docs/TRANSLATING.md`),
  or put them in a new English file marked `tools:ignore="MissingTranslation"` (the tests then treat that file as
  English-only and Android shows English). Once translations exist, remove the mark so the file joins the checks.
- Changing an English string: Weblate marks its translations as **Needs editing** in every language on the next
  update.
- Keep `_short` variants (the shorter fallback the layout uses when a label doesn't fit) and the comments above
  strings: Weblate shows the comments to translators as explanations.
