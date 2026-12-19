# Translations: status

Supplied by the translation task on 2026-12-19 (35 languages, 399 strings + 1 plural) and copied unchanged into
`app/sms/src/main/res/` (`values*/strings.xml`, `values/strings_legal.xml`, `values/arrays_languages.xml`).
Claude Code does not translate or reword these. The legal tab stays English until a lawyer approves it.
`locales_config.xml` is generated from `core/l10n/AppLanguages` and checked by `AppLanguagesTest`.

## Keys waiting for the translator

These were added to the mockup after the strings were collected. English is in
`app/sms/src/main/res/values/strings_pending_translation.xml` (wording copied from the mockup) and every other
language shows English for them until the translations arrive:

`perm_battery`, `perm_battery_why`, `perm_battery_hint`, `perm_autostart`, `perm_autostart_why`, `perm_shortcuts`,
`perm_shortcuts_why`, `perm_selfconf_title`, `perm_selfconf_body_autostart`, `perm_selfconf_body_shortcuts`,
`perm_selfconf_yes`, `perm_selfconf_not_yet`, `perm_selfconf_open_again`, `perm_said_on`, `perm_please_check`,
`set_permissions`.

When they arrive: move them into `values/strings.xml` and every `values-*/strings.xml`, delete the pending file.
