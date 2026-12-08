# AOSP testkey for reproducing this release

This project is signed with the publicly distributed AOSP Android testkey, not a private production key. The key files are intentionally not included in the source archive. The prebuilt release APK has already been signed with v1+v2+v3 signature schemes.

To rebuild the APK with the same certificate, obtain `testkey.pk8` and `testkey.x509.pem` from the official AOSP build repository (`target/product/security/`) and put them into this directory. Convert the key to PKCS12 for `jarsigner` with the following commands:

```sh
openssl pkcs8 -inform DER -in signing/testkey.pk8 -nocrypt -out signing/testkey-key.pem
openssl pkcs12 -export -name android -in signing/testkey.x509.pem -inkey signing/testkey-key.pem -out signing/aosp-testkey.p12 -passout pass:android
sh build-v1v2v3.sh
rm -f signing/testkey-key.pem
```

The expected signing-certificate SHA-256 is `A4:0D:A8:0A:59:D1:70:CA:A9:50:CF:15:C1:8C:45:4D:47:A3:9B:26:98:9D:8B:64:0E:CD:74:5B:A7:1B:F5:DC`.

Only the public AOSP testkey is supported; do not substitute an unrelated signing key if binary update compatibility with prior v1.1 APKs is required.
