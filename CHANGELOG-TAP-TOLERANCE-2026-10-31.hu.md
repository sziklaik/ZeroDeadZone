# ZeroDeadZone v1.1 – kattintási tolerancia teszt

A változat a 2026. október 31-i végleges v1.1 kiadás **másolata**, önálló tesztbuild.
Az eredeti ZeroDeadZone-v1.1-Release.apk referenciafájlt nem módosítja.

## A hiba forrása

A referencia-verzió minden felismert Chromium-alapú megjelenítőnél nullára írta a
`org.chromium.ui.gfx.ViewConfigurationHelper.getTouchSlop()` eredményét. Ez
nemcsak a görgetés kezdetére, hanem a natív koppintás és hosszú érintés
mozgástoleranciájára is hatott. Kisebb érintési jitter így megszakíthatta
a kattintásra vagy hosszú érintésre váró gesztust.

## Változtatások

- A natív Chromium `getTouchSlop()` metódus eredményét **nem módosítjuk**.
- Az eredeti Android/Chromium egyujjas gesztusfolyam megmarad. A normál, natív
  tolerancián belül az eredeti v1.0 kódból örökölt `ACTION_SCROLL`-előgörgetés
  ad azonnali vizuális visszajelzést. Az előgörgetést a modul felengedéskor
  visszafordítja, ha a tényleges elmozdulás nem lépte át a toleranciát.
- A nagyobb húzást az eredeti natív Chromium görgetés folytatja.
- A Chromium és WebView nézetek felismerése továbbra is kizárólag strukturális:
  nincs alkalmazás-package-name alapján aktivált javítás.
- A natív `getMinScalingSpan()` küszöb módosítása és az eredeti kétujjas
  gesztus-fallback megmaradt, de a natív `touchSlop` visszaállítása miatt a
  pinch működését a készüléken újra ellenőrizni kell.
- Nincs naplózó vagy diagnosztikai funkció az APK-ban.

## Build

A csomagazonosító `hu.sziklai.zerodeadzone`; `versionName=1.1` és
`versionCode=10001` változatlan. MinSdk 26. AOSP testkey v1/v2/v3 aláírás,
azonos tanúsítvánnyal. Nincs ikon vagy saját aktivitás.

## Készülékes ellenőrzés

1. Kattintás linkre apró ujjremegéssel, egynél több böngészőben.
2. Hosszú érintés linkre és kijelölhető szövegre, a toleranciazónán belül.
3. Azonnali egyujjas görgetés, lassú és hosszú húzással, vízszintesen is.
4. Pinch-to-zoom azonnali és ugrásmentes indulása.

A helyi tesztek nem helyettesítik a Chromium natív gesztusfelismerőjének
valós készüléken történő ellenőrzését.
