# Backup and data

Your data exists only on your phone. **Uninstalling the app or clearing its storage deletes it**, so make backups and
keep a copy somewhere else.

The backup tools are at the top of **Settings**.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/settings-dark.png">
  <img src="images/settings-light.png" alt="Settings screen with the backup buttons and the automatic backup options" width="280">
</picture>

## Back up now

**Back up now** writes a ZIP file with all your data. If you have chosen a backup folder it is saved there; otherwise
you pick where to save it. **Save to a file** (shown when a folder is chosen) lets you pick the place.

Device preferences such as theme, language, backup folder and range presets are not part of the backup.

The dashboard warns you when there has been no backup for more than 14 days.

## Automatic backup

1. Tap **Choose folder**.
2. Set the **Schedule**: Off, Daily or Weekly.
3. Set **Backups to keep**: 3, 7 or 14. Older ones in that folder are deleted.

Automatic backups run when the phone is idle and charging, so they can be a little late. If one fails, Settings shows
the reason.

## Restore

**Restore from file** **replaces all data on the phone** with the backup.

1. Pick the ZIP file. It is checked before anything changes.
2. Check the number of events and event types and the date.
3. Type **RESTORE** and tap **Replace my data**.

The app keeps a safety copy of the previous data in its own private storage first, but you cannot open that copy from
the app, so make your own backup before restoring.

## Merge from file

**Merge from file** adds a backup, for example from another phone, to the data you have. If both have the same event,
the one edited last is kept, and a deletion beats an older edit. Nothing else is removed.

## Export to CSV

**Export CSV** saves a ZIP with one CSV file per event type, with a column per field. Times are in ISO 8601 format, and
tags and multiple choices are joined with `;`. This is for spreadsheets; it cannot be restored into the app.

To export only one widget's numbers, use **Export as CSV** on the dashboard in edit mode.
