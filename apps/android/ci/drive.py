#!/usr/bin/env python3
"""Uses the app on a running emulator as a person would, and checks on the server that it happened. Needs TK_TOKEN and the server on :47901."""
import base64, json, os, re, struct, subprocess, sys, time, urllib.request, xml.etree.ElementTree as ET

APP = "turbonzl.turbokeep.android"
CODE = "app.turbokeep.android"
TOKEN = os.environ["TK_TOKEN"]
os.makedirs("shots", exist_ok=True)

def api(method, path, body=None):
    r = urllib.request.Request("http://127.0.0.1:47901" + path, method=method, data=None if body is None else json.dumps(body).encode(),
                               headers={"Authorization": "Bearer " + TOKEN, "Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r))

def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True).stdout

def no_crash(where):
    log = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True).stdout
    if APP in log:
        # the app is minified: its own mapping turns the names back
        retrace = os.path.join(os.environ.get("ANDROID_HOME", ""), "cmdline-tools/latest/bin/retrace")
        text = re.sub(r"^.*AndroidRuntime: ?", "", log, flags=re.M)
        if os.path.exists("out/mapping.txt") and os.path.exists(retrace):
            text = subprocess.run([retrace, "out/mapping.txt"], input=text, capture_output=True, text=True).stdout or text
        print(f"CRASH before or at {where}")
        print("\n".join("CRASH " + l for l in text.splitlines()[:70]))
        sys.exit(1)

def shot(name):
    no_crash(name)
    open(f"shots/{name}.png", "wb").write(adb("exec-out", "screencap", "-p"))

def recovers(wait):
    """Android says the app hangs. It gets one minute to come back by itself, and says how long it took; not coming back is a failure."""
    print("note Android called the app hanging")
    at = time.time()
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", wait.get("bounds")))
    while time.time() - at < 60:
        adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
        time.sleep(5)
        focus = adb("shell", "dumpsys", "window").decode(errors="replace")
        if "Application Not Responding" not in re.search(r"mCurrentFocus=.*", focus).group(0):
            print(f"note it was back after {time.time() - at:.0f} s")
            return True
    return False

def nodes():
    for _ in range(5):
        try:
            adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
            seen = list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml")).iter("node"))
            if any("isn't responding" in n.get("text", "") for n in seen) and recovers(next(n for n in seen if n.get("text") == "Wait")):
                continue
            return seen
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(2)
    return []

def hanging():
    """When Android says the app hangs: what its own thread, and the one that draws, were doing."""
    if not any("isn't responding" in n.get("text", "") for n in nodes()):
        return
    adb("root"); time.sleep(3); adb("wait-for-device")
    trace = adb("shell", "cat $(ls -t /data/anr/* | head -1)").decode(errors="replace")
    for thread, many in (('"main"', 45), ('"RenderThread"', 40)):
        at = trace.find(thread)
        for l in trace[at:at + 7000].splitlines()[:many]:
            print("CRASH " + l[:220])
    for l in subprocess.run(["adb", "logcat", "-d"], capture_output=True, text=True).stdout.splitlines():
        if "ANR in" in l or "Skipped" in l or "Davey" in l or "Displayed " + APP in l:
            print("CRASH " + l[:230])

def find(label, exact=False, tries=10):
    for _ in range(tries):
        for n in nodes():
            for have in (n.get("text", ""), n.get("content-desc", "")):
                if have == label or (not exact and label in have):
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                    return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(1.5)
    hanging()
    shot("missing")
    print([(n.get("text"), n.get("content-desc")) for n in nodes() if n.get("text") or n.get("content-desc")])
    sys.exit(f"nothing on screen says {label!r}")

def on_screen(label):
    return any(label in (n.get("text"), n.get("content-desc")) for n in nodes())

def tap(label, exact=False, wait=2.0):
    x, y = find(label, exact)
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(wait)

def type_(text):
    # in pieces: a long string typed in one go arrives cut short on the emulator
    for i in range(0, len(text), 16):
        adb("shell", "input", "text", text[i:i + 16].replace(" ", "%s"))
        time.sleep(0.6)
    time.sleep(1.5)

def back():
    adb("shell", "input", "keyevent", "4")
    time.sleep(2)

def check(what, ok):
    no_crash(what)
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        hanging()
        shot("failed")
        sys.exit(1)

def titles(query="list=1"):
    return [n["title"] for n in api("GET", "/api/notes?" + query)]

def start(*args, wait=3.0):
    adb("shell", "am", "start", *args)
    time.sleep(wait)

def launch(wait=8.0):
    start("-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", f"{APP}/{CODE}.MainActivity", wait=wait)

def swipe_up():
    adb("shell", "input", "swipe", "540", "1500", "540", "700", "400")
    time.sleep(1.5)

for body in [{"title": "Long story", "text": "It begins. " + "And then some more of it. " * 60 + "The very end.", "onList": True, "percentDone": 0.4},
             {"title": "Water the plants", "onList": True}, {"title": "Ring the dentist", "text": "Ask about Friday", "onList": True, "dueDate": "2030-01-05T12:00:00.000Z"},
             {"title": "Book flights", "onList": True, "pinned": True}, {"title": "Sales figures", "text": "# Up\n\n- north **12%**\n- south 3%", "noteType": "markdown", "onList": False, "tags": ["work.reports"]},
             {"title": "Paint the fence", "onList": True, "tags": ["home"]}, {"title": "Old idea", "onList": False, "trashed": True}]:
    api("POST", "/api/notes", body)
api("PATCH", "/api/tags", {"title": "work.reports", "emoji": "📈", "color": "2f80ed"})
api("PATCH", "/api/tags", {"title": "home", "emoji": "🏡", "color": "2fb344"})

# ---- the update: the released app, signed in, then this one over it ----
if len(sys.argv) > 2:
    adb("install", "-r", sys.argv[2])
    prefs = f'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><string name="serverUrl">http://10.0.2.2:47901</string><string name="token">{TOKEN}</string><long name="lastUpdateCheck" value="9999999999999" /></map>'
    open("/tmp/turbokeep.xml", "w").write(prefs)
    adb("root"); time.sleep(3); adb("wait-for-device")
    owner = adb("shell", "stat", "-c", "%u:%g", f"/data/data/{APP}").decode().strip()
    adb("push", "/tmp/turbokeep.xml", "/data/local/tmp/turbokeep.xml")
    adb("shell", f"mkdir -p /data/data/{APP}/shared_prefs && cp /data/local/tmp/turbokeep.xml /data/data/{APP}/shared_prefs/ && chown -R {owner} /data/data/{APP}/shared_prefs && restorecon -R /data/data/{APP}")
    adb("install", "-r", sys.argv[1])
    launch(12)
    check("after updating the released app, it is still signed in", find("Ring the dentist", exact=True) is not None)
    shot("0-updated")
    adb("uninstall", APP)
adb("install", "-r", sys.argv[1])

adb("shell", "cmd", "uimode", "night", "yes")

# ---- pairing, by the link a QR code holds ----
launch(10)
shot("1-connect")
check("the first screen has its one button", on_screen("Scan the code"))
tap("Where do I find it?", exact=True, wait=3)
shot("1-where")
back()
tap("Type the code instead", exact=True, wait=3)
tap("The code", exact=True)
type_("hello")
back()  # the keyboard
tap("Connect", exact=True, wait=2)
shot("1-wrong-code")
check("a wrong code says so", on_screen("This isn't a TurboKeep code. They start with KEEP1."))
tap("Other ways to connect", exact=True, wait=3)
shot("1-other")
check("the address and the password are behind Other ways to connect", on_screen("Username"))
back()
tap("Scan the code", exact=True, wait=5)
if any("While using the app" == n.get("text") for n in nodes()):
    tap("While using the app", exact=True, wait=5)
window = adb("shell", "dumpsys", "window").decode(errors="replace")
shot("1-scan")
check("the button opens the camera", "CaptureActivity" in re.search(r"mCurrentFocus=.*", window).group(0))
x, y = struct.unpack(">II", open("shots/1-scan.png", "rb").read()[16:24])
check("the camera does not turn the phone sideways", y > x)
back(); time.sleep(2)
check("leaving the camera leads back", on_screen("Scan the code"))
dead = "KEEP1-" + base64.urlsafe_b64encode(json.dumps({"u": "http://10.0.2.2:1", "t": "tk_x"}).encode()).decode().rstrip("=")
start("-a", "android.intent.action.VIEW", "-d", f"'turbokeep://pair?code={dead}'")
tap("Connect", exact=True, wait=5)
shot("1-failed")
check("nothing there: it says so in plain words", on_screen("TurboKeep didn't answer. Is it switched on, and is this phone online?") and on_screen("Try again"))
tap("Details", exact=True, wait=2)
shot("1-failed-details")
back()
check("Back leads to the start", on_screen("Scan the code"))
code = api("POST", "/api/pair", {"address": "http://10.0.2.2:47901"})["code"]
start("-a", "android.intent.action.VIEW", "-d", f"'turbokeep://pair?code={code}'")
shot("2-pair")
tap("Connect", exact=True, wait=1)
shot("2-in")
find("Ring the dentist", exact=True)
time.sleep(4)
shot("3-home")
# nobody chose a look: it opened in the one the first screen showed last. From here on it is always the same one
adb("root"); time.sleep(3); adb("wait-for-device")
kept = f"/data/data/{APP}/shared_prefs/turbokeep.xml"
style = re.search(r'<string name="style">(\w+)</string>', adb("shell", "cat", kept).decode())
check(f"the look it came in with is kept: {style and style.group(1)}", style is not None)
adb("shell", "am", "force-stop", APP)
adb("shell", f"sed 's|<string name=\"style\">[a-z]*<|<string name=\"style\">liquid<|' {kept} > /data/local/tmp/k.xml && cat /data/local/tmp/k.xml > {kept}")

# ---- starting cold: how long, and does it ever hang? ----
times = []
for _ in range(5):
    adb("shell", "am", "force-stop", APP)
    time.sleep(1)
    out = adb("shell", "am", "start", "-W", "-n", f"{APP}/{CODE}.MainActivity").decode()
    times.append(int(re.search(r"TotalTime: (\d+)", out).group(1)))
    time.sleep(6)
    check("a cold start shows the list and does not hang", on_screen("Ring the dentist"))
print(f"ok   cold starts on this emulator (no graphics card): {times} ms")

# ---- the list ----
tap("Add something")
type_("Buy milk")
adb("shell", "input", "keyevent", "66")
time.sleep(3)
back()
check("an item added on the phone is on the server", "Buy milk" in titles())
tap("Archive: Water the plants", wait=4)
check("a ticked item is archived", "Water the plants" in titles("view=archived"))
tap("Undo", exact=True, wait=3)
check("undo brings it back to the list", "Water the plants" in titles())
tap("Add something")
time.sleep(1)
shot("4-adding")
type_("Never mind")
tap("Stop adding", exact=True, wait=3)
check("the cross does not add what was typed", "Never mind" not in titles() and on_screen("Not added"))
find("New", exact=True)
x, y = find("Paint the fence", exact=True)
tap("Add something")
type_("Sweep the yard")
adb("shell", "input", "tap", str(x), str(y))
time.sleep(4)
check("tapping beside the box adds it", "Sweep the yard" in titles())
api("DELETE", "/api/notes/" + next(n["id"] for n in api("GET", "/api/notes?list=1") if n["title"] == "Sweep the yard"))
adb("shell", "am", "force-stop", APP); launch(6)

def keyboard():
    return "mInputShown=true" in adb("shell", "dumpsys", "input_method").decode(errors="replace")
tap("Settings", exact=True, wait=3)
tap("New", exact=True, wait=4)
check("New in Settings goes to the add box with the keyboard up", keyboard() and on_screen("Stop adding"))
tap("Stop adding", exact=True, wait=3)

def film(name, x, y, hold=0):
    """a tap (or a hold) and what the screen shows right after it, picture after picture"""
    press = f"input swipe {x} {y} {x} {y} {hold}" if hold else f"input tap {x} {y}"
    adb("shell", f"({press}) & for i in 0 1 2 3 4 5 6 7; do screencap -p /sdcard/f$i.png; done; wait")
    for i in range(8):
        open(f"shots/{name}-{i}.png", "wb").write(adb("exec-out", "cat", f"/sdcard/f{i}.png"))
    time.sleep(1.5)

def double_tap(label):
    x, y = find(label, exact=True)
    adb("shell", f"input tap {x} {y} & sleep 0.13; input tap {x} {y}; wait")
    time.sleep(2.5)

tap("Ring the dentist", exact=True)
check("one tap opens nothing", not on_screen("Back"))
for _ in range(4):  # the emulator does not always get the second tap in on time
    double_tap("Ring the dentist")
    if on_screen("Back"):
        break
check("a double tap opens the editor", on_screen("Back"))
tap("Back", exact=True)
x, y = find("Buy milk", exact=True)
adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "900")
time.sleep(1.5)
check("holding an item opens its menu", any(on_screen("Move to the bin") for _ in range(4)))  # a slow emulator is still fading the last rows in
shot("4-hold-menu")
film("film-shut", 20, 1500)

def record(name, *taps):
    """a real recording, for what is over too soon for screen pictures: the glass on its way out of its button"""
    press = "; sleep 1.5; ".join(f"input tap {x} {y}" for x, y in taps)
    adb("shell", f"(sleep 1; {press}) & screenrecord --time-limit {2 + 3 * len(taps)} --bit-rate 16000000 /sdcard/r.mp4; wait")
    open(f"shots/{name}.mp4", "wb").write(adb("exec-out", "cat", "/sdcard/r.mp4"))
    time.sleep(1)
record("rec-dots", find("More for Paint the fence", exact=True), (20, 1500))
record("rec-order", find("Change the order", exact=True), (20, 1500))
film("film-dots", *find("More for Paint the fence", exact=True))
shot("4-dots-menu")
back()
check("Back closes the menu and nothing else", not on_screen("Move to the bin") and on_screen("Buy milk"))
film("film-order", *find("Change the order", exact=True))
shot("4-order-menu")
back()
at = find("Change the order", exact=True)
def press(p): adb("shell", "input", "tap", str(p[0]), str(p[1])); time.sleep(1.5)
press(at); check("the order menu opens", on_screen("Title"))
press(at); check("a tap where the button was closes the menu", not on_screen("Title"))
adb("shell", "settings", "put", "global", "animator_duration_scale", "0"); time.sleep(1)
press(at); check("with motion switched off the menu opens", on_screen("Title")); shot("4-order-still")
press(at); check("and closes", not on_screen("Title") and on_screen("Change the order"))
adb("shell", "settings", "put", "global", "animator_duration_scale", "1"); time.sleep(1)
press(at)
tap("Title", exact=True)
order = lambda: [t for _, t in sorted((find(t, exact=True)[1], t) for t in ("Paint the fence", "Ring the dentist"))]
check("sorted by title, A to Z", order() == ["Paint the fence", "Ring the dentist"])
shot("4-sorted")
tap("A to Z: turn round", exact=True)
check("the arrow turns the order round", order() == ["Ring the dentist", "Paint the fence"])
tap("Change the order", exact=True)
tap("My order", exact=True)
was = order()
tap("Top to bottom: turn round", exact=True)
check("your own order can be turned round", order() == was[::-1])
tap("Bottom to top: turn round", exact=True)
check("and back again", order() == was)

# ---- swiping an item ----
def swipe(label, dx):
    x, y = find(label, exact=True)
    x = 300 if dx > 0 else 800
    adb("shell", "input", "swipe", str(x), str(y), str(x + dx), str(y), "350")
    time.sleep(4)
x, y = find("Buy milk", exact=True)
adb("shell", "input", "motionevent", "DOWN", "300", str(y))
for i in range(1, 9):
    adb("shell", "input", "motionevent", "MOVE", str(300 + 45 * i), str(y))
time.sleep(1)
shot("5-swiping")
adb("shell", "input", "motionevent", "UP", "660", str(y))
time.sleep(4)
check("swiping to the right archives", "Buy milk" in titles("view=archived"))
tap("Undo", exact=True, wait=3)
swipe("Buy milk", -500)
check("swiping to the left moves to the bin", "Buy milk" in titles("view=trashed"))
tap("Undo", exact=True, wait=3)
swipe("Buy milk", 90)
check("a short swipe does nothing", "Buy milk" in titles())

before = titles()
x1, y1 = find("Move Ring the dentist"); x2, y2 = find("Move Paint the fence")
adb("shell", "input", "draganddrop", str(x1), str(y1), str(x2), str(y2 + (60 if y2 > y1 else -60)), "2500")
time.sleep(4)
after = titles()
shot("5-dragged")
check("holding the grip does not open the menu", not any(n.get("text") == "Pin to the top" for n in nodes()))
check(f"dragging changes the order on the server: {before} -> {after}", before != after and sorted(before) == sorted(after) and after[0] == "Book flights")

# ---- tags, search, the other pages ----
tap("Tags", exact=True)
shot("6-tags")
tap("Show all", exact=True, wait=3)
shot("6-tags-all")
check("Show all makes the tags a screen of their own", on_screen("Back") and not on_screen("Show all"))
tap("Back", exact=True, wait=3)
check("and Back leaves it", not on_screen("Back") and on_screen("Buy milk"))
tap("Tags", exact=True)
find("– reports"); time.sleep(2)  # the sheet has to have come to rest, or the swipe starts where it was
y = find("– reports")[1]
# far and slow: this emulator loses the end of a quick swipe, and half a second of 900 px got only just past the quarter at which the sheet opens
adb("shell", "input", "swipe", "540", str(y), "540", str(y - 1500), "1500")
time.sleep(3)
check("pulling the tags up does the same", on_screen("Back"))
back()
tap("Tags", exact=True)
tap("– reports", wait=4)
find("Sales figures", exact=True)
shot("7-tag")
back()
tap("Search Home")
type_("fence")
adb("shell", "input", "keyevent", "66")
time.sleep(4)
find("Paint the fence", exact=True)
shot("8-search")
back()
check("Back leaves the search", not any(n.get("text") == "Search" for n in nodes()))
tap("Bin", exact=True, wait=4)
find("Old idea", exact=True)
shot("9-bin")
tap("Archive", exact=True, wait=3)
tap("Home", exact=True, wait=3)

# ---- the glass bar: down on Home, across to Settings, up there ----
def slide(a, b, name=None):
    (xa, ya), (xb, yb) = find(a, exact=True), find(b, exact=True)
    adb("shell", "input", "motionevent", "DOWN", str(xa), str(ya))
    for i in range(1, 9):
        adb("shell", "input", "motionevent", "MOVE", str(xa + (xb - xa) * i // 8), str(ya))
    if name:
        shot(name)
    adb("shell", "input", "motionevent", "UP", str(xb), str(ya))
    time.sleep(3)
slide("Home", "Settings", "9-dock-held")
check("sliding along the bar opens the page it is let go on", on_screen("Appearance"))
slide("Bin", "Archive")  # starts away from the lens, which is on Settings
check("the bar can be dragged from anywhere", on_screen("Old Tasks") or on_screen("Nothing archived here."))
tap("Home", exact=True, wait=3)

# ---- a long note is whole at once, also with the server gone ----
start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/home", wait=5)
adb("shell", "svc", "wifi", "disable"); adb("shell", "svc", "data", "disable")
time.sleep(4)
swipe_up()
tap("Edit Long story", wait=2)
check("a long note opens whole without the server", any("The very end." in n.get("text", "") for n in nodes()))
adb("shell", "svc", "wifi", "enable"); adb("shell", "svc", "data", "enable")
time.sleep(12)
shot("10-long")
tap("Back", exact=True)

# ---- the editor ----
tap("Edit Ring the dentist", wait=3)
shot("10-editor")
tap("Due 5 Jan 2030", exact=True)
shot("10-date")
tap("Cancel", exact=True)
tap("Ask about Friday")
film("film-more", *find("More", exact=True))
shot("10-more-keyboard")
back()  # puts the keyboard away
back()
tap("Ask about Friday")  # the keyboard again: letters sent without it arrive out of order
adb("shell", "input", "keyevent", "123")  # to the end
type_(" at noon")
time.sleep(3)
saved = next(n for n in api("GET", "/api/notes?list=1") if n["title"] == "Ring the dentist")
check(f"typing is saved by itself: {saved['text']!r}", saved["text"] == "Ask about Friday at noon")
back()
tap("Back", exact=True)
note = next(n for n in api("GET", "/api/notes?tag=work") if n["title"] == "Sales figures")["id"]
start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", f"/home/{note}", wait=5)
find("north")
shot("11-markdown")
tap("Back", exact=True)

# ---- the colour stays the one you chose when the phone turns light ----
def corner():
    """the accent on screen, as (r, g, b), from the app's own note of what it wears"""
    look = adb("shell", f"cat /data/data/{APP}/shared_prefs/turbokeep.xml").decode()
    return re.search(r"accent&quot;:&quot;(#\w+)", look).group(1), re.search(r"bg&quot;:&quot;(#\w+)", look).group(1)
tap("Settings", exact=True, wait=3)
def swatch(name):
    # clear of the bars at both ends of the screen
    for _ in range(6):
        y = find(name, exact=True)[1]
        if 500 < y < 1800:
            break
        adb("shell", "input", "swipe", "20", "1300", "20", str(1300 - max(-500, min(500, y - 1200))), "600")
        time.sleep(1.5)
    tap(name, exact=True)
swatch("Red")
if "true" not in re.search(r'name="follow" value="(\w+)"', adb("shell", f"cat /data/data/{APP}/shared_prefs/turbokeep.xml").decode()).group(1):
    tap("Follow my phone", wait=3)
dark = corner()
adb("shell", "cmd", "uimode", "night", "no")
time.sleep(5)
light = corner()
shot("12-light")
adb("shell", "cmd", "uimode", "night", "yes")
time.sleep(5)
pal = {x["accent"] + x["bg"]: x["id"] for x in json.load(open("apps/android/kit/src/main/assets/palettes.json"))}
worn = [pal.get("".join(x)) for x in (dark, light, corner())]
check(f"following the phone's light or dark keeps the colour: {worn}", worn == ["red", "red-light", "red"])
swatch("Purple")
start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/home")
tap("Settings", exact=True, wait=3)
shot("12-settings")
tap("Items", exact=True, wait=3)
tap("To the right: Archive")
shot("12-pick")
back()
tap("Appearance", exact=True)
start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/home")
shot("12-liquid-dark")
tap("Edit Ring the dentist", wait=3)
shot("12-liquid-dark-editor")
tap("Back", exact=True)
start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/settings")
for i, style in enumerate(["Expressive", "Groove", "Jam", "Play", "Wired"]):
    tap(style, exact=True)
    start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/home")
    shot(f"13-{style.lower()}")
    if style == "Expressive":
        tap("Add something")
        shot("13-expressive-adding")
        tap("Stop adding", exact=True)
        back() if on_screen("Stop adding") else None
        tap("Edit Ring the dentist", wait=3)
        shot("13-expressive-editor")
        tap("Back", exact=True)
        tap("Bin", exact=True, wait=3)
        shot("13-expressive-bin")
        tap("Archive", exact=True, wait=3)
        shot("13-expressive-empty")
        tap("Tags", exact=True)
        shot("13-expressive-tags")
        back()
        tap("Settings", exact=True, wait=3)
        shot("13-expressive-settings")
        tap("Items", exact=True, wait=3)
        shot("13-expressive-items")
        tap("Appearance", exact=True)
        start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/home")
    if style == "Expressive":
        swipe_up()
        shot("13-expressive-scrolled")
        start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/settings")
        start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/home")
    x, y = find("Buy milk", exact=True)
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "900")
    time.sleep(1.5)
    shot(f"13-{style.lower()}-menu")
    back()
    start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/settings")
swipe_up()
swipe_up()
swipe_up()
x1, y1 = find("Move Archive"); x2, y2 = find("Move Bin")
adb("shell", "input", "swipe", str(x1 + 200), str(y1), str(x1 + 200), str(y1 - 160), "250")
time.sleep(1.5)
check("a finger that scrolls past does not move the pages", find("Move Archive")[1] < find("Move Bin")[1])
x1, y1 = find("Move Archive"); x2, y2 = find("Move Bin")
adb("shell", "input", "draganddrop", str(x1), str(y1), str(x2), str(y2 + 20), "1500")
time.sleep(2)
shot("13-pages")
check("the pages can be dragged into another order", find("Move Bin")[1] < find("Move Archive")[1])
start("-n", f"{APP}/{CODE}.MainActivity", "--es", "path", "/settings?tab=app", wait=4)
tap("Test connection", exact=True, wait=4)
find("Connected as tester")
shot("14-this-app")

# ---- share into it, and the widgets' own window ----
start("-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", "'Shared from elsewhere'", "-n", f"{APP}/{CODE}.QuickAddActivity")
shot("15-share")
tap("Add", exact=True, wait=5)
check("shared text is on the list", "Shared from elsewhere" in titles())
start("-n", f"{APP}/{CODE}.WidgetSettingsActivity")
shot("16-widget-settings")
back()

# ---- a token taken away on the server: asks to pair again, and remembers the address ----
for t in api("GET", "/api/tokens"):
    if t["name"] == "Paired device":
        api("DELETE", "/api/tokens/" + t["id"])
adb("shell", "am", "force-stop", APP)
launch(8)
find("signed out")
shot("17-signed-out")
tap("Type the code instead", exact=True, wait=3)
tap("Other ways to connect", exact=True, wait=3)
find("http://10.0.2.2:47901")
shot("17-signed-out-other")
no_crash("the end")
print("ok   nothing crashed")
