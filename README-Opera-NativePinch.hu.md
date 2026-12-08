# ZeroDeadZone Opera NativePinch v1.7

A v1.6 forrására épülő célzott javítás a kétujjas nagyítás kezdeti ugrásához.

A v1.6 helyesen felismerte az Opera Chromium-ablakát, és a Chromium `getTouchSlop()` eredményét nullára állította, ezért az egyujjas natív görgetés azonnal megindult. Ugyanakkor a felismerés aktiválta a régi Chromium pinch-gyorsító útvonalat is, amely a két érintési pont közti távolságot mesterségesen felszorozta. Ez a második ujj letétele után hirtelen nagyításnak látszódhatott.

## Javítás

- Az Opera natív touch-slop módjában a v1.0-ból származó kétujjas `MotionEvent`-koordinátaerősítést letiltottuk.
- A kétujjas érintést a Chromium az eredeti, módosítatlan koordinátákkal kapja. Semmilyen mesterséges `ACTION_SCROLL`, PINCH vagy `scrollBy()` eseményt nem küldünk Opera webtartalomhoz.
- A natív azonnali egyujjas görgetés, a `getTouchSlop()` hook és a Chromium felületfelismerés a v1.6-hoz képest változatlan.
- A többi alkalmazás, köztük a Kiwi, változatlan.

## Telepítés és ellenőrzés

A csomagazonosító azonos a v1.6-éval (`hu.sziklai.zerodeadzone.diag`), versionCode `10008`, aláírás azonos. Az eredeti ZeroDeadZone v1.0 modult az Operára ne engedélyezd ugyanakkor.

Az Opera újraindítása:

```sh
su -c 'am force-stop com.opera.browser'; monkey -p com.opera.browser -c android.intent.category.LAUNCHER 1
```

Ellenőrizd, hogy egy ujjal azonnal és megszakítás nélkül görget-e, két ujjal pedig a második ujj letétele nem okoz-e hirtelen zoomugrást. A tényleges Chromium pinch-kezelés csak készüléken vizsgálható.
