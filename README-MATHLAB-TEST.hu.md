# ZeroDeadZone v1.2 – Mathlab equation-workspace test

Ez egy célzott TESZTBUILD a Mathlab Graphing Calculator egyenletlistájának
függőleges görgetéséhez. A v1.2 forrására épül.

## Mi változott?

A v1.2 már tartalmaz `installNativeCanvasImmediateTouch()` hookot a
saját belső függőleges offsettel (`getOffsetY` / `setOffsetY`),
GestureDetectorral, VelocityTrackerrel és két OverScrollerrel rendelkező
közvetlen View-utód vásznakhoz. Viszont a felfedezését korábban a
`View.canScrollVertically()` vagy `canScrollHorizontally()` igaz eredménye
feltételezte. Egy egyedi matematikai vászon nem feltétlenül tesz így.

Most a szigorúan ellenőrzött natív vásznakat ettől függetlenül is
felismerjük, a standard widgetek érintése nélkül. A már meglévő hook
csak az egyujjas MOVE idejére módosítja a vászon belső touch-slop mezőjét
1-re, és azonnal visszaállítja. A nyers MotionEvent események és az
Android GestureDetector tap/long-press küszöbei nem módosulnak.

A hiányos natív struktúrájú osztályok automatikus patch-elése
meghiúsul. A felismerés célalkalmazás-nevektől, csomagnevektől és
konkrét célosztály-nevektől független, de a módszernevek és mezők
szigorú strukturális ellenőrzését használja. Ezért nem minden egyedi
vászon támogatott automatikusan.

## Telepítés és teszt

- Azonos package és AOSP testkey tanúsítvány, mint a feltöltött v1.2; azonos versionCode (10002) és versionName (1.2) mellett a meglévő 1.2 helyére telepíthető.
- LSPosedben a Mathlab Graphing Calculator legyen kijelölve a modulhoz.
- Zárd be teljesen és indítsd újra a Mathlabot.
- A Calc/Graph munkaterületen több képletsor mellett teszteld a lassú,
  1–5 pixeles függőleges scrollt, majd a normál kattintást, hosszú
  nyomást, irányváltást és a görgetési határokat.
- Az APK szintaktikai, JVM szimulációs, DEX és aláírásellenőrzése sikeres;
  a Mathlab valós eszközös működése NINCS igazolva.

Ha a Mathlab továbbra sem görget az első pixeltől, a következő lépés
az érintett Mathlab-verzió APK-jának elemzése, nem egy újabb találomra
beillesztett mozgásszimuláció.
