# ZeroDeadZone v1.0 – Chromium / Kiwi NavigationBubble overlay recovery

## Empirikus hibaazonositas

A felhasznalo 2026-10-11-i Kiwi Browser 139 APK-jabol es a kb. 4.3 MB-os
Chromium rolling TXT-bol visszafejtve.

- A 231-es gesztus es a 232-es gesztus kozott a touch-target `CE`-rol
  `rs1`-re valt, ugy hogy a kovetkezo 21 gesztus mind a `rs1` view-ra erkezik.
- `CE` a tenyleges Chromium weblap kontener; `rs1` egy obfuszkalt, teljes
  feluletu navigacios ViewGroup, amelynek kozvetlen gyereke a stable-name
  `org.chromium.chrome.browser.gesturenav.NavigationBubble`.
- `rs1` tulajdonosa `lg0 extends FrameLayout` es a gyerek beszurasakor VISIBLE;
  a gyerek eltavolitasakor (ha mar nem marad gyerek) GONE.
- A Kiwi eredeti `kg0.run` tisztitasa `ViewGroup.removeView(rs1)` hivas.
- A hibas periodusban nincs egyetlen Chromium elogorgeto WHEEL sem,
  mert browserMode=false, a webes ContentView helyett az overlay van folul.
- A log nem bizonyitja, hogy pontosan miert maradt az overlay folul.
  A sok apro, szintetikus touch+mouse WHEEL esemeny es a tap-rollback tovabbra
  is kulon kezelendo gyanus kerdes, de ebben a buildben a Chromium scroll
  algoritmusa szandekosan erintetlen.

## Javitas

Az Activity.dispatchTouchEvent uj DOWN esemenyenel, CSAK Chromium-processzben,
ha a target egy kozvetlen NavigationBubble gyerekkel rendelkezo ViewGroup,
es annak egyeduli szuloje egy meg lathato dedikalt FrameLayout,
akkor 350 ms gesztusmentes ido es utan is befejezodott animacio eseten
atmenetileg GONE-ra allitja a tulajdonost, es ellenorzi a tenyleges
Chromium weblap kontener lathatosagat az adott koordinatan.

Ha ott a valodi ContentView volt, a Kiwi sajat `owner.removeView(wrapper)`
eltavolitasi utvonalan bontja a beragadt navigacios reteget.
A kovetkezo valodi DOWN ezutan mar a Chromium webtartalomhoz kerul.
Ha barmely feltetel hianyzik, nem modositja a feluletet.

## TXT jelek

A Chromium `ZeroDeadZone-chromium-trace.txt` fajlban:

- `NAV OVERLAY RECOVER`: a beragadt layer tenyleges eltavolitasa.
- `NAV OVERLAY OBSERVED`: meg a grace idon belul vagyunk.
- `NAV OVERLAY SKIP`: eltavolitani nem biztonsagos; az ok naplozva.

## A tobbi erintesi utvonal

Chromium kezdeti WHEEL prefix, pinch, szerkesztesi orseg,
Mathlab eredeti app-kodbeli slop ideiglenes felulirasa,
Quickstep, Compose es fenyero kezeles valtozatlan.
A felhasznalo kulon kerte, hogy az azonnali Chromium scroll ne vesszen el.

## Ellenorzes

- Kiwi 139 classes.dex strukturaverifikacio (`tests/verify_kiwi_navigation_overlay_dex.py`).
- Fiktiv Chromium view hierarchia: hat helyreallitasi es vedelmi eset;
  `tests/run_chromium_overlay_recovery.sh`.
- Korabbi Mathlab canvas, Quickstep, TXT es tobbi regresszios teszt.
- Java->DEX forditas, DEX validalas, AOSP public testkey alairas, ZIP test.

**Nem valodi telefonon tesztelt eredmeny.**
