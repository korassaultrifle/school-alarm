# 하루 알리미

하루 일정을 보여 주고, 기상과 출근은 알람으로 깨워 주는 앱.

| 어디 | 무엇 |
|---|---|
| `data/schedule.json` | **시간표. 바꿀 땐 이 파일만 고치면 돼요** |
| `phone/` | 안드로이드 앱. 지금 할 일과 다음 일정을 보여 주고, 기상과 출발만 끌 때까지 울림 |
| `index.html` | 웹앱. 지금 할 일, 날짜별 일정, 체중 기록(그 폰 브라우저에만 저장) |
| `make_ics.py`, `timetable.ics` | 앱을 못 쓸 때 캘린더에 넣는 파일 |

웹앱: https://korassaultrifle.github.io/school-alarm/
폰 앱: https://github.com/korassaultrifle/school-alarm/releases/tag/phone-latest

## 시간표 바꾸기

1. `data/schedule.json`을 고치고 맨 위 `updated` 날짜를 바꿉니다. 같은 날 또 바꾸면 `"2026-12-28 20:00"`처럼 시각까지 적습니다.
2. `python make_ics.py`를 실행합니다.
3. `main`에 올립니다. 폰 앱은 열 때마다, 그리고 하루 두 번쯤 새 시간표를 받아 갑니다. 다시 설치하지 않아도 됩니다.

일정 하나에 쓰는 값:

| 값 | 뜻 |
|---|---|
| `name`, `note` | 이름과 작은 설명 |
| `days` | 요일. `"월수금"`처럼 |
| `on` | 하루만 있는 일정이면 `days` 대신 날짜. `"2027-01-20"` |
| `start`, `end` | `"07:00"` |
| `ring` | `"loud"` 끌 때까지 울림, `"none"` 일정으로만(앱에서 켜면 알림 한 번), 안 쓰면 알림 한 번. 꼭 깨워야 하는 것 말고는 `"none"`으로 |
| `button` | `loud` 알람을 끄는 버튼의 글자 |
| `color` | 아이콘 바탕색. `colors`에 아침부터 밤까지 차례로 적힌 이름 중 시작 시각에 맞는 것 |
| `icon` | 아이콘 이름. 폰 앱은 `Ui.kt`의 `Icons`, 웹은 `index.html`의 `ICONS`에 있는 이름. 없으면 시계 |
| `work` | `true`면 공휴일(`holidays`)과 앱에서 쉬기로 한 날에 빠짐 |
| `eve` | `true`면 다음 날 출근할 때만. 앱에서 다음 날을 쉬기로 하면 빠짐. 웹과 캘린더 파일은 이 값을 안 보니 공휴일 전날은 `skip`에도 적기 |
| `from`, `until`, `skip` | 이 일정만 기간이 다르거나 빠지는 날이 있을 때 |

처음에는 기상과 출근 출발만 울립니다. 다른 일정은 눌러서 나오는 창에서 알람을 켜면 그 시각에 한 번 알려 줍니다. 켠 알람은 「알람」 탭에 모입니다. 첫 화면의 「다음 알람」 스위치로 한 번에 다 켜고 끄고, 꺼 둔 동안에는 카드가 검게 바뀌고 소리 없는 알림이 떠 있습니다. 그 폰에만 저장되고, 시각을 바꿔도 이름과 요일이 같으면 그대로입니다.

## 앱 고치기

`phone/`을 고쳐 올리면 GitHub Actions가 시간표 검사, APK 빌드, 가상 폰(안드로이드 14, 16)에서 알람이 울리는지 확인까지 합니다. `main`이면 릴리스 `phone-latest`의 APK도 바뀝니다.

화면은 토스가 공개한 [디자인 문서](https://tossmini-docs.toss.im/tds-mobile/)의 치수와 회색, 파랑을 참고했습니다. 회색 바탕에 흰 카드, 아래에 떠 있는 탭, 누르면 살짝 작아지는 줄, 아래에서 올라오는 창입니다. 일정 아이콘의 바탕색은 그 시각의 하늘(아침 살구색, 낮 하늘색, 저녁 노을색, 밤 남색)입니다. 웹과 폰 앱이 같은 모양이라 한쪽을 고치면 다른 쪽도 맞춥니다.

글꼴은 [Pretendard](https://github.com/orioncactus/pretendard)(SIL Open Font License)이고 폰 앱은 빌드할 때 받습니다. 아이콘은 [Tabler Icons](https://github.com/tabler/tabler-icons)(MIT)입니다.
