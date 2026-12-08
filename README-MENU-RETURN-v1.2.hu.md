# ZeroDeadZone v1.2 - MenuReturn TEST

Kiindulas: az Opera-modositasok elotti, Powerampban mukodo LayeredSwipe v1.2.

Hibajelenseg: az egyedi album-borito lapozo az app megnyitasa utan azonnali,
de menube lepes es visszateres utan a mozgas a normal touch-slop kuszobnel
indulhat csak el.

Diagnosztikai allapot: a korabbi tulajdonosi naplo alapjan egy egyedi
ViewGroup kezeli a horizontalis lapozast; gyermek View-k translationX
eltolasa jelzi a boritok mozgasat. A menubol visszateres UTANI konkret
nezetfa jelenleg nem ismert. A kodban egy plauzibilis felismerezi okot
azonositottunk, a keszulekes javulas tovabbra is tesztelendo.

Valtozasok:
- Az eredeti szigoru, legalabb ket eltolodott, egyforma oldalnezettel
  mukodo felismeres a mar igazolt lapozo szulo- es oldalosztalyat
  futasidoben megjegyzi.
- Ugyanezt a lapozot a kesobbi ACTION_DOWN soran akkor is felismeri,
  ha az egyik oldal atmenetileg nincs a nezethierarchiaban, illetve
  az oldalak translationX eltolasa azonos.
- A felismert oldaltipus geometriajanak es lathatosaganak tovabbra is
  egyeznie kell. Egy uj, nem ismert oldaltipust nem teveszt ossze vele.
- A megtanult lapozofelulet elonyt kap akkor is, ha a menuvaltas miatt
  atmenetileg mas custom-gorgeto jelolt kerulne eloterbe.

Nincs Poweramp-, Opera- vagy mas celalkalmazasi csomagnev-feltetel.
Nem valtoztak a Chromium/Opera/Chrome kezelok, a pinch, a natív
kattintasi es hosszu erintesi tolerancia, a performance-optimalizalas,
sem az eddigi LayeredSwipe vizualis visszaallito mechanizmusa.

A teszt a menubol visszaterest akaratlan elmozditas nelkul szimulalja
az Android nezetekkel. A regi, LayeredSwipe forras ezen a teszten
elhasal, az uj atmegy. Keszuleken probalni kell.

Verzio: 1.2, versionCode 10002, AOSP testkey v1+v2+v3.
Nincs naplozas, sajat UI vagy launcher ikon.

Teszt: megnyitas -> boritolapozas -> menu -> vissza -> ugyanaz a
boritolapozas; tap, hosszu erintes es bongeszok ellenorzese.
