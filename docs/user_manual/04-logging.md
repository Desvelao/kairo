# Logging events

## The Record button

**Record** opens a sheet with two parts:

- **One tap**: a single tap logs a point event now, or starts a timer for a duration event, using the default values.
- **All event types**: tap a type to open its full form. Use **Search** to find it.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/record-dark.png">
  <img src="images/record-light.png" alt="Record sheet with one-tap event types above the list of all event types" width="280">
</picture>

After a one-tap action, a message offers **Undo** and **Edit** for five seconds. If a timer of that type is already
running, the app asks whether to **Stop** it or **Start another**.

## The event form

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/event-form-dark.png">
  <img src="images/event-form-light.png" alt="Form for a new Exercise event with start time, type, distance and effort" width="280">
</picture>

- **When** (point events) or **Start** and **End** (duration events): tap the date or time to change it.
- For a new duration event, choose **Start timer** or **Past event** at the top.
- The event type's fields. Required fields are marked with `*`. Duration fields are typed in minutes.
- **Notes**, and **Tags** separated by commas.

Tap **Log event**, **Start timer** or **Save**. If something is wrong, the message appears next to the field.

## Timers

A duration event without an end is a running timer. You can run several at once. A running timer appears:

- at the top of the Dashboard, with **Stop**;
- as an ongoing notification, with **Stop** and **Open**;
- in the home-screen widget.

After 12 hours the notification asks **Still running?**. You can change this to 6 or 24 hours in Settings. Timers
survive a phone restart.

To set an end time by hand, open the event, tap **Edit** and then **Set end time**.

## Home-screen widget

Add it from **Settings → Home screen → Add widget to home screen**. If your launcher does not support that, add
**Quick log** from the launcher's widget list.

The widget shows up to 8 one-tap buttons and up to 3 running timers with **Stop**. It logs without opening the app.

## Launcher shortcuts

Long-press the app icon to see shortcuts for your first four one-tap types. A duration type's shortcut starts its
timer, or stops it if it is running.

## NFC tags

1. Open an event type in **Definitions** and tap **Write NFC tag**.
2. Hold a blank tag against the back of the phone until **Tag written** appears.

Touching the tag later logs the event, or starts and stops its timer. NFC must be switched on.
