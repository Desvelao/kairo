"""Writes a backup ZIP with invented demo data, for the app's own "Restore from file".

The format is the one of BackupCodec (core/backup); the columns are those of Entities.kt (core/data) and the query JSON
is that of Query.kt (core/model). Everything is derived from NOW and a fixed seed, so the output never changes.
"""
import hashlib
import json
import random
import sys
import uuid
import zipfile
from datetime import datetime, timedelta, timezone

NOW = datetime(2026, 12, 17, 18, 42, tzinfo=timezone.utc)  # a Thursday; capture.py sets the emulator's clock to it
SCHEMA_VERSION = 3
DAYS = 90
MODEL = "app.event_scope.core.model."

rng = random.Random(7)
tables = {name: [] for name in (
    "category", "event_definition", "field_definition", "field_option", "event_record", "field_value", "tag",
    "record_tag", "goal", "dashboard", "widget", "saved_filter")}


def ms(t):
    return int(t.timestamp() * 1000)


CREATED = ms(NOW - timedelta(days=DAYS))


def add(table, at=CREATED, **columns):
    # Like the app's UUIDv7 ids, these sort in the order the rows were created (charts order options by id).
    row = sum(map(len, tables.values()))
    row_id = str(uuid.UUID(int=CREATED << 80 | 7 << 76 | 2 << 62 | row))
    tables[table].append({"id": row_id, "createdAt": at, "updatedAt": at, "deletedAt": None, "deviceId": "demo", **columns})
    return row_id


# --- event types ---------------------------------------------------------------------------------------------------

def event_type(order, category, key, name, description, mode, quick):
    return add("event_definition", categoryId=category, key=key, name=name, description=description, icon="", colour=0,
               mode=mode, quickLog=int(quick), archived=0, sortOrder=order)


def field(definition, order, key, name, kind, required=False, options=(), default=None, **config):
    field_id = add("field_definition", definitionId=definition, key=key, name=name, description="", type=kind,
                   required=int(required), defaultJson=None, configJson=json.dumps(config), displayOrder=order, archived=0)
    row = tables["field_definition"][-1]
    ids = {label: add("field_option", fieldId=field_id, label=label, colour=0, sortOrder=i, archived=0)
           for i, label in enumerate(options)}
    if default:
        row["defaultJson"] = json.dumps(ids[default])
    return (field_id, ids) if options else field_id


health = add("category", name="Health", colour=0, icon="", sortOrder=0)
daily = add("category", name="Daily life", colour=0, icon="", sortOrder=1)

exercise = event_type(0, health, "exercise", "Exercise", "Workouts", "DURATION", True)
kind, kinds = field(exercise, 0, "kind", "Type", "SINGLE_SELECT", options=("Cardio", "Strength", "Flexibility", "Other"), default="Cardio")
distance = field(exercise, 1, "distance", "Distance", "NUMBER", unit="km", decimals=1)
effort = field(exercise, 2, "effort", "Effort", "RATING", scale=5)
sleep = event_type(1, health, "sleep", "Sleep", "Time asleep", "DURATION", True)
quality = field(sleep, 0, "quality", "Quality", "RATING", scale=5)
medication = event_type(2, health, "medication", "Medication", "Doses taken", "POINT", True)
medicine = field(medication, 0, "medicine", "Medicine", "TEXT")
dose = field(medication, 1, "dose", "Dose", "NUMBER", unit="mg")
mood = event_type(3, daily, "mood", "Mood", "How you feel", "POINT", False)
mood_score = field(mood, 0, "mood", "Mood", "RATING", required=True, scale=5)
felt, feelings = field(mood, 1, "felt", "Felt", "MULTI_SELECT", options=("Calm", "Tired", "Anxious", "Energetic", "Sad", "Happy"))
coffee = event_type(4, daily, "coffee", "Coffee", "", "POINT", True)
drink, drinks = field(coffee, 0, "drink", "Drink", "SINGLE_SELECT", options=("Espresso", "Latte", "Decaf"), default="Espresso")

tags = {name: add("tag", name=name) for name in ("home", "work", "outdoors", "gym")}


# --- events --------------------------------------------------------------------------------------------------------

def event(definition, start, minutes=None, values=(), tag=None, notes="", source="QUICK_LOG", running=False):
    end = None if running else start + timedelta(minutes=minutes or 0)
    if start > NOW or (end and end > NOW):
        return
    at = ms(start)
    record = add("event_record", at, definitionId=definition, startAt=at, endAt=end and ms(end), startZone="UTC",
                 endZone=None if running else "UTC", notes=notes, source=source, externalId=None,
                 reviewState="CONFIRMED", userEdited=0)
    for field_id, value in values:
        slot = {"valueNum": None, "valueText": None, "valueBool": None, "optionId": None}
        slot["valueNum" if isinstance(value, (int, float)) else "optionId" if field_id in (kind, felt, drink) else "valueText"] = value
        add("field_value", at, recordId=record, fieldId=field_id, **slot)
    if tag:
        add("record_tag", at, recordId=record, tagId=tags[tag])


midnight = NOW.replace(hour=0, minute=0)
for back in range(DAYS, -1, -1):
    day = midnight - timedelta(days=back)
    weekday = day.weekday()
    weekend = weekday >= 5

    hours = max(5.4, min(9.2, rng.gauss((8.1 if weekend else 7.2) + (0.3 if back < 30 else 0), 0.6)))
    bed = day - timedelta(minutes=rng.randint(15, 75))
    event(sleep, bed, hours * 60, [(quality, max(2, min(5, round(hours - 3.8 + rng.uniform(-0.6, 0.6)))))])

    for hour, chance in ((8, 0.95), (11, 0.7), (15, 0.35)) if not weekend else ((10, 0.9), (16, 0.4)):
        if rng.random() < chance:
            label = rng.choices(("Espresso", "Latte", "Decaf"), (6, 3, 1))[0]
            at = day + timedelta(hours=hour + rng.choice((0, 0, 0, 1)), minutes=rng.randint(0, 59))
            event(coffee, at, values=[(drink, drinks[label])], tag="home" if weekend or hour == 8 else "work")

    if back == 23:  # one missed day, so streaks look real
        pass
    else:
        event(medication, day + timedelta(hours=9, minutes=rng.randint(0, 25)), values=[(medicine, "Vitamin D"), (dose, 25)])

    # Monday, Wednesday and Saturday, without a miss lately (a goal streak); other days only now and then before this week.
    chance = (1 if back < 45 else 0.85) if weekday in (0, 2, 5) else 0.2 if back > 3 else 0
    if rng.random() < chance:
        label = {0: "Strength", 2: "Cardio", 5: "Cardio"}.get(weekday, rng.choice(("Flexibility", "Strength", "Other")))
        minutes = rng.randint(30, 70)
        values = [(kind, kinds[label]), (effort, rng.randint(2, 5))]
        if label == "Cardio":
            values.append((distance, round(minutes / 6.2, 1)))
        note = {"Cardio": "Easy run by the river", "Strength": "Upper body"}.get(label, "") if rng.random() < 0.5 else ""
        event(exercise, day + timedelta(hours=10 if weekend else 18, minutes=rng.randint(0, 20)), minutes, values,
              tag="outdoors" if label == "Cardio" else "gym", notes=note)

    if rng.random() < 0.85:
        score = max(2, min(5, round(rng.gauss(3.4 + (hours - 7.2) * 0.6, 0.6))))
        picked = rng.sample(("Calm", "Happy", "Energetic") if score >= 4 else ("Tired", "Anxious", "Calm"), rng.randint(1, 2))
        event(mood, day + timedelta(hours=17, minutes=rng.randint(0, 50)), source="FORM",
              values=[(mood_score, score)] + [(felt, feelings[f]) for f in picked])

event(exercise, NOW - timedelta(minutes=24), values=[(kind, kinds["Cardio"])], running=True)


# --- dashboards and goals ------------------------------------------------------------------------------------------

def t(name, **args):
    return {"type": MODEL + name, **args}


RECORDS, DURATION = t("ValueRef.Records"), t("ValueRef.RecordDuration")
WEEK, DAY = t("Dimension.Time", bucket="WEEK"), t("Dimension.Time", bucket="DAY")


def value_of(field_id):
    return t("ValueRef.FieldValueRef", fieldId=field_id)


def query(source, value, agg, by=(), days=30, **options):
    span = t("DateRange.RelativeDays", days=days) if days else t("DateRange.All")
    return json.dumps({"schemaVersion": 1, "sources": [source], "range": span,
                       "measures": [{"value": value, "agg": agg, "label": ""}], "groupBy": list(by), "options": options})


board = add("dashboard", name="Main", isDefault=1, layoutJson="{}", filtersJson="{}")
add("dashboard", CREATED + 1, name="Training", isDefault=0, layoutJson="{}", filtersJson="{}")


def goal(name, q, period, comparator, target):
    return add("goal", name=name, queryJson=q, period=period, comparator=comparator, target=float(target),
               startDate=(midnight - timedelta(days=DAYS - 3)).date().isoformat(), active=1, dashboardId=board)


workouts = goal("Work out 3 times a week", query(exercise, RECORDS, "COUNT", days=None), "WEEK", "AT_LEAST", 3)
goal("Take vitamin D every day", query(medication, RECORDS, "COUNT", days=None), "DAY", "AT_LEAST", 1)


def widget(title, viz, q, size="M", **appearance):
    add("widget", dashboardId=board, title=title, vizType=viz, queryJson=q, appearanceJson=json.dumps(appearance),
        size=size, position=len(tables["widget"]), schemaVersion=1)


widget("Average sleep", "KPI", query(sleep, DURATION, "AVERAGE"), "S")
widget("Average mood", "GAUGE", query(mood, value_of(mood_score), "AVERAGE"), "S",
       gaugeMin=1.0, gaugeMax=5.0, warnAt=3.0, badAt=2.0, higherIsWorse=False)
widget("Sleep per night", "LINE", query(sleep, DURATION, "AVERAGE", [DAY], boundaryMode="START"), target=7.5 * 3600)
widget("Workout time per week", "BAR", query(exercise, DURATION, "SUM", [WEEK, t("Dimension.SelectOption", fieldId=kind)], 84), pinRange=True)
widget("Workouts by type", "PIE", query(exercise, RECORDS, "COUNT", [t("Dimension.SelectOption", fieldId=kind)]), donut=True)
widget("Coffee by weekday and hour", "HEATMAP", query(coffee, RECORDS, "COUNT", [t("Dimension.Weekday"), t("Dimension.HourOfDay")]), "L")
widget("Weekly workouts", "GOAL_RING", query(exercise, RECORDS, "COUNT", days=None), "S", goalId=workouts)
widget("Coffees", "KPI", query(coffee, RECORDS, "COUNT"), "S")


def main(path):
    files = {f"tables/{name}.json": json.dumps(rows).encode() for name, rows in tables.items()}
    manifest = {
        "formatVersion": 1, "appVersion": "demo", "schemaVersion": SCHEMA_VERSION, "createdAt": ms(NOW), "deviceId": "demo",
        "rowCounts": {name: len(rows) for name, rows in tables.items()},
        "sha256": {name: hashlib.sha256(data).hexdigest() for name, data in files.items()},
    }
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in files.items():
            z.writestr(name, data)
        z.writestr("manifest.json", json.dumps(manifest))


if __name__ == "__main__":
    main(sys.argv[1])
