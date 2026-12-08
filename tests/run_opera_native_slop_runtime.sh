#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p localbuild/tests
javac --release 8 -g:none -cp localbuild/classes:localbuild/stubs -d localbuild/tests tests/com/opera/android/browser/chromium/ChromiumContainerView.java tests/org/chromium/ui/gfx/ViewConfigurationHelper.java tests/ia5.java tests/OperaNativeSlopRuntimeTest.java
java -cp localbuild/tests:localbuild/classes:localbuild/stubs OperaNativeSlopRuntimeTest
