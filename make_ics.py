# data/schedule.json → timetable.ics
# 알람 앱을 못 쓸 때 캘린더에 넣는 파일이에요. 시간표를 바꾸면 이 파일도 한 번 실행하세요.
import json
from datetime import date, timedelta

KO = "월화수목금토일"
DAY = ["MO", "TU", "WE", "TH", "FR", "SA", "SU"]

with open("data/schedule.json", encoding="utf-8") as f:
    S = json.load(f)
FROM, UNTIL = date.fromisoformat(S["from"]), date.fromisoformat(S["until"])
HOLIDAYS = [date.fromisoformat(d) for d in S.get("holidays", {})]
UPDATED = S["updated"][:10]  # 하루에 두 번 바꾼 날은 시각까지 적혀 있어요


def hm(s):
    h, m = map(int, s.split(":"))
    assert 0 <= h <= 24 and 0 <= m < 60, s
    return h, m


def stamp(d, s):
    h, m = hm(s)
    if h == 24:
        d, h = d + timedelta(days=1), 0
    return f"{d:%Y%m%d}T{h:02d}{m:02d}00"


lines = ["BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//school-alarm//KO", "CALSCALE:GREGORIAN",
         "X-WR-CALNAME:하루 알리미", "X-WR-TIMEZONE:Asia/Seoul",
         "BEGIN:VTIMEZONE", "TZID:Asia/Seoul", "BEGIN:STANDARD", "DTSTART:19700101T000000",
         "TZOFFSETFROM:+0900", "TZOFFSETTO:+0900", "TZNAME:KST", "END:STANDARD", "END:VTIMEZONE"]

for n, it in enumerate(S["items"]):
    assert hm(it["start"]) < hm(it["end"]), it
    rule = []
    if "on" in it:
        first = date.fromisoformat(it["on"])
    else:
        days = [KO.index(c) for c in it["days"]]
        a = date.fromisoformat(it.get("from", S["from"]))
        b = date.fromisoformat(it.get("until", S["until"]))
        first = next(a + timedelta(days=i) for i in range(7) if (a + timedelta(days=i)).weekday() in days)
        rule = [f"RRULE:FREQ=WEEKLY;BYDAY={','.join(DAY[d] for d in days)};UNTIL={b:%Y%m%d}T145959Z"]
        out = [date.fromisoformat(d) for d in it.get("skip", [])] + (HOLIDAYS if it.get("work") else [])
        out = sorted(d for d in out if d.weekday() in days and a <= d <= b)
        if out:
            rule.append("EXDATE;TZID=Asia/Seoul:" + ",".join(stamp(d, it["start"]) for d in out))
    lines += ["BEGIN:VEVENT", f"UID:{UPDATED}-{n}@school-alarm", f"DTSTAMP:{UPDATED.replace('-', '')}T000000Z",
              f"DTSTART;TZID=Asia/Seoul:{stamp(first, it['start'])}", f"DTEND;TZID=Asia/Seoul:{stamp(first, it['end'])}",
              *rule, f"SUMMARY:{it['name']}"]
    if it.get("note"):
        lines.append(f"DESCRIPTION:{it['note']}")
    if it.get("ring") != "none":
        lines += ["BEGIN:VALARM", "ACTION:DISPLAY", f"DESCRIPTION:{it['name']}", "TRIGGER:PT0M", "END:VALARM"]
    lines.append("END:VEVENT")

lines.append("END:VCALENDAR")
with open("timetable.ics", "w", encoding="utf-8", newline="") as f:
    f.write("\r\n".join(lines) + "\r\n")
print("ok", len(S["items"]), "events")
