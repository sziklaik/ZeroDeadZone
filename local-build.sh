#!/bin/sh
set -eu
cd "$(dirname "$0")"
B="$PWD/localbuild"
KEY="$PWD/signing/aosp-testkey.p12"
if [ ! -f "$KEY" ]; then
  echo "Missing signing/aosp-testkey.p12. Create it from the public AOSP testkey.pk8 and testkey.x509.pem (alias/password: android)." >&2
  exit 1
fi
rm -rf "$B"
mkdir -p "$B/stubs" "$B/classes" "$B/reports"
find local-toolchain/stubs -name '*.java' > "$B/stub-sources.txt"
javac --release 8 -g:none -d "$B/stubs" @"$B/stub-sources.txt"
find app/src/main/java -name '*.java' > "$B/app-sources.txt"
javac --release 8 -g:none -cp "$B/stubs" -d "$B/classes" @"$B/app-sources.txt"
python3 local-toolchain/jvm_to_dex.py "$B/classes" "$B/classes.dex"
python3 local-toolchain/verify_dex.py "$B/classes.dex" | tee "$B/reports/dex-validation.txt"
python3 local-toolchain/axml.py build app/src/main/AndroidManifest.xml "$B/AndroidManifest.xml" > "$B/reports/manifest-validation.json"
python3 - "$B" <<'PY'
import sys,zipfile,pathlib
b=pathlib.Path(sys.argv[1])
with zipfile.ZipFile(b/'unsigned.apk','w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
 z.write(b/'AndroidManifest.xml','AndroidManifest.xml')
 z.write(b/'classes.dex','classes.dex')
 z.write('app/src/main/assets/xposed_init','assets/xposed_init')
PY
jarsigner -keystore signing/aosp-testkey.p12 -storetype PKCS12 -storepass android -keypass android -sigalg SHA256withRSA -digestalg SHA-256 -signedjar "$B/ZeroDeadZone-v1.0.apk" "$B/unsigned.apk" android
jarsigner -verify -verbose "$B/ZeroDeadZone-v1.0.apk" > "$B/reports/apk-signature-verification.txt"
CERT_SHA256=$(keytool -printcert -jarfile "$B/ZeroDeadZone-v1.0.apk" | awk -F'SHA256: ' '/SHA256:/{print $2; exit}')
EXPECTED_CERT_SHA256='A4:0D:A8:0A:59:D1:70:CA:A9:50:CF:15:C1:8C:45:4D:47:A3:9B:26:98:9D:8B:64:0E:CD:74:5B:A7:1B:F5:DC'
if [ "$CERT_SHA256" != "$EXPECTED_CERT_SHA256" ]; then
  echo "Unexpected signing certificate SHA-256: $CERT_SHA256" >&2
  exit 1
fi
printf '%s\n' "$CERT_SHA256" > "$B/reports/certificate-sha256.txt"
unzip -t "$B/ZeroDeadZone-v1.0.apk" > "$B/reports/zip-test.txt"
sha256sum "$B/ZeroDeadZone-v1.0.apk" > "$B/reports/sha256.txt"
echo "BUILT $B/ZeroDeadZone-v1.0.apk"
