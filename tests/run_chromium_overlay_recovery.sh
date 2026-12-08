#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
B="${TMPDIR:-/tmp}/zdd-chromium-overlay-harness-$$"
mkdir -p "$B"
trap 'rm -rf "$B"' EXIT
javac --release 8 -g:none -cp localbuild/stubs:localbuild/classes -d "$B" \
  tests/native-stubs/org/chromium/chrome/browser/gesturenav/NavigationBubble.java \
  tests/ChromiumOverlayRecoveryHarness.java
java -cp "$B":localbuild/stubs:localbuild/classes ChromiumOverlayRecoveryHarness
