"""Pictures and scrolling times of the gallery, made with the released kit and the new one."""
import os, re, subprocess, time, xml.etree.ElementTree as ET
os.makedirs("shots", exist_ok=True)
def adb(*a): return subprocess.run(["adb", *a], check=True, capture_output=True).stdout
def shot(n): open(f"shots/{n}.png", "wb").write(adb("exec-out", "screencap", "-p"))
def start(kit, *extra):
    app = f"turbonzl.gallery.{kit}"; adb("shell", "am", "force-stop", app)
    adb("shell", "am", "start", "-W", "-n", f"{app}/gallery.Main", *extra); time.sleep(6); return app
for kit in ("before", "after"): print(adb("install", "-r", f"out/{kit}.apk").decode())
adb("shell", "cmd", "uimode", "night", "yes")
def node(text):
    adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
    n = next(n for n in ET.fromstring(adb("exec-out", "cat", "/sdcard/u.xml")).iter("node") if n.get("text") == text)
    a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds"))); return (a + c) // 2, (b + d) // 2
for style in ("liquid", "expressive"):
    start("after", "--es", "cover", "lights", "--es", "style", style); at = {n: node(n) for n in ("Home", "Queue", "Settings")}
    def does(what, *a):
        adb("logcat", "-c"); adb("shell", "input", *map(str, a)); time.sleep(3)
        print("DOCK", style, what, re.findall(r"visit \d", adb("logcat", "-d", "-s", "DOCK").decode()))
    h, q, s = at["Home"], at["Queue"], at["Settings"]
    does("press the open page", "tap", *h); does("press another", "tap", *q); does("press it again", "tap", *q); does("and again", "tap", *q)
    does("hold it", "swipe", *q, *q, 1500); does("drag to another", "swipe", *q, *s, 700); does("a small drag on it", "swipe", s[0], s[1], s[0] - 60, s[1], 200)
raise SystemExit
for palette in ("purple", "purple-light"):
    for cover in ("bright", "dark", "lights"):
        for kit in ("before", "after"):
            start(kit, "--es", "cover", cover, "--es", "palette", palette)
            name = f"{palette}-{cover}-{kit}"; shot(name)
            adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
            n = next(n for n in ET.fromstring(adb("exec-out", "cat", "/sdcard/u.xml")).iter("node") if "Change the order" in n.get("content-desc", "") or n.get("text") == "My order")
            a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds"))); adb("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2)); time.sleep(9); shot(name + "-menu")
def hold(text, name, dx=0):
    x, y = node(text)
    adb("shell", "input", "motionevent", "DOWN", str(x), str(y))
    if dx:
        for i in range(1, 6): adb("shell", "input", "motionevent", "MOVE", str(x + dx * i // 5), str(y))
    time.sleep(2.5); shot(name); adb("shell", "input", "motionevent", "CANCEL", str(x), str(y)); time.sleep(1.5)
for kit in ("before", "after"):
    start(kit, "--es", "cover", "dark"); hold("Shuffle", f"held-{kit}", 90)
    start(kit, "--es", "style", "expressive"); shot(f"expressive-{kit}"); hold("Albums", f"expressive-held-{kit}")
for cover in ("dark", "bright"):
    start("after", "--es", "cover", cover); x, y = node("My order")
    adb("shell", f"(sleep 1; input tap {x} {y}; sleep 4; input tap {x} {y}) & screenrecord --time-limit 9 --bit-rate 16000000 /sdcard/r.mp4; wait")
    open(f"shots/rec-{cover}.mp4", "wb").write(adb("exec-out", "cat", "/sdcard/r.mp4"))
for turn in range(1):
    for kit in ("before", "after"):
        app = start(kit, "--es", "cover", "bright", "--es", "list", "1")
        for i in range(2): adb("shell", "input", "swipe", "540", "1700", "540", "500", "250"); time.sleep(1)
        adb("shell", "dumpsys", "gfxinfo", app, "reset")
        for i in range(8): adb("shell", "input", "swipe", "540", "1700", "540", "500", "250"); time.sleep(1.2)
        out = adb("shell", "dumpsys", "gfxinfo", app, "framestats").decode()
        # the app's own work for each picture: from the start of input to handing it to the drawing thread, and that thread's work until the commands are out
        rows = [list(map(int, l.split(",")[:-1])) for l in out.splitlines() if re.match(r"^0,\d+", l)]
        head = next(l for l in out.splitlines() if l.startswith("Flags,")).split(",")
        i = head.index
        ui = sorted((r[i("SyncQueued")] - r[i("HandleInputStart")]) / 1e6 for r in rows); cpu = sorted((r[i("SwapBuffers")] - r[i("SyncStart")]) / 1e6 for r in rows)
        pc = [l.strip() for l in out.splitlines() if re.match(r"\s*(Total frames|50th p|90th p|95th p)", l)][:4]
        print("MEASURE", kit, "pictures", len(rows), "app ms", ui[len(ui)//2], ui[len(ui)*9//10], "drawing thread ms", cpu[len(cpu)//2], cpu[len(cpu)*9//10], pc)
        shot(f"list-{kit}")
