# Changelog

All notable changes to this project are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/). Add every user-visible change under `Unreleased`; the release
workflow publishes the matching section as the GitHub Release notes.

## [Unreleased]

## [0.1.0] - 2026-12-26

First release: define your own event types, log events in seconds and analyse them on your own dashboards. All data
stays on the phone; the app has no internet permission.

### Added
- **Event types**: create your own, with fields, defaults, one-tap logging and archiving, or start from a template (Sleep, Exercise, Medication, Mood). Group them in categories.
- **Record button**: one-tap logging with Undo and Edit, a searchable list of all event types, and a form with date and time pickers, notes and tags.
- **Timers**: run several at once, see them on the dashboard and in ongoing notifications with Stop, and get a "Still running?" prompt after 12 hours (configurable).
- **Reminders** per event type: at a time, on chosen days, or only if not logged yet, with a Log action.
- **Home-screen widget** with one-tap buttons and running timers, and launcher shortcuts for the first four one-tap types.
- **Events list**: search, filters (type, category, tag, date range, running or completed), sorting, saved searches, an event detail screen, Duplicate, and deleting one or several events with Undo.
- **Dashboards**: create several, choose the default one, and add, move, resize and edit widgets. Ready-made widgets are suggested for new event types.
- **Widgets**: number, gauge, line, bar, stacked bar, pie, donut, histogram, heatmap, table and goal ring, with a five-step editor and live preview. Compare with the previous period, and tap a widget to see the events behind it.
- **Colour rules**: warning and bad levels on number, gauge, line and bar widgets, shown with a mark (✓ ! ✗) as well as the colour.
- **Dashboard range and filters**: configurable presets or a custom start and end, and filters by category, tag or event type.
- **Goals and streaks** per dashboard: "work out 3 times a week", "sleep at least 7 hours", "no X today" and more, with progress, current and best streak.
- **Automation**: other apps (each approved once and revocable), `kairo://` links and NFC tags can log events and start or stop timers. A review inbox holds automatic events until you confirm them, and a log lists every request and its outcome.
- **Backup and restore**: save all data to a ZIP file, restore it, or merge a backup from another phone. Optional automatic daily or weekly backups to a chosen folder, and a warning after 14 days without a backup.
- **CSV export** of all events (one file per event type) or of a single widget.
- **Settings**: dark and light themes, and English and Spanish.
- **Accessibility**: screen readers can open the events behind each bar and point of a line or bar chart.
- **User manual** with screenshots in `docs/user_manual/`.

[Unreleased]: https://github.com/Desvelao/kairo/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/Desvelao/kairo/releases/tag/v0.1.0
