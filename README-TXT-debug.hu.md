# ZeroDeadZone 1.0 diagnosztikai build

A TXT-napló **nem** az LSPosed-naplóba kerül, hanem minden scope-ba felvett alkalmazás a saját könyvtárába írja:

`/storage/emulated/0/Android/data/<alkalmazás csomagneve>/files/ZeroDeadZone-trace.txt`

Mathlab alkalmazás esetén a korábbi teszt alapján:
`/storage/emulated/0/Android/data/us.mathlab.android/files/ZeroDeadZone-trace.txt`

Chromium-alapú böngészőnél a csomagnév eltérhet, a fájlt a böngésző saját Android/data mappájában keresd. Android 14 alatt ehhez a fájlkezelőnek root vagy megfelelő SAF/ADB-hozzáférés kellhet.

1. Telepítsd az APK-t a korábbi verzió fölé, ugyanazzal az AOSP testkey-aláírással.
2. Indítsd újra az érintett alkalmazásokat (szükség esetén a telefont).
3. Mathlabban lassan görgess párszor, Chromiumban görgess és próbálj kattintani; ha előjön a kis lépésenkénti bug, előbb másold ki a fájlt, csak utána lépj ki az appból.
4. Csatold a Mathlab és a böngésző külön TXT-naplóját.

A régi javításokhoz képest a Chromium ismét kap azonnali előgörgetést; a Mathlab 1–2 pixeles driftjét ez a diagnosztikai build nem bizonyítottan szünteti meg.
