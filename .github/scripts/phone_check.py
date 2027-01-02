"""가상 폰의 시계를 돌려 가며 알람이 울리는지 확인하고 화면을 shots/에 남겨요.

쓰는 법: phone_check.py day | ignore | reboot | galaxy | update | switch | lunch | renew | move | widget | start (동시에 돌려서 시간을 줄여요)
"""
import datetime
import os
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PART = sys.argv[1]
PKG = "io.github.korassaultrifle.schoolalarm"
KST = datetime.timezone(datetime.timedelta(hours=9))
os.makedirs("shots", exist_ok=True)
failed = []


def adb(*args, raw=False, timeout=120):
    out = subprocess.run(["adb", *args], capture_output=True, timeout=timeout).stdout
    return out if raw else out.decode("utf-8", "replace")


def sh(cmd):
    return adb("shell", cmd)


def set_time(text):
    t = datetime.datetime.strptime(text, "%Y-%m-%d %H:%M:%S").replace(tzinfo=KST)
    sh(f"cmd alarm set-time {int(t.timestamp() * 1000)}")
    print("-- 시계:", sh("date").strip(), flush=True)


def shot(name):
    with open(f"shots/{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", raw=True))


def whole(top, bottom, least):
    """화면 높이의 top~bottom%에 있는 큰 글자가 least(dp)까지 뻗는지. 내용은 맞는데 끝 글자가 잘려 보인 적이 있어요"""
    raw = adb("exec-out", "screencap", raw=True)
    w, h = struct.unpack("<II", raw[:8])
    px = raw[len(raw) - w * h * 4:]
    right = 0
    for y in range(h * top // 100, h * bottom // 100, 6):
        row = px[y * w * 4:(y + 1) * w * 4]
        for x in range(w - 1, right, -1):
            if row[x * 4] < 100:  # 밝은 바탕 위의 검은 글자
                right = x
                break
    right = right * 160 / int(re.findall(r"\d+", sh("wm density"))[-1])
    print(f"   글자의 오른쪽 끝 {right:.0f}dp", flush=True)
    return right > least


def ui():
    for _ in range(4):
        # /sdcard는 재부팅 뒤 잠금을 풀기 전에는 못 써요
        sh("rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml")
        text = sh("cat /data/local/tmp/ui.xml")
        if text.lstrip().startswith("<?xml"):
            return ET.fromstring(text)
        time.sleep(2)
    return ET.Element("empty")


def texts():
    return [" ".join(n.get("text").split()) for n in ui().iter("node") if n.get("text")]


def calm():
    """가상 폰의 홈 화면이 느려서 뜨는 안내창을 닫아요. 우리 앱을 가려서 시험이 틀린 적이 있어요"""
    for _ in range(3):
        nodes = list(ui().iter("node"))
        wait_button = next((n for n in nodes if n.get("text") == "Wait"), None)
        if wait_button is None or not any("responding" in (n.get("text") or "") for n in nodes):
            return
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", wait_button.get("bounds")))
        print("   홈 화면 안내창을 닫음", flush=True)
        sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
        time.sleep(3)


def tap(text, part=False, last=False):
    """last는 같은 글자가 여럿일 때 맨 아래 것. 바로 여는 단추와 일정 이름이 같을 때 일정을 눌러요"""
    calm()
    nodes = list(ui().iter("node"))
    for n in reversed(nodes) if last else nodes:
        names = [t for t in (n.get("text"), n.get("content-desc")) if t]
        if text in names or (part and any(text in t for t in names)):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
            time.sleep(2)
            return True
    print("   못 찾은 버튼:", text, "| 화면 글자:", texts())
    return False


def check(name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + (f"  [{detail}]" if detail and not ok else ""), flush=True)
    if not ok:
        failed.append(name)


def ringing():
    """알람 소리가 나는 중인지 (알람 용도로 재생 중인 플레이어가 있는지)"""
    return any("USAGE_ALARM" in line and "state:started" in line for line in sh("dumpsys audio").splitlines())


def buzzes():
    """이 앱이 낸 진동들. 폰이 기억하고 있는 최근 진동에서 찾아요. 스위치를 누를 때 톡 하는 건 빼고요"""
    return [line.strip() for line in sh("dumpsys vibrator_manager").splitlines() if PKG in line and "TOUCH" not in line]


def service():
    return "RingService" in sh(f"dumpsys activity services {PKG}")


def top():
    return "\n".join(x for x in sh("dumpsys activity activities").splitlines() if "ResumedActivity" in x)


def notes():
    return sh("dumpsys notification --noredact")


def reminding():
    """다 꺼 뒀다고 알려 주는 조용한 알림이 떠 있는지"""
    return bool(re.search(r"NotificationRecord\(.*pkg=%s .*id=13 " % re.escape(PKG), notes()))


def shown(desc):
    return any(n.get("content-desc") == desc for n in ui().iter("node"))


def scheduled():
    """걸려 있는 알람 시각 목록 (KST). 모두 꺼 둔 동안에는 저절로 켜지는 18:00도 나와요"""
    out = sh("dumpsys alarm")
    found = set()
    for m in re.finditer(r"tag=\*walarm\*:%s/\.AlarmReceiver.*?origWhen=(\S+ \S+)" % re.escape(PKG), out, re.S):
        found.add(m.group(1)[:19])
    return sorted(found)


def lit():
    return "Awake" in sh("dumpsys power | grep mWakefulness=")


def wait(seconds):
    time.sleep(seconds)


def until(cond, seconds):
    """조건이 맞을 때까지 기다려요. 가상 폰은 느릴 때가 있어요"""
    end = time.time() + seconds
    while time.time() < end:
        if cond():
            return True
        time.sleep(1)
    return cond()


def awake():
    sh("input keyevent KEYCODE_WAKEUP")
    sh("wm dismiss-keyguard")
    time.sleep(2)


def down(times=1):
    """목록을 아래로 내려요"""
    for _ in range(times):
        sh("input swipe 500 1800 500 500 300")
        time.sleep(2)


def cut():
    """잘려 보이는 시각. 오른쪽 칸이 좁아져서 12:30이 12로 보인 적이 있어요"""
    wide = {}
    for n in ui().iter("node"):
        if re.fullmatch(r"\d\d:\d\d", n.get("text") or "") and n.get("clickable") != "true":  # 시각을 고르는 큰 버튼은 빼고
            x1, _, x2, _ = map(int, re.findall(r"\d+", n.get("bounds")))
            wide[n.get("text")] = x2 - x1
    return {t: w for t, w in wide.items() if w < max(wide.values()) - 4}


def back():
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    return True


def boot():
    adb("wait-for-device")
    for _ in range(120):
        if sh("getprop sys.boot_completed").strip() == "1":
            break
        time.sleep(2)
    adb("root")
    time.sleep(4)
    adb("wait-for-device")


# ── 준비
boot()
sh("settings put global auto_time 0; settings put global auto_time_zone 0; settings put system time_12_24 24")
for _ in range(10):  # 막 켠 가상 폰이 못 알아듣고 UTC로 남아서, 시각이 다 어긋난 적이 있어요
    sh("cmd alarm set-timezone Asia/Seoul")
    time.sleep(2)
    if "KST" in sh("date"):
        break
sh("settings put secure immersive_mode_confirmations confirmed; settings put global hide_error_dialogs 1")
print("안드로이드", sh("getprop ro.build.version.release").strip(), "API", sh("getprop ro.build.version.sdk").strip())
print(adb("install", "-r", "old.apk" if PART == "update" else "school-alarm-phone.apk"))


def renewable():
    """폰 설정의 「이 출처 허용」을 켜요. 앱이 스스로 새 버전으로 바뀌는 데 필요해요"""
    sh(f"appops set {PKG} REQUEST_INSTALL_PACKAGES allow")


def open_app():
    awake()
    sh(f"am start -W -n {PKG}/.MainActivity")
    wait(5)
    calm()


def ready():
    """권한과 설정을 다 켠 상태로 앱을 열어요"""
    sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    sh(f"dumpsys deviceidle whitelist +{PKG}")
    sh("cmd media_session volume --stream 4 --set 6")
    if PART != "renew":
        renewable()
    open_app()
    if PART != "widget":
        no_card()


def no_card():
    """위젯을 놓아 보라는 카드를 치워요. 한 번 누르면 다시 안 권해요"""
    if "첫 화면 위젯" in texts():
        tap("놓기")
        back()
        open_app()


def day():
    # 처음 열었을 때
    set_time("2026-12-25 13:00:00")
    awake()
    sh(f"am start -W -n {PKG}/.MainActivity")
    wait(5)
    shot("01_첫실행_권한")
    sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    sh("input keyevent KEYCODE_BACK")
    wait(1)
    sh(f"am force-stop {PKG}")
    sh(f"am start -W -n {PKG}/.MainActivity")
    wait(6)
    shot("02_설정할것")
    seen = texts()
    check("다음 알람은 일요일 기상", "일요일 10:00 기상" in seen and "내일 11:00 영어" in seen, seen)
    check("배터리 설정 안내가 보임", any("배터리" in t for t in seen), seen)
    sh(f"dumpsys deviceidle whitelist +{PKG}")
    sh("cmd media_session volume --stream 4 --set 6")
    renewable()
    sh("input keyevent KEYCODE_HOME")
    wait(2)
    sh(f"am start -W -n {PKG}/.MainActivity")
    wait(4)
    shot("03_금요일")
    seen = texts()
    check("설정이 끝나면 안내가 사라짐", not any("켜 주세요" in t for t in seen), seen)
    no_card()
    check("전체 탭", tap("전체") and "알람이 울릴 준비가 됐어요" in texts(), texts())
    shot("03_전체")
    check("뒤로 가면 오늘 탭", back() and "다음 알람" in texts(), texts())
    check("월요일을 고를 수 있음", tap("12월 28일 월요일"))
    shot("04_월요일")
    seen = texts()
    down()
    shot("04_월요일_아래")
    seen += texts()
    check("월요일 목록", all(any(x == t for t in seen) for x in ["07:00", "기상", "07:30", "출근 출발", "말씀 통독", "점심", "아니면 12:30", "헬스장", "잘 준비"]), seen)
    whens = scheduled()
    print("걸린 알람:", whens)
    check("알람이 미리 여러 개 걸림", len(whens) >= 20, len(whens))
    check("기상과 출근, 11시에 점심 묻기만 걸림", {w[11:] for w in whens} == {"07:00:00", "07:30:00", "10:00:00", "11:00:00"}, whens)
    check("화면이 꺼진 뒤에도 정각에", "2026-12-28 07:00:00" in whens and "2026-12-28 07:30:00" in whens, whens)

    # 07:00 기상: 화면 끄고, 깊은 절전 상태에서
    set_time("2026-12-28 06:59:30")
    wait(2)
    sh("dumpsys battery unplug")
    wait(3)
    sh("input keyevent KEYCODE_SLEEP")
    check("화면이 꺼짐", until(lambda: not lit(), 5))
    print(sh("dumpsys deviceidle force-idle").strip())
    check("07:00 소리가 남", until(ringing, 60))
    check("07:00 화면이 켜짐", until(lit, 10))
    check("07:00 알람 화면이 뜸", until(lambda: "AlarmActivity" in top(), 10), top())
    wait(2)
    shot("05_기상")
    check("07:00이 다 보임", whole(25, 55, 285))
    sh("input keyevent KEYCODE_BACK")
    wait(2)
    check("뒤로 가기로는 안 꺼짐", ringing())
    check("5분 뒤 다시 누름", tap("5분 뒤 다시 울리기"))
    check("누르면 조용해짐", not ringing() and not service())
    sh("dumpsys deviceidle unforce; dumpsys battery reset")

    # ── 07:05 체중 재기는 일정으로만. 기상은 5분 뒤 다시
    set_time("2026-12-28 07:05:40")
    check("5분 뒤 다시 울림", until(ringing, 90))
    check("07:05 체중 재기는 안 알려 줌", "체중 재기" not in notes() and "알림: 체중" not in sh("logcat -d -s HaruAlarm"))
    check("이 앱을 보는 중에도 알람 화면이 뜸", until(lambda: "AlarmActivity" in top(), 10), top())
    wait(2)
    shot("06_다시울림")
    check("일어났어요 누름", tap("일어났어요"))
    check("꺼짐", not ringing() and not service())

    # ── 07:30 출발: 폰을 쓰는 중에
    awake()
    sh("am start -W -a android.settings.SETTINGS")
    wait(2)
    set_time("2026-12-28 07:29:48")
    check("07:30 폰을 쓰는 중에도 소리가 남", until(ringing, 45))
    wait(2)
    shot("07_출발_폰쓰는중")
    sh("cmd statusbar expand-notifications")
    wait(2)
    shot("08_알림창")
    check("알림창에서 출발했어요 누름", tap("출발했어요"))
    check("꺼짐 (알림창)", not ringing() and not service())
    sh("cmd statusbar collapse")

    # 낮에 앱을 열면 지난 일정은 접혀 있고, 지금 하는 일정과 다음 알람이 보임
    set_time("2026-12-28 12:50:00")
    awake()
    sh(f"am start -W -n {PKG}/.MainActivity")
    wait(4)
    check("점심 시각을 안 골랐으면 물어봄", "오늘 점심은 몇 시예요?" in texts() and "점심 시간이에요" not in texts(), texts())
    check("12:30을 고름", tap("점심 12:30") and "2026-12-28 13:25:00" in scheduled(), scheduled()[:4])
    shot("09_낮")
    seen = texts()
    check("지금 할 일과 다음 일정", all(t in seen for t in ["점심 시간이에요", "다음은 18:10 일본어", "내일 07:00 기상", "지금"]) and any(re.fullmatch(r"5시간 \d+분 뒤", t) for t in seen), seen)
    check("시각이 다 보임", not cut(), cut())
    check("지난 일정은 접힘", "점심" in seen and "말씀 통독" not in seen, seen)
    check("지난 일정 펼치기", tap("지난 일정 5개 보기") and "말씀 통독" in texts())
    shot("10_낮_펼침")
    check("지난 일정 접기", tap("지난 일정 접기") and "말씀 통독" not in texts())

    # 화면이 꺼져 있을 때의 출발 화면. 07:00 알람은 30분이 넘어서 건너뜀
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-29 07:32:00")
    check("출발 화면이 뜸", until(lambda: ringing() and "AlarmActivity" in top(), 60), top())
    wait(2)
    shot("11_출발")
    check("출발했어요 누름", tap("출발했어요") and not ringing())

    # 공휴일
    set_time("2027-01-01 06:59:50")
    wait(16)
    check("1월 1일에는 안 울림", not ringing())
    print("새해 다음 알람:", scheduled()[:3])
    awake()
    sh(f"am start -W -n {PKG}/.MainActivity")
    wait(4)
    shot("12_공휴일")
    seen = texts()
    check("공휴일 화면", all(t in seen for t in ["새해 첫날이에요", "내일 11:00 영어", "일요일 10:00 기상"]), seen)

    # 이날은 알바 쉬기
    set_time("2027-01-03 20:00:00")
    awake()
    sh(f"am start -W -n {PKG}/.MainActivity")
    wait(4)
    tap("1월 4일 월요일")
    down(3)  # 맨 아래까지. 덜 내리면 스위치가 떠 있는 탭에 가려요
    check("알바 쉬기 누름", tap("4일은 알바 쉬기"))
    shot("13_쉬는날")
    whens = scheduled()
    check("쉬는 날 알람이 빠짐", "2027-01-04 07:00:00" not in whens and "2027-01-05 07:00:00" in whens, whens[:4])
    check("쉬어도 다음 날 출근하면 점심 싸기", "점심 싸기" in texts(), texts())
    check("되돌리기", tap("4일은 알바 쉬기") and "2027-01-04 07:00:00" in scheduled(), scheduled()[:4])


def ignore():
    # 아무도 안 끄면 5분 뒤 멈췄다가 다시
    set_time("2026-12-29 06:50:00")
    ready()
    sh("input keyevent KEYCODE_HOME")
    set_time("2026-12-29 07:02:00")
    check("시계가 07:00을 건너뛰어도 울림", until(ringing, 60))
    start = time.time()
    check("5분 뒤 스스로 멈춤", until(lambda: not ringing(), 330) and time.time() - start > 270, time.time() - start)
    set_time("2026-12-29 07:11:50")
    check("그 5분 뒤 다시 울림", until(ringing, 120))
    sh(f"am start -W -n {PKG}/.MainActivity")
    wait(3)
    check("앱을 열면 알람 화면으로", "AlarmActivity" in top(), top())
    check("일어났어요 누름 (앱에서)", tap("일어났어요"))


def reboot():
    # 밤에 재부팅되고 잠금을 안 푼 채로 아침
    set_time("2027-01-03 22:00:00")
    ready()
    sh("locksettings set-pin 1234")
    wait(20)  # 폰이 앱을 연 적이 있다고 저장할 때까지. 안 그러면 재부팅 뒤 신호를 안 줘요
    print(sh(f"dumpsys package {PKG} | grep -m1 stopped=").strip())
    adb("reboot")
    time.sleep(15)
    boot()
    wait(15)
    check("잠금 풀기 전에 알람이 다시 걸림", len(scheduled()) >= 20, scheduled()[:4])
    sh("settings put global auto_time 0; cmd alarm set-timezone Asia/Seoul")  # 재부팅하면 가상 폰 시간대가 처음으로 돌아가요
    set_time("2027-01-04 06:59:40")
    check("잠금 풀기 전에도 07:00에 소리가 남", until(ringing, 60))
    check("잠금 화면 위에 알람 화면이 뜸", until(lambda: "AlarmActivity" in top(), 10), top())
    wait(2)
    shot("14_재부팅뒤_잠금")
    check("07:00이 다 보임", whole(25, 55, 285))
    check("잠금을 안 풀고도 끌 수 있음", tap("일어났어요") and not ringing())


def galaxy():
    # 갤럭시 S 화면 크기(360x780)에 다크 모드, 글자 크기 보통과 크게
    sh("wm size 1080x2340; wm density 480; cmd uimode night yes")
    wait(15)  # 화면 크기가 바뀌는 중에 앱을 열면, 가상 폰이 시작 화면(아이콘)을 못 치우고 계속 위에 남겨요
    for scale, name, date in (("1.0", "보통", "2026-12-28"), ("1.3", "크게", "2026-12-29")):  # 점심은 하루에 한 번만 물어봐요
        sh(f"settings put system font_scale {scale}")
        set_time(f"{date} 06:50:00")
        ready()
        sh("input keyevent KEYCODE_SLEEP")
        set_time(f"{date} 06:59:45")
        check(f"07:00 울림 ({name})", until(lambda: ringing() and "AlarmActivity" in top(), 60), top())
        wait(2)
        calm()
        shot(f"20_갤럭시_{name}_기상")
        check(f"07:00이 다 보임 ({name})", whole(25, 55, 262))
        check(f"일어났어요 누름 ({name})", tap("일어났어요"))
        sh("input keyevent KEYCODE_SLEEP")
        set_time(f"{date} 07:29:45")
        check(f"07:30 울림 ({name})", until(lambda: ringing() and "AlarmActivity" in top(), 60), top())
        wait(2)
        calm()
        shot(f"21_갤럭시_{name}_출발")
        check(f"출발했어요 누름 ({name})", tap("출발했어요"))
        sh("input keyevent KEYCODE_HOME")  # 앱을 보고 있으면 알림 대신 첫 화면에서 물어봐요
        set_time(f"{date} 10:59:45")
        check(f"11시에 물어봄 ({name})", until(lambda: "오늘 점심은 몇 시예요?" in notes(), 45))
        awake()
        sh("cmd statusbar expand-notifications")
        wait(3)
        shot(f"22_갤럭시_{name}_묻는알림")
        seen = texts()
        check(f"펼치지 않아도 시각이 보임 ({name})", all(t in seen for t in ["오늘 점심은 몇 시예요?", "11:30", "12:30"]), seen)
        sh("cmd statusbar collapse")
        set_time(f"{date} 12:50:00")
        awake()
        sh(f"am force-stop {PKG}")
        sh(f"am start -W -n {PKG}/.MainActivity")
        wait(5)
        calm()
        shot(f"22_갤럭시_{name}_점심묻기")
        check(f"시각이 다 보임 ({name})", not cut(), cut())
        check(f"점심 고르기 ({name})", tap("점심 12:30") and "점심 시간이에요" in texts(), texts())
        shot(f"22_갤럭시_{name}_낮")
        tap("점심")
        shot(f"28_갤럭시_{name}_점심창")
        back()
        down()
        shot(f"23_갤럭시_{name}_낮_아래")
        sh(f"am force-stop {PKG}")
        sh(f"am start -W -n {PKG}/.MainActivity")
        wait(5)
        check(f"다 끄기 ({name})", tap("모든 알람 켜짐") and shown("모든 알람 꺼짐") and scheduled()[0] == f"{date} 18:00:00", scheduled()[:4])
        shot(f"24_갤럭시_{name}_꺼짐")
        check(f"다시 켜기 ({name})", tap("모든 알람 꺼짐") and shown("모든 알람 켜짐") and len(scheduled()) >= 20, len(scheduled()))
        tap("일본어", last=True)
        shot(f"25_갤럭시_{name}_일정창")
        tap("바꾸기")
        shot(f"29_갤럭시_{name}_시각바꾸기")
        back()
        tap("알람")
        shot(f"26_갤럭시_{name}_알람탭")
        tap("전체")
        shot(f"27_갤럭시_{name}_전체탭")
        weigh(f"am start -W -a android.intent.action.VIEW -d 'haru://weights?d={SOME}'")
        tap("가져오기")
        shot(f"2a_갤럭시_{name}_체중탭")
        tap("오늘 체중 넣기")
        tap("체지방률")
        shot(f"2b_갤럭시_{name}_체중넣기")
        seen = texts()
        check(f"체중 창이 다 보임 ({name})", all(t in seen for t in ["체지방률은 몇 %예요?", "지난번은 12월 15일 20.4%", "골격근량", "저장"]), seen)
        back()


# 지어낸 체중 기록
SOME = "2026-12-01,62.0,21.0,26.0;2026-12-08,61.6,,;2026-12-15,61.1,20.4,;2026-12-22,61.3,,;2026-12-25,60.9,,"


def weigh(cmd):
    """크롬에서 체중 기록을 넘겨주는 흉내"""
    sh(cmd)
    wait(4)
    calm()


def start():
    # 지금 할 일을 바로 시작하는 단추
    mine = lambda: f"{PKG}/" in top()
    # 크롬의 첫 안내를 건너뛰어서, 열린 화면이 정말 그 화면인지 보이게
    sh("echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome")
    set_time("2026-12-28 18:30:00")
    ready()
    seen = texts()
    check("지금 할 일을 여는 단추", "일본어 시간이에요" in seen and "NHK 일본어 강의 열기" in seen, seen)
    shot("90_바로열기")
    check("누르면 강의가 열림", tap("NHK 일본어 강의 열기") and until(lambda: not mine(), 20), top())
    wait(6)
    shot("91_열린강의")
    open_app()
    seen = texts() if tap("일본어", last=True) else []
    check("일정 창에도 단추", all(t in seen for t in ["바로 열기", "NHK 일본어 강의", "NHK 일본어 강의 열기", "확인"]), seen)
    shot("92_일정창")

    # 폰에 깔린 앱으로 바꾸기
    check("폰에 깔린 앱이 나옴", tap("바로 열기") and until(lambda: len(texts()) > 5, 20), texts())
    shot("93_앱고르기")
    seen = texts()
    other = next((t for t in ["Clock", "Calendar", "Contacts", "Camera", "Files", "Chrome"] if t in seen), None)
    check("앱을 고르면 단추가 바뀜", other and tap(other) and f"{other} 열기" in texts(), seen)
    shot("94_고른앱")
    check("고른 앱이 열림", tap(f"{other} 열기") and until(lambda: not mine(), 20), top())
    open_app()
    check("첫 화면 단추도 바뀜", f"{other} 열기" in texts(), texts())
    tap("일본어", last=True)
    tap("바로 열기")
    wait(3)
    check("처음 것으로 되돌리기", tap("처음 것으로 되돌리기") and "NHK 일본어 강의 열기" in texts(), texts())
    tap("확인")

    # 알람을 켜 두면 알림을 눌러도 열림
    tap("헬스장")
    check("루틴 단추", "루틴 열기" in texts() and tap("알람") and "19:30에 한 번 알려 줘요" in texts(), texts())
    tap("확인")
    sh("input keyevent KEYCODE_HOME")
    set_time("2026-12-28 19:29:45")
    check("19:30에 알림", until(lambda: "헬스장" in notes(), 45))
    awake()
    sh("cmd statusbar expand-notifications")
    wait(3)
    # 제목이 짧으면 앱 아이콘 옆이라 폰이 누른 걸로 안 쳐요. 본문을 눌러요
    check("알림을 누르면 루틴이 열림", tap("퇴근길에 바로") and until(lambda: not mine() and "Launcher" not in top(), 20), top())
    wait(5)
    shot("95_열린루틴")
    sh("cmd statusbar collapse")

    # 아침에 체중 넣기
    sh("input keyevent KEYCODE_HOME")
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-29 07:04:30")  # 5분 안에 지나간 알람이라야 바로 울려요
    check("기상을 끔", until(lambda: ringing() and "AlarmActivity" in top(), 60) and tap("일어났어요") and not ringing(), top())
    open_app()
    check("체중 잴 시간에는 체중 넣기", until(lambda: "체중 재기 시간이에요" in texts(), 60) and "체중 넣기" in texts(), texts())
    seen = texts() if tap("체중 넣기") else []
    check("체중 창", all(t in seen for t in ["오늘 몇 kg예요?", "70.0kg", "체지방률", "골격근량", "저장"]), seen)
    shot("96_체중넣기")
    check("0에서 내리면 69.9", tap("9") and "69.9kg" in texts(), texts())
    check("9에서 올리면 70.0", tap("0") and "70.0kg" in texts(), texts())
    check("한 칸씩 돌림", tap("71") and tap("1") and "71.1kg" in texts(), texts())
    check("체지방률도 넣기", tap("체지방률") and "체지방률은 몇 %예요?" in texts() and tap("21") and "21.0%" in texts(), texts())
    shot("97_체지방률")
    check("저장하면 단추가 사라짐", tap("저장") and "체중 재기 시간이에요" in texts() and "체중 넣기" not in texts(), texts())
    seen = texts() if tap("체중") else []
    check("체중 탭에 나옴", all(t in seen for t in ["71.1kg", "21.0%", "이틀 넘게 넣으면 그래프가 보여요", "오늘 기록 고치기"]) and "골격근량" not in seen, seen)
    shot("98_체중탭_하루")

    # 크롬에 있던 기록 가져오기
    check("전에 적은 기록 가져오기", "전에 적은 기록" in seen and tap("가져오기") and until(lambda: not mine(), 20), top())
    wait(8)
    shot("99_크롬")
    weigh(f"am start -W -a android.intent.action.VIEW -d 'haru://weights?d={SOME};2026-12-29,99.9,,;엉뚱한줄'")
    seen = texts()
    check("넣기 전에 물어봄", "체중 기록 6개를 가져올까요?" in seen and "12월 1일부터 12월 29일까지예요" in seen, seen)
    shot("9a_가져올까요")
    seen = texts() if tap("가져오기") else []
    check("오늘 것은 앱에 넣은 대로", "12월 1일보다 4.0kg 늘었어요" in seen and "66.0kg" in seen, seen)  # (71.1 + 60.9) / 2
    check("가져오면 안내가 사라짐", "전에 적은 기록" not in seen and "골격근량" in seen and "처음과 같아요" in seen, seen)
    shot("9b_체중탭_그래프")
    weigh("am start -W -a android.intent.action.VIEW -d 'haru://weights?d='")
    check("빈 기록이 와도 괜찮음", mine() and "체중" in texts(), texts())
    weigh(f"am start -W -n {PKG}/.MainActivity -a android.intent.action.VIEW -d 'haru:abc'")
    check("이상한 주소가 와도 괜찮음", mine(), top())
    sh(f"am force-stop {PKG}")
    open_app()
    tap("체중")
    check("껐다 켜도 남아 있음", "66.0kg" in texts(), texts())

    # 운동이 없는 날 밤. 그 시간에만 단추가 나와서 루틴을 열 데가 없던 적이 있어요
    set_time("2027-01-02 21:55:00")
    sh(f"am force-stop {PKG}")
    open_app()
    seen = texts()
    check("쉬는 날에도 바로 여는 단추", all(t in seen for t in ["오늘 일정이 끝났어요", "운동", "일본어", "영어", "말씀", "블로그"]), seen)
    shot("9c_쉬는날")
    check("운동을 누르면 루틴이 열림", tap("운동") and until(lambda: not mine() and "Launcher" not in top(), 20), top())
    wait(8)
    shot("9d_쉬는날_루틴")
    print(adb("install", "routine.apk"))  # 홈 화면에 추가한 루틴. 폰에는 이렇게 깔려 있어요
    open_app()
    check("홈 화면에 추가한 루틴이 있으면 그걸로", tap("운동") and until(lambda: "org.chromium.webapk.routine" in top(), 20), top())
    open_app()
    spot = next((n for n in ui().iter("node") if n.get("text") == "블로그"), None)
    if spot is not None:  # 옆으로 넘기기
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", spot.get("bounds")))
        sh(f"input swipe {x1} {y1} 60 {y1} 400")
        wait(2)
    shot("9e_옆으로넘김")
    check("열 앱이 없으면 고르게 함", tap("일기") and until(lambda: "무엇을 열까요?" in texts(), 15), texts())
    shot("9f_앱이없을때")


def switch():
    # 하나씩 켜고 끄기
    set_time("2026-12-27 22:30:00")
    ready()
    at = lambda t: f"2026-12-28 {t}:00" in scheduled()
    check("처음엔 기상과 출근만", shown("모든 알람 켜짐") and at("07:00") and not at("07:05") and at("07:30"), scheduled()[:4])
    check("켜져 있으면 조용한 알림이 없음", not reminding())
    shot("40_첫화면_켜짐")
    tap("12월 28일 월요일")
    seen = texts()
    check("울리는 일정에만 종", shown("07:00에 울려요") and shown("07:30에 울려요") and not shown("07:05에 울려요"), seen)
    check("시각이 다 보임", not cut(), cut())
    check("일정을 누르면 창이 열림", tap("체중 재기") and "안 울려요" in texts() and "체중 넣기" in texts(), texts())
    check("창에서 알람 켜기", tap("알람") and at("07:05") and "07:05에 한 번 알려 줘요" in texts(), scheduled()[:4])
    shot("41_일정창")
    check("확인을 누르면 닫힘", tap("확인") and "체중 넣기" not in texts() and shown("07:05에 울려요"), texts())
    shot("42_첫화면_월요일")
    check("알람 탭 열기", tap("알람"))
    shot("43_알람탭")
    seen = texts()
    check("알람 목록", all(t in seen for t in ["평일", "기상", "체중 재기", "출근 출발", "일요일"]) and "일본어" not in seen, seen)
    check("출근 출발 끄기", tap("평일 07:30 출근 출발 켜짐") and not at("07:30") and at("07:00") and at("07:05"), scheduled()[:4])
    back()

    # 밤에 통째로 끄기: 내일 아침도 안 울린다고 알려 주고, 내일 18:00에 저절로 켜짐
    check("한 번 눌러 다 끄기", tap("모든 알람 켜짐") and shown("모든 알람 꺼짐"))
    check("내일 저녁까지는 안 울림", not at("07:00") and not at("07:05") and at("18:00") and "2026-12-29 07:00:00" in scheduled(), scheduled()[:4])
    seen = texts()
    check("꺼졌다고 크게 보임", "알람을 모두 꺼 뒀어요" in seen and "내일 07:00 기상도 안 울려요 내일 18:00에 저절로 켜져요" in seen, seen)
    check("조용한 알림이 떠 있음", reminding())
    shot("44_다끔")
    sh("input keyevent KEYCODE_HOME")
    wait(2)
    sh("cmd statusbar expand-notifications")
    wait(3)
    shot("45_조용한알림")
    sh("cmd statusbar collapse")

    # 다 꺼 둔 동안 하나를 켜면 그것만
    open_app()
    tap("알람")
    shot("46_알람탭_다꺼짐")
    check("기상만 켜기", tap("평일 07:00 기상 꺼짐") and at("07:00") and not at("07:05"), scheduled()[:4])
    back()
    seen = texts()
    check("하나만 켜 둔 걸로 보임", shown("모든 알람 꺼짐") and "기상만 켜 뒀어요" in seen, seen)
    shot("47_하나만켬")
    sh("input keyevent KEYCODE_HOME")
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-28 06:59:45")
    check("켜 둔 기상은 울림", until(ringing, 60))
    check("일어났어요 누름", until(lambda: "AlarmActivity" in top(), 10) and tap("일어났어요") and not ringing())
    set_time("2026-12-28 07:04:45")
    wait(40)
    check("꺼 둔 체중 재기는 안 옴", "알림: 체중" not in sh("logcat -d -s HaruAlarm"))

    # 저녁 6시에 저절로 켜짐. 하나씩 꺼 둔 출근 출발은 꺼진 채로
    before = len(buzzes())
    set_time("2026-12-28 17:59:45")
    check("18:00에 소리 없이 다시 켜짐", until(lambda: "알람을 다시 켰어요" in notes(), 45) and not ringing() and len(buzzes()) == before)
    check("다음 알람을 알려 줌", "다음은 내일 07:00 기상이에요" in notes())
    awake()
    sh("cmd statusbar expand-notifications")
    wait(3)
    shot("48_저절로켜짐")
    sh("cmd statusbar collapse")
    open_app()
    check("첫 화면도 켜짐으로", shown("모든 알람 켜짐") and "내일 07:00 기상" in texts(), texts())
    whens = scheduled()
    check("출근 출발만 꺼진 채로", "2026-12-29 07:00:00" in whens and "2026-12-29 07:05:00" in whens and "2026-12-29 07:30:00" not in whens, whens[:8])

    # 아침에 끄면 안 울리고, 다시 켜도 방금 지나간 알람은 안 울림
    set_time("2026-12-29 06:50:00")
    open_app()
    check("아침에 다 끄기", tap("모든 알람 켜짐") and "07:00 기상도 안 울려요 18:00에 저절로 켜져요" in texts(), texts())
    sh("input keyevent KEYCODE_HOME")
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-29 06:59:45")
    wait(45)
    check("꺼 두면 기상이 안 울림", not ringing() and not service())
    open_app()
    check("한 번 눌러 다시 켜기", tap("모든 알람 꺼짐") and shown("모든 알람 켜짐") and len(scheduled()) >= 20, len(scheduled()))
    wait(4)
    check("켜자마자 지난 알람이 울리지 않음", not ringing() and not service())
    check("조용한 알림이 사라짐", not reminding())
    set_time("2026-12-29 07:04:50")
    check("켜 둔 체중 재기는 알림 한 번", until(lambda: "알림: 체중" in sh("logcat -d -s HaruAlarm"), 40) and not ringing())


def lunch():
    # 점심 시각은 11시부터 알 수 있어요. 고른 날에만 진동이 와요
    at = lambda day, t: f"2026-12-{day} {t}:00" in scheduled()
    asks = "오늘 점심은 몇 시예요?"
    set_time("2026-12-29 10:40:00")
    ready()
    seen = texts()
    check("11시 전에는 안 물어봄", "다음은 점심, 11:30이나 12:30" in seen and asks not in seen, seen)
    check("고르기 전에는 점심 진동이 없음", at(29, "11:00") and not at(29, "11:30") and not at(29, "12:25"), scheduled()[:4])

    # 일하는 동안 모두 꺼 둬도 조용히 물어보고, 고르면 점심 진동만
    check("낮에 모두 끄기", tap("모든 알람 켜짐") and "18:00에 저절로 켜져요" in texts() and at(29, "11:00") and at(29, "18:00") and at(30, "07:00"), scheduled()[:4])
    sh("input keyevent KEYCODE_HOME")
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-29 10:59:45")
    check("11시에 알림으로 물어봄", until(lambda: asks in notes(), 45))
    wait(3)
    check("소리도 진동도 없음", not ringing() and not buzzes(), buzzes())
    awake()
    sh("cmd statusbar expand-notifications")
    wait(3)
    shot("50_점심_묻는알림")
    check("알림에서 12:30을 고름", tap("12:30"))
    shot("51_점심_고른알림")
    check("고른 시각에 맞춰 걸림", at(29, "12:30") and at(29, "13:25") and not at(29, "11:30"), scheduled()[:4])
    sh("cmd statusbar collapse")
    check("묻는 알림은 사라짐", until(lambda: asks not in notes() and "오늘 점심 12:30" not in notes(), 20))
    open_app()
    seen = texts()
    check("점심 진동만 켜 둔 걸로 보임", "점심 진동만 켜 뒀어요" in seen and "나머지는 18:00에 저절로 켜져요" in seen and shown("12:30에 진동이 와요"), seen)
    shot("51_점심_나머지는꺼둠")

    sh("input keyevent KEYCODE_HOME")
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-29 12:29:45")
    check("12:30에 진동이 옴", until(buzzes, 45))
    check("소리는 안 남", not ringing() and not service() and "점심 시간이에요" in notes())
    print("   진동:", buzzes())
    once = len(buzzes())
    set_time("2026-12-29 13:24:45")
    check("끝나기 5분 전에 또 진동", until(lambda: len(buzzes()) > once, 45), buzzes())
    check("5분 남았다고 보임", "점심 5분 남았어요" in notes() and not ringing())
    awake()
    sh("cmd statusbar expand-notifications")
    wait(3)
    shot("52_점심_5분전")
    sh("cmd statusbar collapse")

    # 다음 날은 앱에서 고르고, 창에서 바꿔 보기
    set_time("2026-12-30 11:20:00")
    open_app()
    check("앱 맨 위에서 물어봄", asks in texts() and "다음 알람" in texts(), texts())
    check("다음 알람에는 소리 나는 것만", "내일 07:00 기상" in texts(), texts())
    shot("53_점심_앱에서")
    check("11:30을 고르면 일정에 들어감", tap("점심 11:30") and "다음은 11:30 점심" in texts() and at(30, "11:30") and at(30, "12:25"), texts())
    check("시각이 다 보임", not cut(), cut())
    shot("54_점심_고른뒤")
    check("창에서 12:30으로 바꿈", tap("점심") and tap("점심 12:30") and at(30, "12:30") and at(30, "13:25") and not at(30, "11:30"), scheduled()[:4])
    shot("55_점심_창")
    check("진동 끄기", tap("진동") and "진동이 안 와요" in texts() and not at(30, "12:30") and not at(30, "13:25"), scheduled()[:4])
    check("진동 다시 켜기", tap("진동") and at(30, "12:30"), scheduled()[:4])
    tap("확인")

    # 안 고른 날은 점심 내내 조용
    sh("input keyevent KEYCODE_HOME")
    set_time("2026-12-31 10:59:45")
    check("다음 날 또 물어봄", until(lambda: asks in notes(), 45))
    before = len(buzzes())
    for t in ("11:29:45", "12:29:45", "13:24:45"):
        set_time(f"2026-12-31 {t}")
        wait(30)
    check("안 고른 날은 점심 내내 조용", len(buzzes()) == before and not ringing(), buzzes())


def move():
    # 앱에서 시작 시각 바꾸기. 알람도 따라가야 해요
    at = lambda day, t: f"{day} {t}:00" in scheduled()
    set_time("2026-12-29 21:00:00")
    ready()
    tap("12월 30일 수요일")
    check("일정을 누르면 시작 시각이 보임", tap("기상") and "시작 시각" in texts() and "07:00" in texts(), texts())
    shot("80_일정창")
    seen = texts() if tap("바꾸기") else []
    check("시각을 고르는 창", all(t in seen for t in ["몇 시에 시작할까요?", "내일만", "앞으로 계속"]), seen)
    check("한 칸씩 돌림", tap("08") and tap("05"))
    shot("81_시각고르기")
    check("내일만 08:05", tap("내일만") and at("2026-12-30", "08:05") and not at("2026-12-30", "07:00") and at("2026-12-31", "07:00"), scheduled()[:6])
    check("첫 화면의 다음 알람도 바뀜", "내일 07:30 출근 출발" in texts(), texts())
    shot("82_바꾼뒤")

    # 정말 바뀐 시각에 울리는지
    sh("input keyevent KEYCODE_HOME")
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-30 06:59:45")
    wait(40)
    check("원래 시각에는 안 울림", not ringing() and not service())
    set_time("2026-12-30 08:04:45")  # 07:30 출발은 30분이 넘게 지나서 넘어가요
    check("바꾼 시각에 울림", until(ringing, 60) and until(lambda: "AlarmActivity" in top(), 10) and "기상" in texts(), texts())
    check("일어났어요 누름", tap("일어났어요") and not ringing())

    # 알람 탭에서 앞으로 계속 바꾸고, 되돌리기
    set_time("2026-12-30 21:00:00")
    open_app()
    tap("알람")
    check("알람 탭에서도 이름을 누르면 창이 열림", tap("기상") and "시작 시각" in texts(), texts())
    check("앞으로 계속 06:00", tap("바꾸기") and tap("06") and tap("앞으로 계속") and at("2026-12-31", "06:00") and at("2027-01-04", "06:00") and not at("2027-01-04", "07:00"), scheduled()[:8])
    check("알람 목록의 시각도 바뀜", "06:00, 끌 때까지 울려요" in texts(), texts())
    shot("83_앞으로계속")
    check("원래 시각이 같이 보임", tap("기상") and "06:00, 원래는 07:00" in texts(), texts())
    check("되돌리기", tap("바꾸기") and tap("원래 시각으로 되돌리기") and at("2026-12-31", "07:00") and at("2027-01-04", "07:00") and not at("2026-12-31", "06:00"), scheduled()[:8])

    # 점심이 11:30도 12:30도 아닐 때
    set_time("2026-12-31 11:10:00")
    open_app()
    back()
    open_app()
    check("점심을 누르면 다른 시각도 고를 수 있음", tap("점심") and "다른 시각" in texts(), texts())
    tap("고르기")
    check("12:25로 돌림", tap("12") and tap("25"))
    shot("84_점심_다른시각")
    check("고른 시각에 진동이 걸림", tap("고르기") and at("2026-12-31", "12:25") and at("2026-12-31", "13:20") and "다음은 12:25 점심" in texts(), texts())
    tap("점심")
    shot("85_점심_고른뒤")


def widget():
    # 폰 첫 화면에 위젯을 놓아 보고, 때맞춰 바뀌는지, 점심을 거기서 고를 수 있는지
    def home(text):
        """폰 첫 화면에 이 글자가 있는지. 위젯이 다음 쪽에 놓였으면 넘겨서 봐요"""
        sh("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_HOME")
        wait(2)
        calm()
        if text in texts():
            return True
        sh("input swipe 900 1200 150 1200 200")
        wait(2)
        return text in texts()

    set_time("2026-12-29 10:40:00")
    ready()
    check("첫 화면 위젯을 한 번 권함", "첫 화면 위젯" in texts(), texts())
    shot("70_위젯권하기")
    tap("놓기")
    wait(8)
    shot("71_폰이물어봄")
    add = [n for n in ui().iter("node") if n.get("clickable") == "true" and re.match(r"add", n.get("text") or "", re.I)]
    check("폰이 첫 화면에 놓을지 물어봄", bool(add), texts())
    if add:
        tap(add[-1].get("text"))
    wait(3)
    check("위젯이 첫 화면에 보임", until(lambda: home("알바 시간이에요"), 60), texts())
    seen = texts()
    check("남은 일정이 보임", all(t in seen for t in ["점심", "11:30이나 12:30", "일본어", "18:10"]), seen)
    wait(3)
    shot("72_위젯")

    # 11시에 물어보고, 위젯에서 바로 고르기
    set_time("2026-12-29 10:59:45")
    check("11시에 위젯에서 점심을 물어봄", until(lambda: "오늘 점심은 몇 시예요?" in texts() and "12:30" in texts(), 60), texts())
    shot("73_위젯_점심")
    check("위젯에서 12:30을 고름", tap("12:30") and "2026-12-29 12:30:00" in scheduled() and "2026-12-29 13:25:00" in scheduled(), scheduled()[:4])
    check("고르면 위젯이 돌아옴", until(lambda: "알바 시간이에요" in texts() and "오늘 점심은 몇 시예요?" not in texts(), 20), texts())
    shot("74_위젯_고른뒤")

    # 알람이 없는 때에도 할 일이 바뀌면 스스로 바뀜
    set_time("2026-12-29 18:09:45")
    check("알람이 없어도 때맞춰 바뀜", until(lambda: "일본어 시간이에요" in texts(), 60), texts())
    check("위젯에도 바로 여는 단추", "열기" in texts(), texts())
    shot("76_위젯_열기")
    check("누르면 강의가 열림", tap("열기") and until(lambda: f"{PKG}/" not in top() and "Launcher" not in top(), 20), top())
    check("첫 화면으로", until(lambda: home("일본어 시간이에요"), 30), texts())
    set_time("2026-12-29 23:50:00")
    check("일정이 끝나면 다음 날이 보임", until(lambda: "오늘 일정이 끝났어요" in texts() and "내일 07:00 기상" in texts(), 40), texts())
    shot("75_위젯_밤")
    check("위젯을 누르면 앱이 열림", tap("오늘 일정이 끝났어요") and until(lambda: "MainActivity" in top(), 10), top())
    check("놓은 뒤에는 안 권함", "첫 화면 위젯" not in texts(), texts())


def renew():
    # 앱이 스스로 새 버전으로 바뀌는지. 한 버전 높은 앱이 시험용 자리(phone-test)에 올라가 있어요
    version = lambda: int(re.search(r"versionCode=(\d+)", sh(f"dumpsys package {PKG}"))[1])
    out = "새 앱이 나왔어요"
    sh("settings put global haru_channel phone-test")
    set_time("2026-12-29 21:00:00")
    ready()
    first = version()
    check("처음엔 켜 달라고 함", "앱이 스스로 새로워지게" in texts(), texts())
    shot("60_스스로새로워지게")
    check("누르면 폰 설정이 열림", tap("켜기") and PKG + "/.MainActivity" not in top(), top())
    shot("61_폰설정")
    renewable()
    open_app()
    check("켜면 새 앱이 나왔다고 보임", until(lambda: out in texts(), 60), texts())
    shot("62_새앱")
    wait(15)  # 미리 받는 시간
    sh("input keyevent KEYCODE_HOME")
    check("앱에서 나가면 스스로 바뀜", until(lambda: version() > first, 90), f"{first} {version()}")
    print("   ", first, "->", version(), "|", top())
    check("알람이 다시 걸림", until(lambda: "2026-12-30 07:00:00" in scheduled() and len(scheduled()) >= 20, 40), scheduled()[:4])
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-30 06:59:40")
    check("바뀐 뒤 앱을 안 열어도 07:00에 울림", until(ringing, 60))
    check("일어났어요 누름", until(lambda: "AlarmActivity" in top(), 10) and tap("일어났어요") and not ringing())
    open_app()
    check("바뀐 뒤에는 카드가 없음", out not in texts() and "앱이 스스로 새로워지게" not in texts(), texts())

    # 알람이 가까우면 미뤄요
    adb("uninstall", PKG)
    print(adb("install", "school-alarm-phone.apk"))
    set_time("2026-12-30 06:53:00")
    renewable()
    ready()
    check("새 앱이 또 보임", until(lambda: out in texts(), 60), texts())
    wait(15)
    sh("input keyevent KEYCODE_HOME")
    wait(20)
    check("기상 10분 전에는 안 바꿈", version() == first, version())

    # 눌러서 바꾸기
    set_time("2026-12-30 21:00:00")
    open_app()
    check("바꾸기를 누름", tap("바꾸기"))
    shot("63_바꾸는중")
    check("눌러서도 바뀜", until(lambda: version() > first, 90), f"{first} {version()}")
    check("다 바뀌었다고 알려 줌", until(lambda: "새 앱으로 바뀌었어요" in notes(), 20))
    shot("64_바뀐뒤")
    open_app()
    check("전체 탭의 새로고침", tap("전체") and tap("새로고침"), texts())
    shot("65_전체탭")

    # 지금 폰에 깔려 있는 앱(릴리스)에서도 스스로 바뀌는지. 새 앱의 targetSdk가 그 안드로이드의 기준보다 낮으면 조용히 못 바꿔요
    def again(apk):
        adb("uninstall", PKG)
        print(adb("install", apk))
        set_time("2026-12-30 21:30:00")
        renewable()
        ready()
        check("새 앱이 보임 " + apk, until(lambda: out in texts(), 60), texts())
        return version()

    used = again("old.apk")
    wait(15)
    sh("input keyevent KEYCODE_HOME")
    check("쓰던 앱도 스스로 바뀜", until(lambda: version() > used, 90), f"{used} {version()}")

    # 조용히 못 바꾸는 폰: 단추를 누르면 폰이 물어보고, 허락하면 바뀌어요
    sh("settings put global haru_ask 1")
    used = again("school-alarm-phone.apk")
    wait(15)
    sh("input keyevent KEYCODE_HOME")
    wait(15)
    check("조용히는 안 바뀜", version() == used, f"{used} {version()}")
    open_app()
    check("단추가 남아 있음", until(lambda: "바꾸기" in texts(), 30) and tap("바꾸기"), texts())
    check("폰이 물어봄", until(lambda: "Update" in texts(), 30), texts())
    shot("66_폰이물어봄")
    check("허락하면 바뀜", tap("Update") and until(lambda: version() > used, 90), f"{used} {version()}")


def update():
    # 쓰던 앱(릴리스에 올라가 있는 것)에서 낮에 모두 꺼 두고, 새 앱을 덮어 깔고, 열지 않은 채로 다음 날 아침
    set_time("2026-12-28 12:50:00")
    ready()
    version = lambda: sh(f"dumpsys package {PKG} | grep -m1 versionCode=").split()[0]
    old = version()
    check("옛 앱이 알람을 걸어 둠", "2026-12-29 07:00:00" in scheduled(), scheduled()[:4])
    check("옛 앱에서 모두 끄기", tap("모든 알람 켜짐") and shown("모든 알람 꺼짐"), texts())
    sh("input keyevent KEYCODE_HOME")
    print(adb("install", "-r", "school-alarm-phone.apk"), old, "->", version())
    check("더 새 앱으로 바뀜", version() > old, f"{old} {version()}")
    wait(3)
    check("덮어 깔면 내일 알람이 걸림", until(lambda: "2026-12-29 07:00:00" in scheduled() and len(scheduled()) >= 20, 40), scheduled()[:4])
    check("오늘 저녁까지는 꺼진 채로", scheduled()[0] == "2026-12-28 18:00:00", scheduled()[:4])
    sh("input keyevent KEYCODE_SLEEP")
    set_time("2026-12-29 06:59:40")
    check("앱을 안 열어도 07:00에 울림", until(ringing, 60))
    check("알람 화면이 뜸", until(lambda: "AlarmActivity" in top(), 10), top())
    wait(2)
    shot("30_덮어깐뒤_기상")
    check("일어났어요 누름", tap("일어났어요") and not ringing())

    # 밤에 모두 꺼 둔 채로 바꾸기. 직접 켤 때까지 꺼 두던 예전 앱이면 바로 켜고, 저절로 켜지는 앱이면 끈 대로 둬요
    adb("uninstall", PKG)
    print(adb("install", "old.apk"))
    set_time("2026-12-29 21:00:00")
    ready()
    check("옛 앱에서 밤에 모두 끄기", tap("모든 알람 켜짐") and shown("모든 알람 꺼짐"), texts())
    forever = "켤 때까지 안 울려요" in texts()
    sh("input keyevent KEYCODE_HOME")
    print(adb("install", "-r", "school-alarm-phone.apk"))
    wait(5)
    check("밤에 바꾸면 내일 07:00이 걸림" if forever else "밤에 끈 것은 끈 대로", until(lambda: ("2026-12-30 07:00:00" in scheduled()) == forever, 40), scheduled()[:4])
    open_app()
    check("첫 화면도 맞음", shown("모든 알람 켜짐" if forever else "모든 알람 꺼짐"), texts())
    shot("31_밤에덮어깐뒤")


{"day": day, "ignore": ignore, "reboot": reboot, "galaxy": galaxy, "update": update, "switch": switch, "lunch": lunch, "renew": renew, "move": move, "widget": widget, "start": start}[PART]()

print("\n로그\n" + "\n".join(x for x in adb("logcat", "-d", "-s", "HaruAlarm:*", "AndroidRuntime:E").splitlines()[-300:]))
print("\n실패:", failed or "없음")
sys.exit(1 if failed else 0)
