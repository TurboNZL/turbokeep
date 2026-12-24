#!/usr/bin/env python3
"""Uses the app on a running emulator as a person would, and checks on the server that it happened. Needs TK_TOKEN and the server on :47901."""
import base64, json, os, re, subprocess, sys, time, urllib.request, xml.etree.ElementTree as ET

APP = "turbonzl.turbokeep.compose"
TOKEN = os.environ["TK_TOKEN"]
os.makedirs("shots", exist_ok=True)

def api(method, path, body=None):
    r = urllib.request.Request("http://127.0.0.1:47901" + path, method=method, data=None if body is None else json.dumps(body).encode(),
                               headers={"Authorization": "Bearer " + TOKEN, "Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r))

def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True).stdout

def shot(name):
    open(f"shots/{name}.png", "wb").write(adb("exec-out", "screencap", "-p"))

def nodes():
    for _ in range(5):
        try:
            adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
            return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml")).iter("node"))
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(2)
    return []

def find(label, exact=False, tries=10):
    for _ in range(tries):
        for n in nodes():
            for have in (n.get("text", ""), n.get("content-desc", "")):
                if have == label or (not exact and label in have):
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                    return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(1.5)
    shot("missing")
    print([(n.get("text"), n.get("content-desc")) for n in nodes() if n.get("text") or n.get("content-desc")])
    sys.exit(f"nothing on screen says {label!r}")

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
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        shot("failed")
        sys.exit(1)

api("POST", "/api/notes", {"title": "Water the plants", "onList": True})
api("POST", "/api/notes", {"title": "Ring the dentist", "text": "Ask about Friday", "onList": True})
api("POST", "/api/notes", {"title": "Book flights", "onList": True, "pinned": True})

adb("shell", "monkey", "-p", APP, "-c", "android.intent.category.LAUNCHER", "1")
time.sleep(12)
shot("1-connect")
code = "KEEP1-" + base64.urlsafe_b64encode(json.dumps({"u": "http://10.0.2.2:47901", "t": TOKEN}).encode()).decode().rstrip("=")
tap("Pairing code")
type_(code)
back()  # the keyboard
tap("Pair", exact=True, wait=5)
find("Ring the dentist", exact=True)
shot("2-list")

tap("Add something")
type_("Buy milk")
adb("shell", "input", "keyevent", "66")
time.sleep(3)
back()
check("an item added on the phone is on the server", any(n["title"] == "Buy milk" for n in api("GET", "/api/notes?list=1")))
shot("3-added")

tap("Archive: Water the plants", wait=4)
check("a ticked item is archived", any(n["title"] == "Water the plants" for n in api("GET", "/api/notes?view=archived")))
shot("4-ticked")

tap("Ring the dentist", exact=True, wait=3)
shot("5-editor")
tap("Ask about Friday")
adb("shell", "input", "keyevent", "123")  # to the end
type_(" at noon")
time.sleep(3)
saved = next(n for n in api("GET", "/api/notes?list=1") if n["title"] == "Ring the dentist")
check(f"typing is saved by itself: {saved['text']!r}", saved["text"] == "Ask about Friday at noon")
back()
tap("Back", exact=True)

tap("Settings", exact=True)
shot("6-settings")
tap("Expressive", exact=True)
back()
find("Ring the dentist", exact=True)
shot("7-expressive")
tap("Ring the dentist", exact=True, wait=3)
shot("8-editor-expressive")
check("the app is still running", subprocess.run(["adb", "shell", "pidof", APP], capture_output=True).returncode == 0)
