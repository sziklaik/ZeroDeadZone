# ZeroDeadZone 1.0 – Mathlab natív érintési küszöb

## Forrás: a felhasználó által feltöltött Mathlab `base.apk`

A `classes2.dex` szerkezetét és releváns DEX-utasításait elemeztük.

- `us.mathlab.android.math.MathView$c` a `GestureDetector.SimpleOnGestureListener` leszármazottja, de **nincs saját `onScroll` implementációja**. A korábbi korai `onScroll` hívások ezért nem mozgatták a tartalmat.
- `MathView` a konstruktorában a `ViewConfiguration.getScaledTouchSlop()` eredményét a `T` egész mezőbe menti. A `GestureDetector` küszöbe ettől független.
- A `MathView.onTouchEvent()` egyujjas MOVE eseménynél a saját `D` (függőleges) és `E` (vízszintes) húzásjelzőit a `T` értékhez viszonyított elmozdulások alapján aktiválja. A normál függőleges elmozdulást a saját `X()` eljárása dolgozza fel, a belső `w` float eltolást állítva.
- Az Android szabványos `View.scrollY` ettől független, és Mathlab esetén 0 lehet végig.

## Javítás

A modul az alkalmazáscsomagnév helyett csak a futó nézet alábbi képességei alapján engedélyezi a célzott hookot: natív `getOffsetY()`/`setOffsetY(float)` belső eltolás, `computeScroll()`, függőleges scroll-offset metódus, saját érintéskezelő, egy `GestureDetector`, egy `VelocityTracker`, két `OverScroller`, valamint a `ViewConfiguration` slopjával egyező, egyértelműen azonosítható egész mező. A vizsgált bináris változat saját `D`/`E` húzásjelzőinek jelenlétét és típusát is ellenőrzi. Ha egy feltétel nem teljesül, a specifikus útvonal nem kapcsol be.

Amíg **egy ujj MOVE** eseményét a nézet *saját* `onTouchEvent` metódusa feldolgozza, a mentett `T` küszöböt ideiglenesen **1 pixelre** állítjuk, és a metódus visszatérése után visszaállítjuk. Az eredeti `GestureDetector` slopját nem módosítjuk, így a kattintási felismerés küszöbe változatlan. A húzási `D`/`E` jelzőket DOWN kezdetén és UP/CANCEL végén nullázzuk, mert a saját GestureDetector által elfogadott rövid kattintás a `MathView.onTouchEvent` natív állapot-visszaállítását átugorhatja. Többujjas MOVE esetén nincs küszöbcsökkentés.

A célzott nézet gesztusánál a ZeroDeadZone **nem** küld szintetikus egérgörgőt, **nem** hívja a listener örökölt `onScroll` metódusát, **nem** használ `View.scrollBy()` vagy `View.translationY` előmozgatást. Az elmozdulást a Mathlab natív `X()` / belső állapotgépének saját logikája állítja elő.

A Chromium gördítési/kattintási implementációja, annak forgó TXT-diagnosztikája, a Quickstep, a fényerő- és Compose-kezelés nem módosult.

## Diagnosztika

`/storage/emulated/0/Android/data/us.mathlab.android.calc.edu/files/ZeroDeadZone-trace.txt`

Jelzők: `CANVAS NATIVE installed`, `CANVAS NATIVE active`, `CANVAS NATIVE BEFORE`, `CANVAS NATIVE AFTER` és `CANVAS NATIVE END`. A natív tényleges `getOffsetY()` értékét mérjük, nem a félrevezető `View.scrollY`-t.

## Ellenőrzési korlát

A gépi kód visszafejtésével igazolt az érintési küszöb és a belső eltolási útvonal. Desktopon ellenőrzött a Java/DEX-fordítás, az AOSP testkey-aláírás és a natív küszöb ideiglenes beállítását szimuláló teszt. A telefonos Mathlab-viselkedés továbbra is valós készüléken ellenőrizendő.
