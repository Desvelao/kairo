# Troubleshooting

| Problem | What to check |
|---------|---------------|
| No notifications for timers or reminders | Allow notifications for the app in Android settings. |
| A reminder arrives late | Reminders can drift by a few minutes. Battery saving on some phones delays them more. |
| Automatic backup does not run | A folder must be chosen and the schedule must not be Off. It runs only when the phone is idle and charging. Check the error shown in Settings. |
| A type is missing from One tap, the widget or shortcuts | Turn on **Log with one tap** for it. Every required field needs a default. Archived types are hidden. The widget shows 8 types and shortcuts show 4. |
| A widget says **Source changed** | Its event type or field was deleted. Tap **Fix** and choose another. |
| A widget says **No data in this range** | Widen the **range** and clear the dashboard **filter**. |
| Some events are not counted in a widget | Running timers have no duration yet, and events without a value for the measured field are skipped. The widget says how many. |
| Events sent by another app do not appear | Look in the review inbox and the automation log. Check that **Pause automatic capture** is off. |
| "The calling app must start this screen for a result" | Configure the sending app to start the intent for a result. |
| An NFC tag cannot be written | NFC must be on, and the tag unlocked and large enough. |
| A backup cannot be restored | It may be damaged or incomplete, or made by a newer version. Update the app and try again. |
| A new version will not install over the old one | They are signed with different keys (for example debug and release). Back up, uninstall, install, restore. |
