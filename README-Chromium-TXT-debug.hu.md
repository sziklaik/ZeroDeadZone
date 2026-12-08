# Chromium TXT hibakeresés

A böngésző saját fájlmappájában a ZeroDeadZone a következőket generálja:

`/storage/emulated/0/Android/data/<böngésző tényleges csomagneve>/files/ZeroDeadZone-chromium-trace.txt`

Ha hosszú tesztelés közben a fájl eléri az 5 MiB méretet, a megelőző rész:

`ZeroDeadZone-chromium-trace-previous.txt`

A naplózás az érintési útvonal megváltoztatása nélkül történik, aszinkron módon.
A napló tartalmazza az érintés kezdőpontját, a mozgást, a kattintási toleranciát, a native/editor/bypass állapotokat, a mesterséges görgetőeseményeket, a sikeres/sikertelen eseményátadásokat, valamint a háttérbe és előtérbe kerülést.

A Chromium hibájának megjelenésekor **az alkalmazás elhagyása előtt** másold ki mindkét TXT-t (ha van -previous fájl is), majd csatold ide. Az Android 14 Android/data hozzáférése rootjogosultságot igényelhet.

A Mathlab TXT-je változatlan: `ZeroDeadZone-trace.txt` az alkalmazás saját mappájában.
