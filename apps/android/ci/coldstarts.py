#!/usr/bin/env python3
"""Does the app ever hang when it starts? coldstarts.py APK STYLE TIMES. Signs in by writing the app's own settings (emulator, root), then starts it over and over."""
import os, re, subprocess, sys, time
APP, CODE = "turbonzl.turbokeep.android", "app.turbokeep.android"
apk, style, times = sys.argv[1], sys.argv[2], int(sys.argv[3])
adb = lambda *a: subprocess.run(["adb", *a], capture_output=True, timeout=120).stdout.decode(errors="replace")
adb("install", "-r", apk); adb("root"); time.sleep(4); adb("wait-for-device")
open("/tmp/p.xml", "w").write(f'<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><string name="serverUrl">http://10.0.2.2:47901</string><string name="token">{os.environ["TK_TOKEN"]}</string><string name="style">{style}</string><string name="palette">system</string><long name="lastUpdateCheck" value="9999999999999" /></map>')
owner = adb("shell", "stat", "-c", "%u:%g", f"/data/data/{APP}").strip()
adb("push", "/tmp/p.xml", "/data/local/tmp/p.xml")
adb("shell", f"mkdir -p /data/data/{APP}/shared_prefs && cp /data/local/tmp/p.xml /data/data/{APP}/shared_prefs/turbokeep.xml && chown -R {owner} /data/data/{APP}/shared_prefs && restorecon -R /data/data/{APP}")
hangs, ms = 0, []
for i in range(times):
    adb("shell", "am", "force-stop", APP); time.sleep(1)
    before = adb("logcat", "-d", "-b", "events").count("am_anr")
    m = re.search(r"TotalTime: (\d+)", adb("shell", "am", "start", "-W", "-n", f"{APP}/{CODE}.MainActivity"))
    ms.append(int(m.group(1)) if m else -1)
    time.sleep(3)
    for _ in range(4):  # a tap that lands on nothing: Android calls it a hang when it is not taken within five seconds
        adb("shell", "input", "tap", "540", "1500"); time.sleep(2)
    time.sleep(3)
    if adb("logcat", "-d", "-b", "events").count("am_anr") > before:
        hangs += 1; print(f"RESULT start {i + 1}: HANG")
frames = adb("shell", "dumpsys", "gfxinfo", APP)
print(f"RESULT {os.environ.get('ARM')}: {hangs} hangs in {times} starts; ms {ms}")
for l in frames.splitlines():
    if re.search(r"Total frames|Janky frames:|50th percentile|90th percentile", l): print("RESULT   " + l.strip())
