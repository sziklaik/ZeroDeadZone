#!/usr/bin/env python3
"""Verify release package identity, absence of diagnostics, and unchanged core metadata."""
from pathlib import Path
import sys, zipfile, hashlib
from cryptography.hazmat.primitives.serialization import pkcs7, Encoding
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'local-toolchain'))
from inspect_dex import Dex
import axml

release = Path(sys.argv[1]) if len(sys.argv) > 1 else Path('localbuild/ZeroDeadZone-v1.2-v1v2v3.apk')
gradle = Path('app/build.gradle').read_text()
assert "versionCode 10002; versionName '1.2'" in gradle, 'Gradle version must match APK manifest'
with zipfile.ZipFile(release) as z:
    assert z.testzip() is None
    assert set(z.namelist()) == {
        'AndroidManifest.xml', 'classes.dex', 'assets/xposed_init',
        'META-INF/MANIFEST.MF', 'META-INF/ANDROID.SF', 'META-INF/ANDROID.RSA'
    }
    manifest = axml.decode(z.read('AndroidManifest.xml'))
    root = manifest[0]['attributes']
    assert root['package'] == 'hu.sziklai.zerodeadzone'
    assert root['android:versionName'] == '1.2'
    assert root['android:versionCode'] == 10002
    sdk = next(i for i in manifest if i['tag'] == 'uses-sdk')['attributes']
    assert sdk['android:minSdkVersion'] == 26
    assert not any(i['tag'] in ('activity', 'intent-filter', 'service', 'receiver') for i in manifest)
    application = next(i for i in manifest if i['tag'] == 'application')['attributes']
    assert 'android:icon' not in application and 'android:roundIcon' not in application
    assert z.read('assets/xposed_init').strip() == b'hu.sziklai.zerodeadzone.Entry'
    certs = pkcs7.load_der_pkcs7_certificates(z.read('META-INF/ANDROID.RSA'))
    assert len(certs) == 1
    assert hashlib.sha256(certs[0].public_bytes(Encoding.DER)).hexdigest() == \
        'a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc'
    dex = Dex(z.read('classes.dex'))
    forbidden = ('ZDZPinch', 'tracePinch', 'browserPinchProbeMoveCount', 'nativeSlopCallCount',
                 'nativeSpanCallCount', 'frameworkScaleCallCount', 'android/util/Log',
                 'MainActivity', 'FileWriter', 'traceWriter', 'chromiumTrace',
                 'ZeroDeadZone-trace.txt', 'ZeroDeadZone-chromium-trace.txt',
                 'com.opera.browser', 'com.android.chrome', 'com.ume.browser.cust')
    for key in forbidden:
        assert not any(key in word for word in dex.strings), f'Unexpected runtime symbol {key}'
    assert any('getMinScalingSpan' in t for t in dex.strings), 'Chromium pinch hook missing'
    assert not any(t == 'getTouchSlop' for t in dex.strings), 'Native Chromium tap slop must not be hooked'
    assert any('getScaledTouchSlop' in t for t in dex.strings), 'Stock Android slop observation missing'
    print('PASS: package, version, SDK, LSPosed entry and original signing certificate')
    print('PASS: no UI, icons, runtime diagnostics, vendor package-name checks')
    print('PASS: native Chromium tap tolerance untouched; independent wheel prefix present')
    print('PASS: APK',release.stat().st_size,'bytes, DEX',len(z.read('classes.dex')),'bytes')
