# Dashboards

The **Dashboard** tab shows running timers, goals and widgets. You start with one dashboard called **Main**.

Tap **Edit** to change the dashboard, and **Done** when finished.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/dashboard-charts-dark.png">
  <img src="images/dashboard-charts-light.png" alt="More dashboard widgets: a donut of workouts by type, a heatmap of coffee by weekday and hour, and a goal ring" width="280">
</picture>

## Several dashboards

Tap a dashboard's name to switch to it. A star marks the default one, which opens when the app starts. In edit mode:

- the **+** button creates a new dashboard;
- the **⋮** button offers **Rename**, **Set as default** and **Delete**.

Deleting a dashboard also deletes its widgets and goals. Your events are not affected. The last dashboard cannot be
deleted.

## Range and filters

- **range** sets the period for the widgets: one of the presets (by default the last 7, 30, 90 or 365 days) or
  **Custom range…**, where you pick the first and last day and then the start and end time.
- A widget set to **All time**, or with **Keep its own range** turned on, ignores this selector.
- **filter** narrows every widget by category, event type or tag. Tap **Clear** to remove the filters. Goals are not
  filtered.
- The circular arrow button recalculates the dashboard.

## Adding a widget

In edit mode, tap **Add widget**. The editor has five steps, with a live preview from the second one.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/widget-editor-dark.png">
  <img src="images/widget-editor-light.png" alt="Widget editor at the Group step, with a live preview of the chart above the choices" width="280">
</picture>

1. **Event types**: choose **Chart or number** and one or more types. The first type decides which fields you can use.
   Or choose **Goal ring** and pick a goal you have already created.
2. **Measure**: what to measure and how. You can add up to three measures for line charts and tables.
3. **Group**: **No grouping**, Day, Week, Month, Hour, Weekday, Tag, Type (with several types), a choice field, or a
   histogram of a number field (with a **Bucket width**). **Then by** adds a second grouping. Also pick the range.
4. **Filters**: only count events with certain options or tags.
5. **Look**: how to draw it, the **Title**, the **Size** (S, M or L) and other options. Tap **Save**.

### What you can measure

| Value | Available calculations |
|-------|------------------------|
| Number of events | Count, Distinct count, Per day, Average gap, Time since last, Overlap |
| Duration (of duration events) | Count, Sum, Average, Minimum, Maximum, Median, Overlap |
| Number, Rating or Duration field | Count, Sum, Average, Minimum, Maximum, Median, Distinct count |
| Text or choice field | Count, Distinct count |
| Yes / No field | Count, Average (the share of "Yes") |

### Looks

Only the looks that fit the data are offered.

| Look | Needs | Extra options |
|------|-------|---------------|
| Number | One measure, no grouping | Compare with the previous period, small trend line |
| Gauge | One measure, no grouping | Minimum and maximum |
| Line | Grouped by time, hour or weekday; up to 3 measures | Target line, previous period as a dashed line |
| Bars | One measure; one grouping, or two for stacked bars | |
| Pie | One measure grouped by a choice field, tag or type | Draw as a donut |
| Heatmap | One measure, two groupings | |
| Table | Any | |
| Goal ring | A goal (chosen in step 1) | |

## Colour rules

Number, gauge, line and single-grouping bar widgets accept a **Warning at** and a **Bad at** value. Turn **Higher
values are worse** on for things such as caffeine, and off for things such as sleep. The widget shows a mark
(✓ fine, ! warning, ✗ bad) as well as a colour.

## Using widgets

- Tap a bar, point, slice, row or cell to list the events behind it. For Number and Gauge widgets, tap the card. The
  list shows up to the latest 200 events.
- The **i** icon describes in words what a widget measures.
- **Source changed** means an event type or field the widget used was deleted. Tap **Fix**.

## Arranging and exporting

In edit mode each widget has buttons to **Move up**, **Move down**, change its **Size**, **Export as CSV**,
**Edit widget** and **Remove widget**. Two small widgets share a row.
