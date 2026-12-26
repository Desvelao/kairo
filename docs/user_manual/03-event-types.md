# Event types

Event types live on the **Definitions** tab. Tap **New event type** to create one, or tap an existing one to edit it.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/event-type-dark.png">
  <img src="images/event-type-light.png" alt="Editor of the Exercise event type with its name, category and options" width="280">
</picture>

## Basic settings

- **Name** (required) and **Description**.
- **Category**: shown once you have at least one category.
- **Kind of event**: **Point event** or **Duration**. The kind cannot change once the type has events.
- **Log with one tap**: the type appears under **One tap** in the Record sheet, in the home-screen widget and in
  launcher shortcuts. It needs a default value for every required field.
- **Archived**: hides the type when logging. Its events are kept. Archived types are listed under **Show archived**.

Tap **Save** when you are done. After saving a new type, the app offers ready-made widgets for it: tick the ones you
want and tap **Add**, or tap **Not now**.

## Fields

Tap **Add field**, give it a **Field name**, pick its type, and decide whether it is **Required**.

| Field type | What you enter when logging | Options in the editor |
|------------|-----------------------------|-----------------------|
| Text | Free text | Default |
| Number | A number | Default, Unit |
| Yes / No | Yes or No | Default (None, Yes, No) |
| Single choice | One option | Option list, one default |
| Multiple choice | Any number of options | Option list, several defaults |
| Rating | A score | Scale of 5 or 10, Default |
| Duration | A length of time in minutes | Default |

Notes on changing fields:

- A field's type cannot change once events have a value for it. Add a new field instead.
- **Remove** on a saved field archives it: old events keep their values, and new events no longer ask for it.
- For choice fields, type a **New option** and tap **Add**. Tap an option to make it the default. Tap the **×** to
  remove it; old events keep it.

## Reminders

In the **Reminder** section of the editor, turn on **Remind me** and choose:

- **At a time**: a notification at that time.
- **If not logged by**: a notification at that time only if you have not logged this type that day.

Pick the days; with no day selected it runs every day. Delivery can drift by a few minutes. The first time you save a
reminder or start a timer, Android may ask you to allow notifications.

The notification opens the event form. For one-tap types it also has a **Log now** button.

## Deleting an event type

**Delete event type** also deletes all of its events. You must type the name of the type to confirm. If you only want
to stop using a type, turn on **Archived** instead.

## Categories

The **Categories** panel at the bottom of the Definitions tab lets you **Add category**, **Rename** and **Delete**.
Assign a category in the event type editor. Deleting a category keeps its event types and events; they become
**Uncategorized**.
