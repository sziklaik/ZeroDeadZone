# ZeroDeadZone v1.1 – Chromium pinch diagnosztikai teszt

A hivatalos v1.1 változatlan referencia. Ez a teszt az előző, alkalmazáscsomag-független Chromium-tesztváltozatból készült. A változtatás nem érinti a már helyes vízszintes és függőleges görgetést.

A Chromium natív touch-slop és natív min-scaling-span hookja továbbra is független az alkalmazás package name-jétől. A teszt ellenőrzi, hogy ténylegesen meghívják-e a hookolt metódusokat, és hogy a böngésző használ-e Android ScaleGestureDetector-t. Az utóbbira most Chromium-folyamatban is települ a meglévő, önálló pinch-küszöböt megszüntető hook; ha mindkét natív Chromium-hook települt, annak natív gesztusfolyamát érintetlenül hagyja.

A teszt a logcat `ZDZPinch` címkéjén naplóz kis mennyiségű információt a hookok telepítéséről és a kétujjas gesztus indulásáról. Webcímek, oldalcímek, oldalszövegek és a teljes érintési koordinátasor nem kerülnek a naplóba. Ez kizárólag diagnosztikai tesztverzió; a véglegesből a naplózó sorokat eltávolítjuk.

Telepítés után a böngésző teljes újraindítása szükséges. A teszt után `su -c 'logcat -d -s ZDZPinch:I' > /sdcard/Download/ZeroDeadZone-pinch-probe.txt` segítségével mentsd el a naplót (a pontos logcat-irányítás készülékfüggő). A Google Chrome-ban lassú, nagyon kis elmozdulású pinch-csel ellenőrizd az indulást, és ellenőrizd az Operát/Ume-ot is.

Csomagazonosító: hu.sziklai.zerodeadzone, versionName: 1.1, versionCode: 10001; AOSP testkey v1+v2+v3.
