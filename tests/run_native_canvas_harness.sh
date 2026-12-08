#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
B="${TMPDIR:-/tmp}/zdd-mathlab-harness-$$"
mkdir -p "$B"
trap 'rm -rf "$B"' EXIT
javac --release 8 -g:none -cp localbuild/stubs:localbuild/classes -d "$B" \
  tests/native-stubs/android/view/GestureDetector.java \
  tests/native-stubs/android/widget/OverScroller.java \
  tests/NativeCanvasHookHarness.java
java -cp "$B":localbuild/stubs:localbuild/classes NativeCanvasHookHarness
