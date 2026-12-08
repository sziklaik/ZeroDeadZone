# ZeroDeadZone Opera NativeSlop v1.6 — kísérleti változat

A forrás a ZeroDeadZone v1.0 változatára épül; a korábbi v1.1–v1.5 OperaProbe-mechanizmusok nincsenek benne.

## Az egyetlen célzott változtatás

- Az Opera képernyőjét fedő `HiddenFragmentContainer` mögül a `ChromiumContainerView` leszármazott görgetőnézetét a modul felismeri, és nem az általános `scrollBy`-útvonalon kezeli.
- Csak az `com.opera.browser` alkalmazásfolyamatban a Chromium `org.chromium.ui.gfx.ViewConfigurationHelper.getTouchSlop()` eredményét `0.0f`-ra módosítja. Az Android rendszer- és az Opera UI-gesztusküszöbeit nem állítja át.
- Opera webtartalomnál a valódi `ACTION_DOWN`, `ACTION_MOVE`, `ACTION_UP` események eredeti útját használja. Nem alkalmaz külön `ACTION_SCROLL`-előgörgetést, `scrollBy`-t, időzítőt, képkocka-összevonást vagy 1–2 pixeles küszöböt.
- A v1.0 többi alkalmazásra vonatkozó logikája változatlan. A v1.0 pinch-mechanizmusa megmaradt.

## Korlát

Ez az első natív-küszöbös próba. A tesztközegben az útvonalat és az eseménymentes működést ellenőriztük, de a tényleges Opera Chromium-verzió gesztusfelismerését csak a készüléken lehet igazolni. A nulla natív touch slop következménye lehet, hogy egy enyhén megmozdult koppintás görgetésnek számít, és egyes linkek, hosszú érintések vagy szövegkijelölések nem megfelelően működnek. Ha ez előfordul, a változat nem alkalmas végleges használatra.

## Telepítés

- Diagnosztikai modul csomagazonosítója: `hu.sziklai.zerodeadzone.diag`, versionCode: `10007`. Az előző OperaProbe-ra telepíthető, azonos aláírással.
- LSPosed-hatókör: Opera (`com.opera.browser`). Az eredeti `hu.sziklai.zerodeadzone.v100` modult az Operára ne engedélyezd egyidejűleg.
- A modulnak nincs indítóikonja.

Opera újraindítása:

```sh
su -c 'am force-stop com.opera.browser'; monkey -p com.opera.browser -c android.intent.category.LAUNCHER 1
```

Ellenőrzés a naplóban: a `ZeroDeadZone-chromium-trace.txt` `DOWN` soraiban az `nativeOperaSlop=true` és `nativeSlopReads>0` azt jelzi, hogy a külön Chromium-helper metódust a processz meghívta. Ez nem azonos a vizuális görgetés sikerével.

```sh
su -c 'for f in /sdcard/Android/data/com.opera.browser/files/ZeroDeadZone-chromium-trace*.txt; do [ -f "$f" ] && cp "$f" "/sdcard/Download/${f##*/}"; done'
```

Az APK telepítése előtt menthető a korábbi v1.5 APK, ha a natív próba kattintási problémát okoz.
