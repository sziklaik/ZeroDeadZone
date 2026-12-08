# ZeroDeadZone v1.2 - layered swipe test

Kiindulas: mukodo, diagnosztikamentes v1.2 Performance forras.

A 2026-11-10-i Poweramp SwipeOwnerTrace szerint a gyermek AAItemView
kezeli a pre-slop erintest; a szulo ListWidget csak kb. 19 px utan
veszi at az erintest. Az alkalmazas a lapokat translationX-szel mozgatja,
nem View.scrollX-szel, es canScrollHorizontally() false.

Javitas: ugyanilyen felépitesu, alkalmazasfuggetlen horizontalis
lapozok felismerese: egyedi ViewGroup touch+intercept kezelessel,
ket azonos tipusu, meretes, fedesben levo es egymashoz kepest
translationX-szel eltolt kattinthato gyermeknezet. A teljes ablakot
lefedő atlatszo/atengedo reteg alatti ViewGroup is felismerheto.

A valodi erintesi esemenyeket a modul nem modositja, a stock tap/long
press slop marad. A szulo scrollX erteken, rajzolasi celbol megjeleniti
a kis elmozdulast. A native interceptor slop-atlepes utan veszi at a
mozdulatot; a modul az ideiglenes offsetet fokozatosan leepiti.
Kattintas / megszakitas eseten az eltolast visszaallitja.

A kod semmilyen app package name-hez vagy Poweramp osztalynevhez
nem kot modositast. Az eredeti v1.2 Performance APK nem valtozik.

VersionName=1.2, versionCode=10002; AOSP testkey v1+v2+v3.
Nincs diagnosztikai fajliras, Logcat vagy LSPosed-debug kod az APK-ban.

Ellenorizendo keszuleken:
- Poweramp borito elmozdul-e mar az elso nehany pixelnel?
- Van-e visszaugras a kb. 18 px-es atadasnal, illetve felengedesnel?
- A boritora valo tap es long-press tovabbra is mukodik-e?
- Az Opera, Kiwi, Chrome es a gyari bongeszo scroll/pinch normalis-e?

FIGYELEM: csak helyi tesztek tortentek; a Poweramp keszulekes
mukodeset meg nem igazoltuk.
