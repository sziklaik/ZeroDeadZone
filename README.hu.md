# ZeroDeadZone 1.2 – Mathlab teszt

Azonnali görgetés és kétujjas nagyítás LSPosed-modullal, a natív kattintási és
hosszú érintési tolerancia megőrzésével.

- Csomagazonosító: `hu.sziklai.zerodeadzone`
- Verzió: `1.2`, verziókód: `10002`
- Minimum Android: 8.0 (API 26)
- Aláírás: nyilvános AOSP testkey, v1 + v2 + v3
- Nincs indítóikon, külön alkalmazásfelület, diagnosztikai naplózás vagy
  konkrét alkalmazáscsomag-azonosítóra vonatkozó javítás.

A Chromium-forkok eltérhetnek a vízszintes egérgörgő előjelkezelésében.
A v1.2 a kizárólag böngészős, érintésből származtatott görgetési előtagot
`SOURCE_MOUSE` + `TOOL_TYPE_FINGER` eseménnyel küldi. Ez megtartja a régebbi
Chromium-kompatibilitást, de nem aktiválja az újabb Chromium fizikai egerekre
vonatkozó vízszintes előjelváltását. Nem használ böngészőnevet vagy package ID-t.

A v1.1 többi, készüléken működő gesztusútvonala érintetlen. A tényleges
Kiwi-/Chrome-/Opera-/WebView-viselkedés készülékes ellenőrzést igényel.

A forrás újraépítéséhez a nyilvánosan hozzáférhető AOSP testkey
`testkey.pk8` és `testkey.x509.pem` fájljai és az azokból előállított
`signing/aosp-testkey.p12` fájl szükséges. A forrás ZIP nem tartalmaz kulcsot.

Teljesítményoptimalizált v1.2: azonos 10002 verziókód, változatlan gesztuskezelés. A jelen tesztváltozat ugyanazokat a verzióazonosítókat használja.

## Általános natív vászon-felismerés tesztje (Mathlab felületen)

A natív, saját offsettel görgető képletvásznakat most akkor is felismeri,
ha a View.canScrollVertically()/canScrollHorizontally() hamis. A módosítás
a kizárólag egyujjas ACTION_MOVE idejére csökkentett, majd visszaállított
belső slopot használja. Eszközös ellenőrzés szükséges.
Lásd: README-MATHLAB-TEST.hu.md.
