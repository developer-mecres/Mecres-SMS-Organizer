# Translations: status

Supplied by the translation task on 2026-12-19: 35 languages, 415 strings + 1 plural, including the 16 strings for
the battery and Xiaomi rows. Copied unchanged into `app/sms/src/main/res/` (`values*/strings.xml`,
`values/strings_legal.xml`, `values/arrays_languages.xml`). Claude Code does not translate or reword these.

- The legal tab stays English until a lawyer approves the policy; then a professional legal translator translates it.
- `locales_config.xml` is generated from `core/l10n/AppLanguages` and checked by `AppLanguagesTest`.
- New strings go back to the translator (source and rebuild scripts are with the translation files), never machine-translated.
- Native-speaker review is advised before launch (see the translation README for the screens to check).

## Sending and picture messages (English only, strings_pending_translation.xml)

`msg_sending`, `msg_sent`, `msg_delivered`, `msg_not_sent`, `mms_attach`, `mms_remove_photo`, `mms_show_photo`, `mms_photo_failed`, `mms_saved`, `mms_save_failed`, `mms_tap_download`, `mms_downloading`, `mms_download_failed`, `mms_expired`, `mms_not_downloaded`, `mms_too_large`, `mms_group_to`, `msg_star`, `msg_unstar`, `rem_empty`, `rem_train`, `rem_flight`, `common_undo`, `fin_empty`, `fin_as_of`, `db_error`, `db_retry`, `db_rebuild`, `db_rebuild_confirm`, `backup_file_body`, `backup_pass`, `backup_pass_again`, `backup_pass_hint`, `backup_working`, `backup_saved`, `backup_restored`, `backup_wrong_pass`, `backup_damaged`, `backup_failed`, `lock_unlock`, `lock_need_screen_lock`, `fin_cat_groceries`, `fin_cat_shopping`, `fin_cat_transport`, `fin_cat_bills`, `fin_cat_entertainment`, `fin_cat_health`, `fin_cat_travel`, `fin_cat_other`, `fin_cat_transfer`, `budget_overall`, `budget_remove`, `budget_category`, `consent_allow`, `consent_deny`

## Sorting lists of transactions (English only, strings_txn_sort.xml, 29 Dec 2026)

`sort_by`, `sort_date_newest`, `sort_date_oldest`, `sort_amount_low_high`, `sort_amount_high_low`. The menu's
Settings line reuses the translated `common_settings`.

## Keep app data when uninstalling (English only, strings_keep_data.xml, 29 Dec 2026)

`db_restore`, `db_restore_body`, `backup_keep_data`, `google_backup_title`, `google_backup_body`. The dialog buttons reuse the translated `common_ok` and `common_cancel`.

## Amounts note and transfers (English only, strings_amounts.xml, 29 Dec 2026)

`fin_sms_disclaimer`, `fin_transfer_label`, `fin_transfer_choice_title`, `fin_transfer_option`, `fin_transfer_option_sub`, `fin_money_in_option`.

## Categories and Ignore (translated, strings_categories.xml, 29 Dec 2026)

All 34 `values-*/strings_categories.xml` files carry natural regional wording (not literal) for every category name,
old and new, plus `fin_ignored_label`, `fin_ignore_sub` and `fb_top_new_category`. This covers the nine `fin_cat_*`
names listed as English-only above (`groceries` to `transfer`), which are now translated; their English stays in
`strings_pending_translation.xml`. `fin_cat_travel` is now "Holiday/Vacation". Native-speaker review is still advised.

## Transfer suggestions and "Suggest one" (translated, strings_suggestions.xml, 29 Dec 2026)

Translated by Claude in the cloud on 29 Dec 2026 into all 34 `values-*/strings_suggestions.xml`, natural regional
wording; counts are worded around the number in Russian, Ukrainian, Polish, Romanian, Greek, Arabic and Hebrew so no
plural forms are needed. Native-speaker review still advised. Keys:

`fin_sugg_own_title`, `fin_sugg_card_title`, `fin_sugg_sender_transfer_title`, `fin_sugg_sender_income_title`, `fin_sugg_pair_body`, `fin_sugg_out_body`, `fin_sugg_in_body`, `fin_sugg_sender_one`, `fin_sugg_sender_many`, `fin_sugg_yes_transfer`, `fin_sugg_yes_income`, `fin_sugg_no`, `fin_suggest_category`.
