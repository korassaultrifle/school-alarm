"""올릴 앱을 구글 보안 검사(Play 프로텍트)에 먼저 보여 줘요.

처음 보는 앱이면 폰이 「앱 스캔」과 「설치」를 눌러 달라고 붙잡아요. 사용자 폰에서 「바꾸는 중」에 멈춰 있던 적이 있어요.
여기서 한 번 스캔을 받아 두면 다른 폰에서는 안 묻고 조용히 바뀌어요. 지금 릴리스의 앱이 스스로 새 앱으로 바뀌는지도 같이 봐요.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "io.github.korassaultrifle.schoolalarm"
START = time.time()
os.makedirs("shots", exist_ok=True)


def adb(*args, raw=False):
    done = subprocess.run(["adb", *args], capture_output=True, timeout=300)
    return done.stdout if raw else (done.stdout + done.stderr).decode("utf-8", "replace")


def sh(cmd):
    return adb("shell", cmd)


def say(*words):
    print(f"[{time.time() - START:5.0f}초]", *words, flush=True)


def nodes():
    sh("rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml")
    text = sh("cat /data/local/tmp/ui.xml")
    return list(ET.fromstring(text).iter("node")) if text.lstrip().startswith("<?xml") else []


def tap(seen, text):
    spot = next((n for n in seen if text == n.get("text")), None)
    if spot is None:
        return False
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", spot.get("bounds")))
    sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
    return True


def version(pkg, kind="Code"):
    found = re.search(rf"version{kind}=(\S+)", sh(f"dumpsys package {pkg}"))
    return found[1] if found else ""


def change(quiet):
    """지금 릴리스의 앱을 깔고 스스로 새 앱으로 바꾸게 해요. 바뀌었으면 구글이 뭐라고 답했는지(15와 0은 안 물어봄)와 물어봤는지"""
    adb("uninstall", PKG)
    say("지금 쓰는 앱:", adb("install", "old.apk").strip().splitlines()[-1], version(PKG))
    sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS; dumpsys deviceidle whitelist +{PKG}; appops set {PKG} REQUEST_INSTALL_PACKAGES allow")
    sh("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; logcat -c")
    old = version(PKG)
    sh(f"am start -W -n {PKG}/.MainActivity")
    for _ in range(40):
        if any(n.get("text") == "바꾸기" and n.get("bounds") for n in nodes()):
            break
        time.sleep(2)
    time.sleep(12)  # 미리 받는 시간
    if quiet:
        sh("input keyevent KEYCODE_HOME")
    elif not tap(nodes(), "바꾸기"):
        say("「바꾸기」가 없어요")
    asked, begin = False, time.time()
    while version(PKG) == old and time.time() - begin < 240:
        seen = nodes()
        for button in ("Scan app", "Install"):
            if tap(seen, button):
                asked = True
                say("누름:", button)
                with open(f"shots/{'조용히' if quiet else '눌러서'}_{button}.png", "wb") as f:
                    f.write(adb("exec-out", "screencap", "-p", raw=True))
        time.sleep(2)
    answers = re.findall(rf"Verification package={re.escape(PKG)}.*?response=(\d+)", adb("logcat", "-d"))
    say(f"{old} -> {version(PKG)}, {time.time() - begin:.0f}초, 구글의 답 {answers}, {'물어봄' if asked else '안 물어봄'}")
    return version(PKG) != old, answers, asked


adb("wait-for-device")
while sh("getprop sys.boot_completed").strip() != "1":
    time.sleep(2)
store = version("com.android.vending", "Name")
for _ in range(72):  # 폰에 있는 것처럼 Play 스토어가 스스로 최신이 되기를 기다려요
    if version("com.android.vending", "Name") != store:
        break
    time.sleep(5)
time.sleep(25)
say("안드로이드", sh("getprop ro.build.version.release").strip(), "Play 스토어", store, "->", version("com.android.vending", "Name"))
sh("settings put global package_verifier_user_consent 1; settings put global haru_channel phone-scan")

ok, answers, asked = change(quiet=False)
if ok:
    ok, answers, asked = change(quiet=True)  # 스캔을 받은 뒤에는 안 묻고 바뀌어야 해요
    if asked or "9" in answers:
        print("::warning::구글이 아직 처음 보는 앱이라고 해요. 폰에서 「앱 스캔」과 「설치」를 물을 수 있어요")
if not ok:
    print("\n".join(x for x in adb("logcat", "-d").splitlines() if "HaruAlarm" in x or "VerifyApps" in x)[-6000:])
sys.exit(0 if ok else 1)
