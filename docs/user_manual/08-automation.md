# Automation, links and NFC

Other apps (such as an automation app), links and NFC tags can log events. Open
**Settings → Automation and NFC** to see the examples and the **Keys to use** for your own event types. Keys do not
change when you rename a type or field.

In the examples below, `<app id>` is the app's Android package name, shown in the intent action on that screen, and
`<scheme>` is the app's link prefix, shown in the link examples.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/automation-dark.png">
  <img src="images/automation-light.png" alt="Automation and NFC screen with the allowed apps and intent examples" width="280">
</picture>

## Links

```text
<scheme>://log?type=exercise&distance=5
<scheme>://start?type=sleep
<scheme>://stop?type=sleep
<scheme>://toggle?type=sleep
```

`toggle` stops a running timer of that type, or starts one. For a point event it logs one.

A link asks for confirmation unless the event type is one-tap. NFC tags and shortcuts never ask.

## Intent API

Send an intent with one of these actions, **started for a result** so that the app can identify the caller:

```text
<app id>.action.LOG
<app id>.action.START
<app id>.action.STOP
```

| Extra | Meaning |
|-------|---------|
| `type` | Event type key (required) |
| a field key, or `field.<key>` | A field value |
| `start`, `end` | ISO 8601 time, such as `2026-03-10T09:00:00+01:00` |
| `zone` | Time zone name, used if the times do not include one |
| `tags` | Tags separated by commas |
| `notes` | Notes |
| `external_id` | Your own ID, to avoid duplicates |

Value formats: durations are in **seconds**; Yes / No accepts `true`, `false`, `yes`, `no`, `1`, `0`, `on`, `off`;
choices are given by their label; several choices are separated by commas. Fields you leave out get their defaults.

The reply holds `status` (`saved`, `inbox`, `updated`, `stopped`, `skipped`, `rejected`, `denied` or `cancelled`),
`record_id` and `error`.

Sending the same `external_id` again updates the event. An event you discarded or deleted is not added again, and an
event you edited is not overwritten.

## Allowing apps

The first time an app sends a request, you choose:

- **Allow**: its events wait in the review inbox.
- **Allow and add events without review**: events are saved directly, for all apps.
- **Deny**.

An app can only add events and start or stop timers; it cannot read your data. If an app's signature changes, you are
asked again.

On the **Automation and NFC** screen you can **Revoke** an app, turn on **Add automatic events without review**, or
**Pause automatic capture**.

## Review inbox

Events waiting for review are not counted anywhere until you confirm them. The dashboard shows a notice with
**Review**. For each event choose **Confirm**, **Edit** or **Discard**. **Confirm all** accepts them all, and
**Always trust** stops asking for that kind of source. Stop requests are applied at once.

## Automation log

**View log of requests** lists what arrived through automation, links and tags, and what happened: saved, sent to the
inbox, rejected (with the reason) and so on. **Clear log** empties it.
