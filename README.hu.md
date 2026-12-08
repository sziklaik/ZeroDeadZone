# ZeroDeadZone 1.0

Éles 1.0 kiadás.

- csomag: `hu.sziklai.zerodeadzone.v100`
- versionCode: `10000`
- versionName: `1.0`
- minimum Android API: 26
- Xposed API: 82+

## Működési elv

A ZeroDeadZone nem célalkalmazás-package nevek alapján működik. A futás közben észlelt UI- és gesture-képességek döntik el az alkalmazott útvonalat.

- A szabványos Android scrollkonténerek megtartják a natív click/long-press touch slopot. Csak az egyébként elvesző pre-slop elmozdulás jelenik meg közvetlen pixeles prefixként, majd a natív scroll/fling veszi át. A direct prefix tengelytudatos: egy egytengelyes host soha nem kap mesterséges elmozdulást a merőleges tengelyen, és egy merőleges gesture nem mozdít el pager/carousel konténert.
- A saját `GestureDetector`-rel rendelkező egyedi leaf canvas View-k az első MOVE eseménytől a **saját natív `onScroll` listenerüket** kapják meg. A ZeroDeadZone az ilyen nézetek `scrollY`/`translationY` értékét nem állítja, mert az a natív rajzolással összeadódhat. A detektor `mLastFocus` mezője előrehalad a manuálisan már továbbított mintákkal, ezért a natív küszöb átlépésekor nem történik dupla görgetés. A valódi koppintás toleranciája változatlan. Ha egyedi leaf nézet nem rendelkezik felismerhető saját `GestureDetector`-rel, megmarad a korábbi, visszaállítható vizuális prefix.
- Ismeretlen/custom tartalomscrollnál a framework `GestureDetector` az elsődleges pre-slop út, még olyan hibrid processben is, amely máshol Compose-ot tartalmaz. A generic-wheel csak a valódi MOVE lefutása után, fallbackként aktiválódik, ha egyetlen framework detector sem fogyasztotta el a prefixet; így nincs dupla scroll. A natív tap/double-tap/long-press állapot változatlan marad.
- A framework `ScaleGestureDetector` pinch-felismerése azonnali; Chromium/WebView külön, motor-képesség alapján felismert pinch-útvonalat használ.
- A Chromium/WebView megtartja a natív touch slopot és szövegszerkesztési gesztusokat. Aktív szövegmezőn kívül külön generic-scroll prefix pótolja a pre-slop elmozdulást; szerkesztés közben a gesture teljesen natív marad.
- Compose alatt csak a stabil `AndroidComposeView` határra támaszkodunk, privát/obfuszkált foundation-osztályokra nem. A natív touch slop megmarad, a pre-slop mozgást külön generic-scroll prefix adja hozzá. Aktív szövegszerkesztéskor nincs synthetic prefix. Az első valódi Compose `LONG_PRESS` haptic után az adott fizikai érintés hátralévő része teljesen natív marad, az ugyanazon gesture-en belüli ismétlődő LONG_PRESS haptic pedig elnyomásra kerül.
- A natív `SeekBar`/`AbsSeekBar` és Material Slider intrinszikus direct-drag kontroll. Custom kontroll csak akkor kaphat 0 normál touch slopot, ha seek/wave/slider/scrub/knob jellegű és ténylegesen saját touch/intercept kezelése van.
- A custom vízszintes pagerek megtartják a natív paging slopot és touch streamet. A pre-slop vizuális prefix `scrollX`-szel történik; synthetic `HSCROLL` page-step esemény nincs. A horizontális pager/carousel saját framework `GestureDetector`-e ownership barrierként működik, ezért egy merőleges child gesture nem mozdíthatja el korán a szomszédos lapokat/kártyákat; a beágyazott tartalom saját detectora ettől még használhat pre-slop prefixet. Ha futás közben elérhető a Launcher3/Quickstep `BaseSwipeDetector` képesség, a merőleges kártya-dismiss gesture az első pixeltől csak az érintett kártyán kap `translationY` prefixet; a natív drag indulásakor ezt ugyanabban a dispatchben a detector teljes DOWN→MOVE elmozdulása váltja fel, így a szomszédos kártyák helyben maradnak.

## Kompatibilitási megjegyzés

A Compose-út szándékosan nem függ privát/obfuszkált Compose-belsőktől. Ennek kompromisszuma, hogy egyes Compose click-elemek a külön generic-scroll prefixet kis ujjmozgásnál scroll-aktivitásként értelmezhetik. Az aktív szövegszerkesztést az `onCheckIsTextEditor()` védi. Nem szerkeszthető szöveg kijelölésénél az első tényleges long-press haptic után a synthetic prefix leáll az adott érintés végéig, hogy a szenzorzaj ne triggereljen ismétlődő selection/long-press hapticot.

Ezek az 1.0 tudatos kompatibilitási kompromisszumai, nem alkalmazás-specifikus kivételek.

## Aláírás

A release APK-k a nyilvános AOSP testkey-jel vannak aláírva. A kulcsanyag nincs benne a forráscsomagban; lásd `signing/README.txt`.
