# ZeroDeadZone 1.0 – Mathlab / scroll / Quickstep patch (2026-10-11)

A legutóbbi `ZeroDeadZone-v1.0-mathlab-recents-fix` forrásából készült.

## Változtatások

- Az alkalmazás saját `GestureDetector`-ét használó, függőlegesen görgethető leaf nézeteknél a touch-slop átlépésének **teljes** DOWN→MOVE elmozdulása megmarad. A `mLastFocus` az átváltó MOVE előtt szinkronizálódik, így az utolsó 1–3 pixel sem vész el.
- A biztonságosan, saját scroll-logikával mozgatható Android konténerekben és a leaf canvason az egész pixeles `scrollBy` maradékát (<0,5 képpont) egy visszaállítható, relatív eltolás jeleníti meg. Ez a saját alkalmazási transzlációt nem írja felül. Az alkalmazás natív érintéskezelése megmarad.
- A tisztán függőleges/vízszintes szabványos scrollkonténerek küszöbhatárát az érintett tengelyen számítjuk, nem átlós vektornormával, így a diagonális ujjmozgás nem veszít prefix-pixeleket.
- A Launcher3/Quickstep `PagedView` típusú konténerek saját lapozóútvonalat kapnak. Ezekhez nem követelmény, hogy a `canScrollHorizontally()` true legyen. Az adott konténer `getPageCount`, `getCurrentPage`, `getScrollForPage`, valamint a runtime `mTouchSlop` és `mIsBeingDragged` jelzéseire támaszkodunk.
- A modern `PagedView`-nél az átadási prefix a teljes elmozdulást tartja meg, mivel a natív lapozó a küszöb átlépésekor frissíti az utolsó érintési pozíciót.
- A függőleges kártyaeltüntetés korábbi Quickstep/`BaseSwipeDetector` ága megmaradt.
- A fényerőkezelés, a verzióazonosító és az AOSP testkey-aláírás nem változott.
- A széles körű, ismeretlen scroll-gyökeret felderítő fallback szűkült, így tetszőleges gyökérnézet nem kaphat direkt eltolást pusztán egy `scrollTo`-felülírás miatt.

## Ellenőrzés

- Java 8 célú fordítás
- JVM→DEX ellenőrzés, 0 hiba
- AOSP testkey-azonosítójú JAR-aláírás ellenőrzése
- Egyszerű elmozdulás-számítási tesztek (tests/test_touch_continuity.py)

## Korlátok

A fizikai RedMagic 9 Pro / Android 14 futtatás és a ZTE launcher specifikus natív viselkedés nem tesztelhető ezen a futtatókörnyezeten. A ChatGPT időszakos fekete képernyőjének okát a rendelkezésre álló, csak Mathlabra és Launcherre vonatkozó naplók nem azonosítják. Első lépésként a ChatGPT alkalmazás ZeroDeadZone/LSPosed hatókörből való ideiglenes kivétele és összehasonlító tesztje javasolt.
