"""Takes the README and manual screenshots on a headless emulator. Run it with `make screenshots`.

Usage: capture.py APK OUTPUT_DIR. Every screen is visited once and saved in the light and the dark theme. Controls are found by their
English label, so a renamed label stops the run with a message; update the steps in `visit` to match.
"""
import os
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

import demo_data

BACKUP = "demo-backup.zip"
WORK = tempfile.mkdtemp()


def fail(message):
    try:
        shot(os.path.join(sys.argv[2], "failure.png"))
        message += " (see failure.png in the output folder)"
    except Exception:
        pass
    sys.exit(f"screenshots: {message}")


def adb(*args, check=True, timeout=60, binary=False):
    r = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if check and r.returncode:
        sys.exit(f"screenshots: adb {' '.join(args)} failed: {r.stderr.decode()}{r.stdout.decode()}")
    return r.stdout if binary else r.stdout.decode(errors="replace").strip()


def setup(*args, timeout=180):
    """An adb command that is safe to repeat: right after boot, a busy machine drops connections."""
    for _ in range(6):
        try:
            if subprocess.run(["adb", *args], capture_output=True, timeout=timeout).returncode == 0:
                return
        except subprocess.TimeoutExpired:
            pass
        time.sleep(5)
        subprocess.run(["adb", "wait-for-device"], timeout=240)
    sys.exit(f"screenshots: adb {' '.join(args)} kept failing")


def shell(command, **kw):
    return adb("shell", command, **kw)


def wait(what, seconds, ready):
    end = time.time() + seconds
    while time.time() < end:
        value = ready()
        if value:
            return value
        time.sleep(0.5)
    fail(f"timed out waiting for {what}")


def nodes():
    """(label, bounds) of everything on screen; a label is a text or a content description."""
    problem = "could not read the screen"
    for _ in range(8):
        shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml", check=False)
        xml = shell("cat /sdcard/ui.xml 2>/dev/null", check=False)
        if not xml.startswith("<?xml"):
            continue
        found = []
        for n in ET.fromstring(xml).iter("node"):
            box = tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))
            found += [(label, box) for label in (n.get("text"), n.get("content-desc")) if label]
        errors = [t for t, _ in found if t == "Source changed" or "keeps stopping" in t or "isn't responding" in t]
        if not errors:
            return found
        problem = f'the screen says "{errors[0]}"'  # can pass by itself while a slow machine is still loading
        for text, (x1, y1, x2, y2) in found:
            if text == "Wait":
                shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
        time.sleep(3)
    fail(problem)


def find(label, last=False):
    hits = [box for text, box in nodes() if text == label]
    return hits[-1 if last else 0] if hits else None


def tap(label, seconds=20, last=False):
    x1, y1, x2, y2 = wait(f'"{label}"', seconds, lambda: find(label, last))
    shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
    time.sleep(0.8)


def type_word(word):
    """Types into the focused field, checking the result: a busy emulator can drop or repeat keys."""
    for _ in range(5):
        for letter in word:
            shell(f"input text {letter}")
        time.sleep(1)
        if find(word):
            return
        shell("input keyevent KEYCODE_MOVE_END" + " KEYCODE_DEL" * 2 * len(word))
    fail(f'could not type "{word}"')


def see(label, seconds=20):
    wait(f'"{label}"', seconds, lambda: find(label))


def scroll(times=1):
    for _ in range(times):
        shell("input swipe 360 1150 360 350 400")
        time.sleep(0.8)


def settle():
    """Waits until the status bar stops moving: a timer notification animates it for a few seconds."""
    def top():
        return adb("exec-out", "screencap", binary=True)[:720 * 4 * 90]  # raw pixels, about the first 90 rows

    last, same = top(), 0
    for _ in range(30):
        time.sleep(0.7)
        now = top()
        same = same + 1 if now == last else 0
        if same == 3:
            return
        last = now
    fail("the status bar keeps changing")


def shot(path):
    data = adb("exec-out", "screencap", "-p", binary=True)
    with open(path, "wb") as f:
        f.write(data)


def boot():
    log = open(os.path.join(WORK, "emulator.log"), "w")
    subprocess.Popen(
        [os.path.join(os.environ["ANDROID_HOME"], "emulator", "emulator"), "-avd", "screenshots", "-no-window", "-no-audio", "-no-boot-anim", "-no-snapshot", "-no-metrics",
         "-gpu", "swiftshader_indirect", "-timezone", "UTC", "-memory", "3072", "-cores", "4"],
        stdout=log, stderr=subprocess.STDOUT)
    adb("wait-for-device", timeout=240)
    wait("the emulator to boot", 240, lambda: shell("getprop sys.boot_completed", check=False) == "1")
    setup("root")
    time.sleep(3)
    setup("shell", "test $(id -u) = 0 && pm path android && ls /sdcard/Download")  # root, services and storage are up


def set_clock():
    shell(f"date {demo_data.NOW:%m%d%H%M%Y.%S}")


def prepare(apk):
    set_clock()
    for command in (
        "settings put global auto_time 0",
        "wm size 720x1560",
        "wm density 280",
        "settings put global window_animation_scale 0",
        "settings put global transition_animation_scale 0",
        "settings put global animator_duration_scale 0",
        "settings put system time_12_24 24",
        "settings put global sysui_demo_allowed 1",
    ):
        shell(command)
    setup("install", "-r", "-g", apk)
    backup = os.path.join(WORK, BACKUP)
    demo_data.main(backup)
    setup("push", backup, f"/sdcard/Download/{BACKUP}")


def status_bar():
    demo = "am broadcast -a com.android.systemui.demo -e command "
    for command in ("enter", f"clock -e hhmm {demo_data.NOW:%H%M}", "battery -e level 100 -e plugged false",
                    "network -e wifi show -e level 4 -e fully true -e mobile hide", "notifications -e visible false"):
        shell(demo + command)


def launch(package):
    shell(f"am force-stop {package}")
    set_clock()  # again each time, so that it does not drift from the status bar and the demo data
    shell(f"am start -W -n {package}/app.event_scope.MainActivity")
    time.sleep(2)


def restore(package):
    launch(package)
    tap("Settings")
    tap("Restore from file")
    time.sleep(2)
    if not find(BACKUP):  # the picker may open on "Recent"
        tap("Show roots")
        tap("Downloads", last=True)
    tap(BACKUP)
    tap("Type RESTORE to confirm")
    type_word("RESTORE")
    tap("Replace my data")
    see("Data restored.", 60)


def visit(package, save):
    """Opens each screen from a fresh start and calls save(name)."""
    launch(package)
    see("Average sleep", 40)
    time.sleep(6)  # the timer notification appears, and its status bar animation ends
    save("dashboard")
    scroll(3)
    save("dashboard-charts", lambda: scroll(3))  # some of the scrolling is lost when the theme changes

    tap("Record")
    see("All event types")
    save("record", lambda: tap("Record"))  # the sheet closes when the theme changes
    tap("Exercise", last=True)
    see("Log event")
    save("event-form")

    launch(package)
    tap("Events")
    time.sleep(1)
    save("events")
    tap("Definitions")
    tap("Exercise")
    see("Edit event type")
    save("event-type")

    launch(package)
    tap("Work out 3 times a week")
    see("Goal")
    save("goal")

    launch(package)
    tap("Edit")
    scroll(6)
    tap("Add widget")
    tap("Sleep")
    tap("Next")
    tap("Next")
    tap("Week")
    time.sleep(1)
    save("widget-editor")

    launch(package)
    tap("Settings")
    see("Restore from file")
    save("settings")
    scroll(1)
    tap("Automation and NFC")
    see("Intent API")
    save("automation")


def main(apk, out):
    os.makedirs(out, exist_ok=True)
    aapt = os.path.join(os.environ["ANDROID_HOME"], "build-tools", "36.0.0", "aapt2")
    package = subprocess.check_output([aapt, "dump", "packagename", apk], text=True).strip()
    print("booting the emulator", flush=True)
    boot()
    prepare(apk)
    restore(package)
    status_bar()
    themes = ["light", "dark"]
    shell("cmd uimode night no")

    def save(name, restore_state=None):
        """Saves the screen in the current theme, then in the other one, which stays on for the next screen."""
        for i, theme in enumerate(themes):
            if i:
                shell(f"cmd uimode night {'yes' if theme == 'dark' else 'no'}")
                time.sleep(2)
                if restore_state:
                    restore_state()
            settle()
            shot(os.path.join(out, f"{name}-{theme}.png"))
        themes.reverse()
        print(name, flush=True)

    visit(package, save)
    adb("emu", "kill", check=False)


if __name__ == "__main__":
    main(*sys.argv[1:])
