# ZeroDeadZone 1.1 - Chromium capability test

A hivatalos, kiprobalt 1.1 valtozat **valtozatlan referencia**. Ez egy kulon teszt APK, ugyanazzal a csomagazonositoval es verzioval, amely a referencia helyere telepul.

## Kotelezo architekturalis alapelv

**Semmilyen javitas nem lehet egy alkalmazas package name-jehez kotve.** Azonos, futas kozben felismerheto Chromium-/WebView-kepesseg eseten azonos a mukodes, fuggetlenul az alkalmazas elnevezesetol es csomagazonositojatol. Nem keszult Opera-, Chrome-, Ume- vagy Kiwi-csomaghoz kotott specialis ag.

## Chromium-kezeles

1. Ha egy classloader tartalmazza a `org.chromium.ui.gfx.ViewConfigurationHelper.getTouchSlop()` fuggvenyt, a modul a nativ erintesi kuszobot nullara allitja. A `getMinScalingSpan()` erteket is nullara allitja, ha elerheto. Ebben az esetben a valodi erintesi adatokat hasznalja, mesterseges scroll es ketujjas koordinataerosites nelkul.
2. Ha az alkalmazas a Chromium motort a kulon Android WebView-providerbol tolti be, a modult a `WebViewFactory.getProvider()` es a `WebView` inicializalasi utja aktivalja, csomagazonosito vizsgalata nelkul.
3. A teljes kepernyot lefedo nezetek alatt a nativ webtartalom olyan strukturaval is felismerheto, amely ot jellegzetes webes gorgetesi API-t valosit meg. A `android.webkit.WebView` is felismerheto. Nem kell hozza vendor-specifikus osztalynev.
4. Ha a Chromium nativ konfiguracios helper nem all rendelkezesre, megmarad a regi webes elo-gorgetesi utvonal. Ennek vizszintes `AXIS_HSCROLL` elojel-korrekcioja valamennyi Chromium-webtartalomra ervenyes; a nem webes (pl. Compose) utvonal valtozatlan.
5. A nativ mod nem alakitja at a ketujjas `MotionEvent` koordinatakat. Ez elkeruli az Opera eseten korabban tapasztalt pinch-ugrast.

A referencia modul altalanos Android-, Compose-, canvas- es navigacios gorgetesi mechanizmusait nem modositottuk. A `NavigationBubble` egy Chromium-konyvtari osztaly neve, nem egy alkalmazascsomag azonositoja.

## Csomag es alairas

- package: `hu.sziklai.zerodeadzone`
- `versionName`: `1.1`
- `versionCode`: `10001`
- `minSdkVersion`: `26`
- AOSP testkey, APK Signature Scheme **v1 + v2 + v3**
- Nincs indito Activity, ikon, diagnosztikai naplo vagy sajat UI.

A ket APK azonos csomagazonositoju es verziokodu, igy a tesztAPK felulirja a referenciat. A referenciat kulon mentsuk el. Az LSPosed hatokoret valtozatlanul be kell allitani.

## Vizsgalando

- Chrome: azonnali ketujjas nagyitas, ugraskepzes nelkul, es helyes vizszintes gorgetes
- Ume: mindket gesztus tovabbra is azonnali
- Opera: scroll es pinch tovabbra is azonnali, az elso erintes nem okoz zoomugrast
- Kiwi: gorgetes, oldalsav es navigacio nem romlott
- Mas csomagazonositoju Chromium-fork / WebView: ugyanez a felismeresi szabaly ervenyes

A Chromium-konfiguraciot classloaderenkent a Java API jelenlete alapjan azonositjuk. Ha egy bongeszo eltert, atnevezett vagy kizarolag nativ megvalositast hasznal, a konkret API-k hianyozhatnak; ilyen esetben a visszaeso ag eredmenyet kulon kell tesztelni.

## Epites

`sh local-build.sh`: v1 JAR alairasu APK.

`sh build-v1v2v3.sh`: v1+v2+v3 alairasu teszt APK. A `signing/` mappa a forras ZIP-ben nem tartalmazza a magankulcsot. Az AOSP `testkey.pk8`, `testkey.x509.pem`, es a beloluk eloallitott `aosp-testkey.p12` szukseges.

Tesztek: `sh tests/run_generic_chromium_runtime.sh`, `sh tests/run_opera_native_slop_runtime.sh`, `sh tests/run_opera_native_pinch_runtime.sh`, `sh tests/run_chromium_overlay_recovery.sh`, `sh tests/run_native_canvas_harness.sh`, `python3 tests/test_touch_continuity.py`.

A tesztek szimulalt JVM-kornyezetben futnak, es nem bizonyitjak a valodi Opera, Chrome, Ume vagy Kiwi telepitesen mert vizualis viselkedest.
