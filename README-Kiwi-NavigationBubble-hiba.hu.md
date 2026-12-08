# ZeroDeadZone – Kiwi / Chromium beragadt navigacios reteg

A modul a Kiwi 139-es verzioban tenylegesen azonosithato olyan esetet
kezeli, amikor a browser webtartalmat kitakaro `NavigationBubble`
gesztusnavigacios nezet a korabbi swipe utan is a lap felett marad.

Telepites utan ujrainditas, es a Kiwi Browser ujrainditasa javasolt.
Erinteseket a rendszer tovabbra is az eredeti felhasznaloi esemennyel
kapja; az uj funkcio csak uj `ACTION_DOWN` pillanataban ellenoriz.
350 ms grace idon belul es aktiv animacio alatt nem avatkozik be.

Chromium naplo:
`/storage/emulated/0/Android/data/com.kiwibrowser.browser/files/ZeroDeadZone-chromium-trace.txt`

Erdemes keresni a `NAV OVERLAY RECOVER`, `NAV OVERLAY OBSERVED`
es `NAV OVERLAY SKIP` kifejezeseket. A telefonos mukodes meg nem igazolt.

Ez a build nem szunteti meg az eredeti ideiglenes egérgörgő-esemenyek
es a webes kattintasok kozelelni problemat; annak kulon javitasa
szukseges lehet a popup beragadas kivalto okahoz.
