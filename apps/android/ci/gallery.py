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
def boxes():
    adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
    return [n for n in ET.fromstring(adb("exec-out", "cat", "/sdcard/u.xml")).iter("node") if n.get("class") == "android.widget.EditText"]
start("after", "--es", "cover", "lights"); bs = boxes(); print("BOXES", [(b.get("text"), b.get("content-desc")) for b in bs])
a, b, c, d = map(int, re.findall(r"\d+", bs[-1].get("bounds"))); adb("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2)); time.sleep(3)
def state(when): print("FOCUS", when, "keyboard", re.findall(r"mInputShown=\w+", adb("shell", "dumpsys", "input_method").decode())[:1], "fields in focus", [(x.get("text"), x.get("content-desc")) for x in boxes() if x.get("focused") == "true"])
state("typing"); adb("shell", "input", "text", "8"); time.sleep(1); shot("typing"); adb("shell", "input", "keyevent", "66"); time.sleep(4); state("done"); shot("done")
raise SystemExit
for palette in ("purple", "purple-light"):
    for cover in ("bright", "dark", "lights"):
        for kit in ("before", "after"):
            start(kit, "--es", "cover", cover, "--es", "palette", palette)
            name = f"{palette}-{cover}-{kit}"; shot(name)
            adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
            n = next(n for n in ET.fromstring(adb("exec-out", "cat", "/sdcard/u.xml")).iter("node") if "Change the order" in n.get("content-desc", "") or n.get("text") == "My order")
            a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds"))); adb("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2)); time.sleep(9); shot(name + "-menu")
def node(text):
    adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
    n = next(n for n in ET.fromstring(adb("exec-out", "cat", "/sdcard/u.xml")).iter("node") if n.get("text") == text)
    a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds"))); return (a + c) // 2, (b + d) // 2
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
