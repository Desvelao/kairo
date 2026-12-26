# Introduction

The app is a personal event tracker for Android. You define the things you want to record (a workout, a night of
sleep, a dose of medicine, a mood), log them as they happen, and turn them into dashboards and goals.

Your data stays on your phone. The app does not have the internet permission, so it cannot send anything anywhere.
This also means that **you** are responsible for backups. See the chapter "Backup and data".

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/dashboard-dark.png">
  <img src="images/dashboard-light.png" alt="Dashboard with a running timer, two goals with streaks, average sleep and mood, and a line chart of sleep per night" width="280">
</picture>

## Key concepts

| Term | Meaning |
|------|---------|
| Event type | A kind of thing you record, such as Exercise or Mood. It decides what information each entry holds. |
| Event | One entry of an event type, with a time and optional values, notes and tags. |
| Point event | An event that happens at one moment, such as taking a pill. |
| Duration event | An event with a start and an end, such as sleeping. It can run as a timer. |
| Field | A piece of information an event type asks for, such as distance or rating. |
| Category | An optional group of event types, such as Health or Work. |
| Tag | A free label you add to single events. |
| Dashboard | A screen of widgets and goals built from your events. |
| Widget | One number, chart or table on a dashboard. |
| Goal | A target for a period, such as "work out 3 times a week". |

## About this manual

Words in **bold** are the labels you see on screen, in English. If you use the app in Spanish, the same items are in
the same places.
