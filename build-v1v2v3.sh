#!/bin/sh
set -eu
cd "$(dirname "$0")"
sh local-build.sh
if [ ! -f signing/testkey.pk8 ] || [ ! -f signing/testkey.x509.pem ]; then
    echo 'Missing AOSP testkey PK8 or certificate in signing/.' >&2
    exit 1
fi
python3 local-toolchain/sign_v1_v2_v3.py localbuild/ZeroDeadZone-v1.2.apk localbuild/ZeroDeadZone-v1.2-v1v2v3.apk --key signing/testkey.pk8 --cert signing/testkey.x509.pem
python3 local-toolchain/verify_v1_v2_v3.py localbuild/ZeroDeadZone-v1.2-v1v2v3.apk
jarsigner -verify localbuild/ZeroDeadZone-v1.2-v1v2v3.apk
